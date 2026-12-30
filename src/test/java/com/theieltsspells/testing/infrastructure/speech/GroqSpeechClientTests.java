package com.theieltsspells.testing.infrastructure.speech;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.shared.application.CodedApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.*;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
class GroqSpeechClientTests {
    @Test void sendsAuthenticatedWhisperRequestAndPreservesWordTimings() {
        var properties = new SpeechRuntimeProperties(); properties.setGroqApiKey("test-only");
        var builder = RestClient.builder().baseUrl(properties.getGroqBaseUrl());
        var server = MockRestServiceServer.bindTo(builder).build();
        var client = new GroqSpeechClient(properties, new ObjectMapper(), builder.build());
        server.expect(requestTo("https://api.groq.com/openai/v1/audio/transcriptions"))
            .andExpect(method(HttpMethod.POST)).andExpect(header("Authorization", "Bearer test-only"))
            .andExpect(content().string(org.hamcrest.Matchers.allOf(
                org.hamcrest.Matchers.containsString("whisper-large-v3-turbo"),
                org.hamcrest.Matchers.containsString("verbose_json"),
                org.hamcrest.Matchers.containsString("timestamp_granularities[]"))))
            .andRespond(withSuccess("{\"text\":\"I live in Hanoi.\",\"duration\":2,\"words\":[{\"word\":\"I\",\"start\":0.1,\"end\":0.2}]}", MediaType.APPLICATION_JSON));
        var result = client.transcribe(new byte[]{1,2});
        assertThat(result.durationMs()).isEqualTo(2000);
        assertThat(result.words()).containsExactly(new SpeachesSpeechClient.Word("I",100,200));
        server.verify();
    }
    @Test void rateLimitRemainsRetryableAndDoesNotExposeProviderBody() {
        var properties = new SpeechRuntimeProperties(); properties.setGroqApiKey("test-only");
        var builder = RestClient.builder().baseUrl(properties.getGroqBaseUrl());
        var server = MockRestServiceServer.bindTo(builder).build();
        var client = new GroqSpeechClient(properties,new ObjectMapper(),builder.build());
        server.expect(requestTo("https://api.groq.com/openai/v1/audio/transcriptions"))
            .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).body("private provider details"));
        assertThatThrownBy(() -> client.transcribe(new byte[]{1})).isInstanceOfSatisfying(CodedApiException.class,
            e -> {assertThat(e.status()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS); assertThat(e.code()).isEqualTo("SPEECH_RATE_LIMITED");});
        server.verify();
    }
}
