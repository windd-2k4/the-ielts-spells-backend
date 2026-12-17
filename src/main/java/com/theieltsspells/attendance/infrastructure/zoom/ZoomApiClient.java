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
    private String credentialKey = "";
    @org.springframework.beans.factory.annotation.Autowired
    public ZoomApiClient(ZoomProperties props, ObjectMapper json) {
        this(props, json, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build(), URI.create("https://api.zoom.us/v2/"), URI.create("https://zoom.us/oauth/token"));
    }
    ZoomApiClient(ZoomProperties props, ObjectMapper json, HttpClient http, URI api, URI oauth) {
        this.props=props; this.json=json; this.http=http; this.api=api; this.oauth=oauth;
    }
    private synchronized String token() {
        if (!props.apiConfigured()) throw new Failure("NOT_CONFIGURED", false);
        String key = props.getAccountId() + "\0" + props.getClientId() + "\0" + props.getClientSecret();
        if (!key.equals(credentialKey)) { cachedToken = null; credentialKey = key; }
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
        return collect(meetingUuid, true);
    }
    public ZoomFileParser.Parsed collect(String meetingUuid, boolean includeChat) {
        // Always use the occurrence UUID, never the reusable meeting ID (latest occurrence).
        String occurrence=encode(meetingUuid);
        if(meetingUuid.contains("/")) occurrence=encode(occurrence);
        String chat = null;
        if (includeChat) {
        try {
        var recording=readJson(get(URI.create(api+"meetings/"+occurrence+"/recordings"),4*1024*1024));
        var chats=new ArrayList<JsonNode>();
        recording.path("recording_files").forEach(f -> { if(f.path("recording_type").asText().equals("chat_file") && f.path("status").asText("completed").equals("completed")) chats.add(f); });
        if(chats.size()==1) chat=decode(download(URI.create(chats.getFirst().path("download_url").asText())));
        } catch (Failure ignored) { /* Optional chat must never block participant attendance. */ }
        }
        var csv=new StringBuilder("Name,User Email,Join Time,Leave Time\n");
        var participantRows = new ArrayList<JsonNode>();
        String next=""; int pages=0, count=0;
        do {
            var page=readJson(get(URI.create(api+"past_meetings/"+occurrence+"/participants?page_size=300"+(next.isBlank()?"":"&next_page_token="+encode(next))),4*1024*1024));
            for(var p:page.path("participants")) {
                String join=p.path("join_time").asText(), leave=p.path("leave_time").asText();
                if(join.isBlank() || leave.isBlank() || p.path("duration").asInt(0)==0) throw new Failure("PARTICIPANTS_NOT_READY",true);
                participantRows.add(p);
                if(++count>1000) throw new Failure("TOO_MANY_PARTICIPANTS",false);
            }
            next=page.path("next_page_token").asText();
            if(++pages>=20 && !next.isBlank()) throw new Failure("TOO_MANY_PARTICIPANTS",false);
        } while(!next.isBlank());
        if(count==0) throw new Failure("PARTICIPANTS_NOT_READY",true);
        var anonymousNames = new HashMap<String,Integer>();
        for (var p : participantRows) if (p.path("user_email").asText().isBlank()) anonymousNames.merge(ZoomFileParser.normalize(p.path("name").asText()),1,Integer::sum);
        int rowIndex = 0;
        for (var p : participantRows) {
            String name = p.path("name").asText(), email = p.path("user_email").asText();
            // Never merge two unidentifiable guests by a shared display name.
            if (email.isBlank() && anonymousNames.getOrDefault(ZoomFileParser.normalize(name),0)>1) name += " [trùng tên Zoom · dòng " + (++rowIndex) + "]";
            csv.append(quoted(name)).append(',').append(quoted(email)).append(',').append(quoted(p.path("join_time").asText())).append(',').append(quoted(p.path("leave_time").asText())).append('\n');
        }
        if (chat!=null && anonymousNames.values().stream().anyMatch(n -> n>1)) chat=null;
        try { return ZoomFileParser.parse(chat,csv.toString(),ZoneId.of("UTC")); }
        catch(com.theieltsspells.shared.application.BusinessRuleException e) { throw new Failure("DATA_FORMAT",false); }
    }
    public record Meeting(String meetingId, String joinUrl) {}
    public JsonNode host() {
        if (props.getHostId().isBlank()) throw new Failure("NO_HOST", false);
        return readJson(get(URI.create(api + "users/" + encode(props.getHostId())), 1024*1024));
    }
    public Meeting createMeeting(String topic, OffsetDateTime start, long minutes) {
        if (props.getHostId().isBlank()) throw new Failure("NO_HOST", false);
        try {
            var body = json.createObjectNode();
            body.put("topic", topic); body.put("type", 2); body.put("start_time", start.toInstant().toString());
            body.put("duration", minutes); body.put("timezone", "Asia/Ho_Chi_Minh");
            var settings = body.putObject("settings");
            settings.put("waiting_room", true); settings.put("join_before_host", false); settings.put("use_pmi", false);
            var data = readJson(send(HttpRequest.newBuilder(URI.create(api + "users/" + encode(props.getHostId()) + "/meetings"))
                    .timeout(Duration.ofSeconds(20)).header("Authorization", "Bearer " + token())
                    .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(), 1024*1024));
            String id = data.path("id").asText(), url = data.path("join_url").asText();
            if (!id.matches("[0-9]{9,12}")) throw new Failure("DATA_FORMAT", false);
            validateMeetingUrl(url);
            return new Meeting(id, url);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new Failure("DATA_FORMAT", false); }
    }
    public String startMeeting(String id) {
        var meeting = readJson(get(URI.create(api + "meetings/" + encode(id)), 1024*1024));
        if (!props.getHostId().equalsIgnoreCase(meeting.path("host_id").asText())
                && !props.getHostId().equalsIgnoreCase(meeting.path("host_email").asText())) throw new Failure("WRONG_HOST", false);
        String url = meeting.path("start_url").asText(); validateMeetingUrl(url); return url;
    }
    private static void validateMeetingUrl(String url) {
        try {
            var uri = URI.create(url); String host = Objects.toString(uri.getHost(), "").toLowerCase(Locale.ROOT);
            if (!uri.getScheme().equals("https") || uri.getUserInfo()!=null || !(host.equals("zoom.us") || host.endsWith(".zoom.us") || host.equals("zoom.com") || host.endsWith(".zoom.com"))) throw new IllegalArgumentException();
        } catch (Exception e) { throw new Failure("DATA_FORMAT", false); }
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
