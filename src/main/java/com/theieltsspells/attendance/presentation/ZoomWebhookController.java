package com.theieltsspells.attendance.presentation;

import com.fasterxml.jackson.databind.*;
import com.theieltsspells.attendance.application.ZoomSyncStore;
import com.theieltsspells.attendance.infrastructure.zoom.ZoomProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;

@RestController @RequiredArgsConstructor
@RequestMapping("/api/v1/webhooks/zoom")
public class ZoomWebhookController {
    private final ZoomProperties props;
    private final ObjectMapper json;
    private final ZoomSyncStore store;
    private final com.theieltsspells.attendance.application.ZoomBasicSyncService basic;
    @PostMapping
    public Map<String,Object> receive(@RequestBody String raw,
        @RequestHeader(value="x-zm-request-timestamp",required=false) String timestamp,
        @RequestHeader(value="x-zm-signature",required=false) String signature) {
        if(!props.isEnabled() || props.getWebhookSecret().isBlank()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Kết nối Zoom chưa được bật");
        if(raw.length()>1024*1024) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,"Thông báo quá lớn");
        long sent;
        try { sent=Long.parseLong(timestamp); } catch(Exception e) { throw unauthorized(); }
        long now=Instant.now().getEpochSecond();
        if(sent<now-300 || sent>now+300) throw unauthorized();
        String expected="v0="+hmac("v0:"+timestamp+":"+raw);
        if(signature==null || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),signature.getBytes(StandardCharsets.UTF_8))) throw unauthorized();
        JsonNode event;
        try { event=json.readTree(raw); } catch(Exception e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Thông báo Zoom không hợp lệ"); }
        if(event==null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Thông báo Zoom không hợp lệ");
        if(event.path("event").asText().equals("endpoint.url_validation")) {
            String plain=event.path("payload").path("plainToken").asText();
            if(plain.isBlank() || plain.length()>1024) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Mã xác minh không hợp lệ");
            return Map.of("plainToken",plain,"encryptedToken",hmac(plain));
        }
        if(!props.configured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Cấu hình Zoom chưa đầy đủ");
        if(!props.getAccountId().equals(event.path("payload").path("account_id").asText())) throw unauthorized();
        if(props.basic()) {
            basic.receive(event.path("event").asText(),event.path("payload").path("object"));
            return Map.of("accepted",true);
        }
        String eventName = event.path("event").asText();
        if(!Set.of("meeting.ended", "recording.completed").contains(eventName)) return Map.of("accepted",true);
        var meeting=event.path("payload").path("object");
        String id=meeting.path("id").asText(), uuid=meeting.path("uuid").asText();
        if(!id.matches("[0-9]{9,12}") || !uuid.matches("[A-Za-z0-9+/=_-]{8,200}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Định danh cuộc họp không hợp lệ");
        OffsetDateTime start;
        try { start=OffsetDateTime.parse(meeting.path("start_time").asText()); } catch(Exception e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Thiếu thời gian buổi Zoom"); }
        store.enqueue(id,uuid,start);
        if (eventName.equals("recording.completed")) store.requestChat(uuid);
        return Map.of("accepted",true);
    }
    private ResponseStatusException unauthorized() { return new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Không xác minh được thông báo Zoom"); }
    private String hmac(String message) {
        try { var mac=Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(props.getWebhookSecret().getBytes(StandardCharsets.UTF_8),"HmacSHA256")); return HexFormat.of().formatHex(mac.doFinal(message.getBytes(StandardCharsets.UTF_8))); }
        catch(java.security.GeneralSecurityException e) { throw new IllegalStateException("Không thể xác minh Zoom"); }
    }
}
