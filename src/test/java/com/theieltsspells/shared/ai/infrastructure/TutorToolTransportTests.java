package com.theieltsspells.shared.ai.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.theieltsspells.shared.ai.*;
import org.junit.jupiter.api.Test;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;

class TutorToolTransportTests {
    private final ObjectMapper json=new ObjectMapper();
    private final AiToolDefinition definition=new AiToolDefinition("save_vocabulary","Propose only",Map.of("type","object","properties",Map.of("word",Map.of("type","string")),"required",List.of("word"),"additionalProperties",false));
    record Response(AiGenerationResult result,List<AiToolCall> calls,List<String> text,JsonNode request) { }
    Response invoke(AiProvider provider,List<Map<String,Object>> frames,boolean done,boolean enabled) throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);var request=new AtomicReference<JsonNode>();
        server.createContext("/",e->{try {
            request.set(json.readTree(e.getRequestBody().readAllBytes()));e.getResponseHeaders().set("Content-Type","text/event-stream");e.sendResponseHeaders(200,0);
            for(var frame:frames)e.getResponseBody().write(("data: "+json.writeValueAsString(frame)+"\n\n").getBytes(StandardCharsets.UTF_8));
            if(done)e.getResponseBody().write("data: [DONE]\n\n".getBytes(StandardCharsets.UTF_8));
        }finally{e.close();}});server.start();
        try {
            var calls=new ArrayList<AiToolCall>();var text=new ArrayList<String>();
            var result=AiHttpTextStream.execute(json,provider,"http://127.0.0.1:"+server.getAddress().getPort(),"qa-native","fake-key-not-real",
                    new AiChatRequest("Trusted",List.of(new AiChatRequest.Turn("user","Save a word")),128,Duration.ofSeconds(5),enabled?List.of(definition):List.of()),new AiCancellation(),new AiTextStream(){public void delta(String v){text.add(v);}public void toolCall(AiToolCall c){calls.add(c);}});
            return new Response(result,calls,text,request.get());
        }finally{server.stop(0);}
    }
    Map<String,Object> call(String fragment,boolean first) {
        var item=new LinkedHashMap<String,Object>();item.put("index",0);if(first)item.put("id","call-one");
        var function=new LinkedHashMap<String,Object>();if(first)function.put("name","save_vocabulary");function.put("arguments",fragment);item.put("function",function);
        return Map.of("choices",List.of(Map.of("delta",Map.of("tool_calls",List.of(item)))));
    }
    Map<String,Object> stop() {return Map.of("choices",List.of(Map.of("finish_reason","tool_calls")),"usage",Map.of("prompt_tokens",17,"completion_tokens",9));}
    @Test void openAiAndNvidiaAssembleArgumentsOnlyAfterACompleteNativeStream() throws Exception {
        for(var provider:List.of(AiProvider.OPENAI,AiProvider.NVIDIA)) {
            var response=invoke(provider,List.of(call("{\"word\":",true),call("\"resilient\"}",false),stop()),true,true);
            assertThat(response.calls()).singleElement().satisfies(c->{assertThat(c.id()).isEqualTo("call-one");assertThat(c.name()).isEqualTo("save_vocabulary");assertThat(c.arguments().path("word").asText()).isEqualTo("resilient");});
            assertThat(response.text()).isEmpty();assertThat(response.result().inputTokens()).isEqualTo(17);
            assertThat(response.request().path("tools").get(0).path("function").path("parameters").path("additionalProperties").asBoolean()).isFalse();
        }
    }
    @Test void geminiUsesNativeDeclarationsAndWholeFunctionArguments() throws Exception {
        var response=invoke(AiProvider.GEMINI,List.of(Map.of("candidates",List.of(Map.of("content",Map.of("parts",List.of(Map.of("functionCall",Map.of("name","save_vocabulary","args",Map.of("word","resilient"))))),"finishReason","STOP")),"usageMetadata",Map.of("promptTokenCount",5,"candidatesTokenCount",3))),false,true);
        assertThat(response.calls()).singleElement().satisfies(c->assertThat(c.arguments().path("word").asText()).isEqualTo("resilient"));
        assertThat(response.request().path("tools").get(0).path("functionDeclarations").get(0).path("name").asText()).isEqualTo("save_vocabulary");
        assertThat(response.request().path("tools").get(0).path("functionDeclarations").get(0).path("parametersJsonSchema").path("additionalProperties").isBoolean()).isTrue();
        assertThat(response.result().outputTokens()).isEqualTo(3);
    }
    @Test void anthropicNativeInputFragmentsAreAssembledAndUnknownUsageStaysNull() throws Exception {
        var response=invoke(AiProvider.ANTHROPIC,List.of(
                Map.of("type","content_block_start","index",0,"content_block",Map.of("type","tool_use","id","toolu_one","name","save_vocabulary","input",Map.of())),
                Map.of("type","content_block_delta","index",0,"delta",Map.of("type","input_json_delta","partial_json","{\"word\":\"resilient\"}")),
                Map.of("type","message_delta","delta",Map.of("stop_reason","tool_use")),Map.of("type","message_stop")),false,true);
        assertThat(response.calls()).hasSize(1);assertThat(response.result().inputTokens()).isNull();assertThat(response.result().outputTokens()).isNull();
        assertThat(response.request().path("tools").get(0).has("input_schema")).isTrue();
    }
    @Test void nativeMetadataWithoutDeclarationsOrTerminalIsRejected() {
        assertThatThrownBy(()->invoke(AiProvider.OPENAI,List.of(call("{\"word\":\"x\"}",true),stop()),true,false)).isInstanceOf(AiProviderException.class);
        assertThatThrownBy(()->invoke(AiProvider.OPENAI,List.of(call("{\"word\":\"x\"}",true),stop()),false,true)).isInstanceOf(AiProviderException.class);
    }
    @Test void invalidNativeArgumentFragmentTypesAndFractionalIndicesAreRejected() throws Exception {
        Map<String,Object> badArguments=json.readValue("""
                {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"one","function":{"name":"save_vocabulary","arguments":{"word":"x"}}}]}}]}
                """,new com.fasterxml.jackson.core.type.TypeReference<>(){});
        assertThatThrownBy(()->invoke(AiProvider.OPENAI,List.of(badArguments,stop()),true,true)).isInstanceOf(AiProviderException.class);
        Map<String,Object> fractional=json.readValue("""
                {"choices":[{"delta":{"tool_calls":[{"index":0.5,"id":"one","function":{"name":"save_vocabulary","arguments":"{}"}}]}}]}
                """,new com.fasterxml.jackson.core.type.TypeReference<>(){});
        assertThatThrownBy(()->invoke(AiProvider.OPENAI,List.of(fractional,stop()),true,true)).isInstanceOf(AiProviderException.class);
    }
    @Test void duplicateFieldsTrailingJsonOversizedAndNonObjectArgumentsAreRejected() {
        for(String arguments:List.of("{\"word\":\"x\",\"word\":\"y\"}","{\"word\":\"x\"}{}","[]","{\"word\":\""+"x".repeat(8200)+"\"}"))
            assertThatThrownBy(()->invoke(AiProvider.OPENAI,List.of(call(arguments,true),stop()),true,true)).isInstanceOf(AiProviderException.class);
    }
}
