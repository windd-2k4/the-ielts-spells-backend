package com.theieltsspells.shared.ai.infrastructure;

import com.theieltsspells.shared.application.BusinessRuleException;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class CustomAiEndpointTests {
    @Test void customClientDoesNotFollowRedirectsWithCredentials() throws Exception {
        var leaked=new java.util.concurrent.atomic.AtomicInteger();
        var server=com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/v1/models",exchange->{ exchange.getResponseHeaders().set("Location","/leak");exchange.sendResponseHeaders(302,-1);exchange.close(); });
        server.createContext("/leak",exchange->{leaked.incrementAndGet();exchange.sendResponseHeaders(200,-1);exchange.close();});
        server.start();
        try {
            var properties=new com.theieltsspells.shared.ai.AiRoutingProperties();properties.setAllowPrivateCustomEndpoints(true);
            var client=AdditionalAiModelClients.custom(new com.fasterxml.jackson.databind.ObjectMapper(),properties,
                    com.theieltsspells.shared.ai.AiProvider.valueOf("CUSTOM_"+java.util.UUID.randomUUID()),"http://127.0.0.1:"+server.getAddress().getPort()+"/v1");
            assertThatThrownBy(()->client.listModels("fake-private-test-key")).isInstanceOf(com.theieltsspells.shared.ai.AiProviderException.class).hasMessageNotContaining("fake-private-test-key");
            assertThat(leaked.get()).isZero();
        } finally {server.stop(0);}
    }
    @Test void rejectsUnsafeDestinationsAndOnlyAllowsPrivateServersWithExplicitServerConfiguration() {
        for(var value:java.util.List.of("http://8.8.8.8/v1","https://127.0.0.1/v1","https://10.0.0.1/v1","https://169.254.169.254/latest",
                "https://[::1]/v1","https://[fc00::1]/v1","https://100.64.0.1/v1","https://user:key@8.8.8.8/v1","https://8.8.8.8/v1?key=secret","https://8.8.8.8/v1#secret"))
            assertThatThrownBy(()->CustomAiEndpoint.validate(value,false)).isInstanceOf(BusinessRuleException.class).hasMessageNotContaining("secret");
        assertThat(CustomAiEndpoint.validate("https://8.8.8.8/v1/",false)).isEqualTo("https://8.8.8.8/v1");
        assertThat(CustomAiEndpoint.validate("http://127.0.0.1:12345/v1/",true)).isEqualTo("http://127.0.0.1:12345/v1");
    }
}
