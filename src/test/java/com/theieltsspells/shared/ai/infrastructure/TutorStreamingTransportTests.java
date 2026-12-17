package com.theieltsspells.shared.ai.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.theieltsspells.shared.ai.*;
import org.junit.jupiter.api.Test;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class TutorStreamingTransportTests {
    @Test void openAiChunksAreDeliveredBeforeTerminalEventAndUsageIsPreserved() throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/chat/completions",e->{
            e.getRequestBody().readAllBytes();e.getResponseHeaders().set("Content-Type","text/event-stream");e.sendResponseHeaders(200,0);
            e.getResponseBody().write(("data: {\"choices\":[{\"delta\":{\"content\":\"Hello\"}}]}\n\n"+
                    "data: {\"choices\":[{\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":2}}\n\n"+
                    "data: [DONE]\n\n").getBytes(StandardCharsets.UTF_8));e.close();
        });server.start();
        try {
            var deltas=new ArrayList<String>();
            var result=AiHttpTextStream.execute(new ObjectMapper(),AiProvider.OPENAI,"http://127.0.0.1:"+server.getAddress().getPort(),"qa","fake-key",
                    new AiChatRequest("System",List.of(new AiChatRequest.Turn("user","Hi")),64,Duration.ofSeconds(3)),new AiCancellation(),deltas::add);
            assertThat(deltas).containsExactly("Hello");assertThat(result.inputTokens()).isEqualTo(10);assertThat(result.outputTokens()).isEqualTo(2);
        }finally{server.stop(0);}
    }
}
