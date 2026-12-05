package com.theieltsspells.attendance.infrastructure.zoom;

import com.fasterxml.jackson.databind.*;
import com.theieltsspells.attendance.application.ZoomFileParser;
import org.springframework.stereotype.Component;
import java.net.*;
import java.net.http.*;
import java.io.*;
import java.nio.charset.*;
import java.time.*;
import java.util.*;

@Component
public class ZoomApiClient {
    public static class Failure extends RuntimeException {
        public final String code;
        public final boolean retryable;
        public Failure(String code, boolean retryable) { super(code); this.code=code; this.retryable=retryable; }
    }
    private final ZoomProperties props;
    private final ObjectMapper json;
    private final HttpClient http;
    private final URI api;
    private final URI oauth;
    private String cachedToken;
    private Instant expiresAt = Instant.EPOCH;
    @org.springframework.beans.factory.annotation.Autowired
    public ZoomApiClient(ZoomProperties props, ObjectMapper json) {
        this(props, json, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build(), URI.create("https://api.zoom.us/v2/"), URI.create("https://zoom.us/oauth/token"));
    }
    ZoomApiClient(ZoomProperties props, ObjectMapper json, HttpClient http, URI api, URI oauth) {
        this.props=props; this.json=json; this.http=http; this.api=api; this.oauth=oauth;
    }
    private synchronized String token() {
        if (!props.configured()) throw new Failure("NOT_CONFIGURED", false);
        if (cachedToken != null && Instant.now().isBefore(expiresAt)) return cachedToken;
        String body="grant_type=account_credentials&account_id="+encode(props.getAccountId());
        String basic=Base64.getEncoder().encodeToString((props.getClientId()+":"+props.getClientSecret()).getBytes(StandardCharsets.UTF_8));
        var request=HttpRequest.newBuilder(oauth).timeout(Duration.ofSeconds(15)).header("Authorization","Basic "+basic)
                .header("Content-Type","application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(body)).build();
        var data=readJson(send(request, 1024*1024));
        cachedToken=data.path("access_token").asText();
        if(cachedToken.isBlank()) throw new Failure("ZOOM_AUTH",false);
        expiresAt=Instant.now().plusSeconds(Math.max(1,data.path("expires_in").asLong(3600)-60));
        return cachedToken;
    }
    private byte[] get(URI uri, int limit) {
        try { return send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(15)).header("Authorization","Bearer "+token()).GET().build(),limit); }
        catch (Failure f) {
            if(!f.code.equals("ZOOM_AUTH")) throw f;
            synchronized(this) { cachedToken=null; }
            return send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(15)).header("Authorization","Bearer "+token()).GET().build(),limit);
        }
    }
    public ZoomFileParser.Parsed collect(String meetingUuid) {
        // Always use the occurrence UUID, never the reusable meeting ID (latest occurrence).
        String occurrence=encode(meetingUuid);
        if(meetingUuid.contains("/")) occurrence=encode(occurrence);
        var recording=readJson(get(URI.create(api+"meetings/"+occurrence+"/recordings"),4*1024*1024));
        var chats=new ArrayList<JsonNode>();
        recording.path("recording_files").forEach(f -> { if(f.path("recording_type").asText().equals("chat_file") && f.path("status").asText("completed").equals("completed")) chats.add(f); });
        if(chats.isEmpty()) throw new Failure("NO_CHAT",true);
        if(chats.size()!=1) throw new Failure("MULTIPLE_CHAT_FILES",false);
        String chat=decode(download(URI.create(chats.getFirst().path("download_url").asText())));
        var csv=new StringBuilder("Name,User Email,Join Time,Leave Time\n");
        String next=""; int pages=0, count=0;
        do {
            var page=readJson(get(URI.create(api+"past_meetings/"+occurrence+"/participants?page_size=300"+(next.isBlank()?"":"&next_page_token="+encode(next))),4*1024*1024));
            for(var p:page.path("participants")) {
                String join=p.path("join_time").asText(), leave=p.path("leave_time").asText();
                if(join.isBlank() || leave.isBlank() || p.path("duration").asInt(0)==0) throw new Failure("PARTICIPANTS_NOT_READY",true);
                csv.append(quoted(p.path("name").asText())).append(',').append(quoted(p.path("user_email").asText())).append(',').append(quoted(join)).append(',').append(quoted(leave)).append('\n');
                if(++count>1000) throw new Failure("TOO_MANY_PARTICIPANTS",false);
            }
            next=page.path("next_page_token").asText();
            if(++pages>=20 && !next.isBlank()) throw new Failure("TOO_MANY_PARTICIPANTS",false);
        } while(!next.isBlank());
        if(count==0) throw new Failure("PARTICIPANTS_NOT_READY",true);
        try { return ZoomFileParser.parse(chat,csv.toString(),ZoneId.of("UTC")); }
        catch(com.theieltsspells.shared.application.BusinessRuleException e) { throw new Failure("DATA_FORMAT",false); }
    }
    byte[] download(URI uri) {
        for(int redirects=0;redirects<4;redirects++) {
            validateDownload(uri);
            var response=exchange(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(15)).header("Authorization","Bearer "+token()).GET().build());
            try(var body=response.body()) {
                if(response.statusCode()>=300 && response.statusCode()<400) {
                    var target=uri.resolve(response.headers().firstValue("location").orElseThrow(() -> new Failure("DOWNLOAD_BLOCKED",false)));
                    // Do not forward a bearer token to a different origin, even an allowed CDN.
                    if(!Objects.equals(uri.getHost(),target.getHost())) { validateDownload(target); return send(HttpRequest.newBuilder(target).timeout(Duration.ofSeconds(15)).GET().build(),2*1024*1024); }
                    uri=target; continue;
                }
                checkStatus(response.statusCode()); return bounded(body,2*1024*1024);
            } catch(IOException e) { throw new Failure("ZOOM_UNAVAILABLE",true); }
        }
        throw new Failure("DOWNLOAD_BLOCKED",false);
    }
    private void validateDownload(URI uri) {
        String host=Objects.toString(uri.getHost(),"").toLowerCase(Locale.ROOT);
        boolean allowed=props.getDownloadHosts().stream().anyMatch(h -> host.equals(h.toLowerCase(Locale.ROOT)) || host.endsWith("."+h.toLowerCase(Locale.ROOT)));
        if(!"https".equals(uri.getScheme()) || uri.getUserInfo()!=null || (uri.getPort()!=-1 && uri.getPort()!=443) || !allowed || host.isBlank()) throw new Failure("DOWNLOAD_BLOCKED",false);
    }
    private byte[] send(HttpRequest request,int limit) {
        var response=exchange(request);
        try(var body=response.body()) { checkStatus(response.statusCode()); return bounded(body,limit); }
        catch(IOException e) { throw new Failure("ZOOM_UNAVAILABLE",true); }
    }
    private HttpResponse<InputStream> exchange(HttpRequest request) {
        try { return http.send(request,HttpResponse.BodyHandlers.ofInputStream()); }
        catch(InterruptedException e) { Thread.currentThread().interrupt(); throw new Failure("ZOOM_UNAVAILABLE",true); }
        catch(IOException e) { throw new Failure("ZOOM_UNAVAILABLE",true); }
    }
    private static byte[] bounded(InputStream stream,int limit) throws IOException {
        byte[] bytes=stream.readNBytes(limit+1); if(bytes.length>limit) throw new Failure("FILE_TOO_LARGE",false); return bytes;
    }
    private void checkStatus(int status) {
        if(status>=200 && status<300) return;
        throw new Failure(status==401?"ZOOM_AUTH":status==403?"ZOOM_PERMISSION":status==404?"ZOOM_NOT_READY":status==429?"ZOOM_RATE_LIMIT":"ZOOM_UNAVAILABLE",status==404 || status==429 || status>=500);
    }
    private JsonNode readJson(byte[] bytes) { try { return json.readTree(bytes); } catch(IOException e) { throw new Failure("DATA_FORMAT",false); } }
    private static String decode(byte[] bytes) { try { return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString(); } catch(CharacterCodingException e) { throw new Failure("DATA_FORMAT",false); } }
    private static String quoted(String s) { return "\""+s.replace("\"","\"\"")+"\""; }
    private static String encode(String s) { return URLEncoder.encode(s,StandardCharsets.UTF_8).replace("+","%20"); }
}
