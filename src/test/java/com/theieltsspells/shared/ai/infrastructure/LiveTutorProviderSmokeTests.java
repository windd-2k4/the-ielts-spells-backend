package com.theieltsspells.shared.ai.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.shared.ai.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.time.Duration;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

/** Opt-in only. Both methods may incur provider cost. Never included in normal verification. */
@Tag("live-provider")
@EnabledIfEnvironmentVariable(named="TUTOR_LIVE_SMOKE_AUTHORIZED",matches="I_ACCEPT_PROVIDER_COST")
class LiveTutorProviderSmokeTests {
    private AiModelClient client(AiProvider provider) {
        var properties=new AiRoutingProperties();var json=new ObjectMapper();
        if(provider.equals(AiProvider.GEMINI))return new GeminiAiModelClient(json,properties);
        if(provider.equals(AiProvider.NVIDIA))return new NvidiaAiModelClient(json,properties);
        return new AdditionalAiModelClients.TextClient(json,properties,provider);
    }
    private String required(String name) {var value=System.getenv(name);if(value==null||value.isBlank())throw new IllegalStateException("Missing smoke configuration "+name);return value;}
    @Test void authenticatedApprovedModelTextStreamingAndUsageMetadata() {
        var provider=AiProvider.valueOf(required("TUTOR_LIVE_PROVIDER"));assertThat(provider.custom()).isFalse();
        String model=required("TUTOR_LIVE_MODEL"),key=required("TUTOR_LIVE_API_KEY");var deltas=new ArrayList<String>();
        var result=client(provider).stream(model,new AiChatRequest("Return a short English greeting.",List.of(new AiChatRequest.Turn("user","Hello")),32,Duration.ofSeconds(30)),key,new AiCancellation(),deltas::add);
        assertThat(deltas).isNotEmpty();assertThat(result.content()).isNotBlank();
        // Missing usage is explicitly observed, not fabricated or treated as authentication failure.
        System.out.println("LIVE_TUTOR_SMOKE usageKnown="+(result.inputTokens()!=null&&result.outputTokens()!=null));
    }
    @Test void cancellationClosesLocalTransportAfterFirstDelta() {
        var provider=AiProvider.valueOf(required("TUTOR_LIVE_PROVIDER"));assertThat(provider.custom()).isFalse();
        var cancel=new AiCancellation();
        assertThatThrownBy(()->client(provider).stream(required("TUTOR_LIVE_MODEL"),new AiChatRequest("Explain a grammar rule.",List.of(new AiChatRequest.Turn("user","Give several examples of the past tense.")),128,Duration.ofSeconds(30)),
                required("TUTOR_LIVE_API_KEY"),cancel,delta->cancel.cancel())).isInstanceOf(java.util.concurrent.CancellationException.class);
    }
}
