package com.theieltsspells.attendance.infrastructure.zoom;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ZoomApiClientTests {
    @Test void missingRecordingDoesNotBlockAttendanceAndAmbiguousGuestsAreNotMerged() throws Exception {
        var http=mock(HttpClient.class);
        var tokenReply=ok("{\"access_token\":\"synthetic-token\"}");
        var noRecording=response(404,"",Map.of());
        var participantsReply=ok("{\"participants\":[{\"name\":\"An\",\"join_time\":\"2026-12-01T12:00:00Z\",\"leave_time\":\"2026-12-01T13:00:00Z\",\"duration\":3600},{\"name\":\"An\",\"join_time\":\"2026-12-01T12:10:00Z\",\"leave_time\":\"2026-12-01T12:20:00Z\",\"duration\":600}]}");
        when(http.send(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<InputStream>>any()))
            .thenReturn(tokenReply,noRecording,participantsReply);
        var client=new ZoomApiClient(props(),new ObjectMapper(),http,URI.create("https://api.zoom.us/v2/"),URI.create("https://zoom.us/oauth/token"));
        var result=client.collect("occurrence-uuid");
        assertThat(result.people()).hasSize(2);
        assertThat(result.people().getFirst().messages).isZero();
        assertThat(result.people().getFirst().name).contains("trùng tên Zoom");
    }
    ZoomProperties props() {
        var p=new ZoomProperties(); p.setEnabled(true); p.setAccountId("test-account"); p.setClientId("test-client"); p.setClientSecret("test-secret"); p.setWebhookSecret("test-webhook"); return p;
    }
    @SuppressWarnings("unchecked")
    HttpResponse<InputStream> response(int code,String body,Map<String,List<String>> headers) {
        var r=(HttpResponse<InputStream>)mock(HttpResponse.class);
        when(r.statusCode()).thenReturn(code); when(r.body()).thenReturn(new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)));
        when(r.headers()).thenReturn(HttpHeaders.of(headers,(a,b)->true)); return r;
    }
    HttpResponse<InputStream> ok(String body) { return response(200,body,Map.of()); }
    @Test void fetchesTheExactOccurrencePagesAndPublicChatUsingOneCachedToken() throws Exception {
        var http=mock(HttpClient.class); var paths=new ArrayList<URI>();
        var replies=new ArrayDeque<HttpResponse<InputStream>>(List.of(
            ok("{\"access_token\":\"synthetic-token\",\"expires_in\":3600}"),
            ok("{\"recording_files\":[{\"recording_type\":\"chat_file\",\"status\":\"completed\",\"download_url\":\"https://us02web.zoom.us/rec/download/chat\"}]}"),
            ok("19:00:01 From An to Everyone: A\n19:00:02 From An to Teacher: private"),
            ok("{\"participants\":[{\"name\":\"An\",\"user_email\":\"an@example.test\",\"join_time\":\"2026-12-01T12:00:00Z\",\"leave_time\":\"2026-12-01T12:50:00Z\",\"duration\":3000}],\"next_page_token\":\"page2\"}"),
            ok("{\"participants\":[{\"name\":\"An\",\"user_email\":\"an@example.test\",\"join_time\":\"2026-12-01T12:40:00Z\",\"leave_time\":\"2026-12-01T13:00:00Z\",\"duration\":1200}]}")));
        when(http.send(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<InputStream>>any())).thenAnswer(call -> {
            HttpRequest r=call.getArgument(0); paths.add(r.uri());
            if(paths.size()>1) assertThat(r.headers().firstValue("Authorization")).contains("Bearer synthetic-token");
            return replies.removeFirst();
        });
        var client=new ZoomApiClient(props(),new ObjectMapper(),http,URI.create("https://api.zoom.us/v2/"),URI.create("https://zoom.us/oauth/token"));
        var result=client.collect("/test//uuid==");
        assertThat(result.people()).hasSize(1); assertThat(result.people().getFirst().messages).isEqualTo(1); assertThat(result.privateMessages()).isEqualTo(1);
        assertThat(result.people().getFirst().intervals).hasSize(2);
        assertThat(paths.get(1).getRawPath()).contains("%252Ftest%252F%252Fuuid%253D%253D");
        assertThat(paths.getLast().getRawQuery()).contains("next_page_token=page2");
        assertThat(paths.stream().filter(p -> p.getPath().equals("/oauth/token")).count()).isEqualTo(1);
    }
    @Test void blocksUntrustedDownloadsBeforeSendingAnyCredentials() {
        var http=mock(HttpClient.class); var client=new ZoomApiClient(props(),new ObjectMapper(),http,URI.create("https://api.zoom.us/v2/"),URI.create("https://zoom.us/oauth/token"));
        for(String url:List.of("http://zoom.us/chat","https://127.0.0.1/chat","https://zoom.us.attacker.test/chat","https://zoom.us:444/chat","https://user@zoom.us/chat"))
            assertThatThrownBy(() -> client.download(URI.create(url))).isInstanceOf(ZoomApiClient.Failure.class).hasMessage("DOWNLOAD_BLOCKED");
        verifyNoInteractions(http);
    }
    @Test void marksRateLimitsRetryableWithoutExposingResponseBodies() throws Exception {
        var http=mock(HttpClient.class);
        var tokenResponse=ok("{\"access_token\":\"synthetic-token\"}");
        var rateResponse=response(429,"do-not-expose-provider-body",Map.of());
        when(http.send(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<InputStream>>any()))
                .thenReturn(tokenResponse,rateResponse);
        var client=new ZoomApiClient(props(),new ObjectMapper(),http,URI.create("https://api.zoom.us/v2/"),URI.create("https://zoom.us/oauth/token"));
        assertThatThrownBy(() -> client.collect("occurrence-uuid")).isInstanceOfSatisfying(ZoomApiClient.Failure.class, f -> { assertThat(f.code).isEqualTo("ZOOM_RATE_LIMIT"); assertThat(f.retryable).isTrue(); assertThat(f.getMessage()).doesNotContain("provider-body"); });
    }
    @Test void stripsBearerOnCrossHostRedirects() throws Exception {
        var http=mock(HttpClient.class); var seen=new ArrayList<HttpRequest>();
        var replies=new ArrayDeque<HttpResponse<InputStream>>(List.of(ok("{\"access_token\":\"synthetic-token\"}"),response(302,"",Map.of("location",List.of("https://cdn.zoom.us/file"))),ok("chat")));
        when(http.send(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<InputStream>>any())).thenAnswer(call -> { seen.add(call.getArgument(0)); return replies.removeFirst(); });
        var client=new ZoomApiClient(props(),new ObjectMapper(),http,URI.create("https://api.zoom.us/v2/"),URI.create("https://zoom.us/oauth/token"));
        assertThat(new String(client.download(URI.create("https://zoom.us/file")),StandardCharsets.UTF_8)).isEqualTo("chat");
        assertThat(seen.getLast().headers().firstValue("Authorization")).isEmpty();
    }
}
