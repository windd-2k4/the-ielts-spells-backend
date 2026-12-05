package com.theieltsspells.shared.ai.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.theieltsspells.shared.ai.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.*;

class AdditionalAiModelClientsTests {
    static java.util.stream.Stream<AiProvider> providers() { return java.util.stream.Stream.of(AiProvider.OPENAI,AiProvider.ANTHROPIC,AiProvider.OPENROUTER); }
    @ParameterizedTest
    @MethodSource("providers")
    void usesProviderProtocolAndRejectsErrorsWithoutExposingSecrets(AiProvider provider) throws Exception {
        var json=new ObjectMapper();
        var body=new AtomicReference<String>();
        var auth=new AtomicReference<String>();
        var version=new AtomicReference<String>();
        var path=new AtomicReference<String>();
        var response=new AtomicReference<>(provider==AiProvider.ANTHROPIC
                ? "{\"content\":[{\"type\":\"text\",\"text\":\"OK\"}],\"stop_reason\":\"end_turn\"}"
                : "{\"choices\":[{\"message\":{\"content\":\"OK\"},\"finish_reason\":\"stop\"}]}" );
        var status=new java.util.concurrent.atomic.AtomicInteger(200);
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/",exchange -> {
            body.set(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
            path.set(exchange.getRequestURI().getPath());
            auth.set(exchange.getRequestHeaders().getFirst(provider==AiProvider.ANTHROPIC?"x-api-key":"Authorization"));
            version.set(exchange.getRequestHeaders().getFirst("anthropic-version"));
            byte[] bytes=response.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type","application/json");
            exchange.sendResponseHeaders(status.get(),bytes.length);exchange.getResponseBody().write(bytes);exchange.close();
        });
        server.start();
        try {
            var properties=new AiRoutingProperties();
            properties.provider(provider).setBaseUrl("http://127.0.0.1:"+server.getAddress().getPort()+"/v1");
            var client=new AdditionalAiModelClients.TextClient(json,properties,provider);
            var request=new AiGenerationRequest("system instructions","user text",1024,0.1,null,true,Duration.ofSeconds(2));
            assertThat(client.generate("test-model:free",request,"fake-private-test-key").content()).isEqualTo("OK");
            var payload=json.readTree(body.get());
            assertThat(path.get()).isEqualTo(provider==AiProvider.ANTHROPIC?"/v1/messages":"/v1/chat/completions");
            assertThat(auth.get()).isEqualTo(provider==AiProvider.ANTHROPIC?"fake-private-test-key":"Bearer fake-private-test-key");
            assertThat(payload.path("model").asText()).isEqualTo("test-model:free");
            assertThat(payload.path(provider==AiProvider.OPENAI?"max_completion_tokens":"max_tokens").asInt()).isEqualTo(1024);
            if(provider==AiProvider.ANTHROPIC) {
                assertThat(version.get()).isEqualTo("2023-06-01");
                assertThat(payload.path("system").asText()).isEqualTo("system instructions");
            }
            response.set("{}");
            assertThatThrownBy(()->client.generate("test",request,"fake-private-test-key"))
                    .isInstanceOf(AiProviderException.class).hasMessageNotContaining("fake-private-test-key");
            response.set("malformed response echoing fake-private-test-key");
            assertThatThrownBy(()->client.generate("test",request,"fake-private-test-key"))
                    .isInstanceOf(AiProviderException.class).hasMessageNotContaining("fake-private-test-key").hasNoCause();
            status.set(401);response.set("{\"error\":\"fake-private-test-key\"}");
            assertThatThrownBy(()->client.generate("test",request,"fake-private-test-key"))
                    .isInstanceOfSatisfying(AiProviderException.class,e->assertThat(e.kind()).isEqualTo(AiProviderException.Kind.PROVIDER_CONFIGURATION))
                    .hasMessageNotContaining("fake-private-test-key").hasNoCause();
            assertThat(client.supportsImages()).isFalse();assertThat(client.supportsAudio()).isFalse();
        } finally {server.stop(0);}
    }
}
