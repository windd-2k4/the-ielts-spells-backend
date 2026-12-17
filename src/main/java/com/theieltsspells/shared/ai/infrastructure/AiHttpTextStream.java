package com.theieltsspells.shared.ai.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.shared.ai.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

/** SSE transport shared by the existing built-in adapters. No credentials, prompts or remote bodies in errors. */
final class AiHttpTextStream {
    private AiHttpTextStream() { }
    static AiGenerationResult execute(ObjectMapper json,AiProvider provider,String base,String model,String key,
            AiChatRequest request,AiCancellation cancel,AiTextStream listener) {
        boolean gemini=provider.equals(AiProvider.GEMINI),anthropic=provider.equals(AiProvider.ANTHROPIC);
        HttpURLConnection connection=null;
        try {
            var body=new LinkedHashMap<String,Object>();
            String path;
            if(gemini) {
                path="/models/"+model+":streamGenerateContent?alt=sse";
                body.put("systemInstruction",Map.of("parts",List.of(Map.of("text",request.systemInstruction()))));
                body.put("contents",request.turns().stream().map(t->Map.of("role",t.role().equals("assistant")?"model":"user","parts",List.of(Map.of("text",t.content())))).toList());
                body.put("generationConfig",Map.of("maxOutputTokens",request.maxOutputTokens()));
                if(!request.tools().isEmpty()) {
                    body.put("tools",List.of(Map.of("functionDeclarations",request.tools().stream().map(t->Map.of("name",t.name(),"description",t.description(),"parametersJsonSchema",t.parameters())).toList())));
                    body.put("toolConfig",Map.of("functionCallingConfig",Map.of("mode","AUTO")));
                }
            } else {
                path=anthropic?"/messages":"/chat/completions";
                body.put("model",model);body.put("stream",true);
                body.put(provider.equals(AiProvider.OPENAI)?"max_completion_tokens":"max_tokens",request.maxOutputTokens());
                var messages=new ArrayList<Map<String,String>>();
                if(anthropic) body.put("system",request.systemInstruction());
                else messages.add(Map.of("role","system","content",request.systemInstruction()));
                request.turns().forEach(t->messages.add(Map.of("role",t.role(),"content",t.content())));
                body.put("messages",messages);
                if(!anthropic) body.put("stream_options",Map.of("include_usage",true));
                if(!request.tools().isEmpty()) {
                    if(anthropic)body.put("tools",request.tools().stream().map(t->Map.of("name",t.name(),"description",t.description(),"input_schema",t.parameters())).toList());
                    else {body.put("tools",request.tools().stream().map(t->Map.of("type","function","function",Map.of("name",t.name(),"description",t.description(),"parameters",t.parameters()))).toList());body.put("tool_choice","auto");}
                }
            }
            connection=(HttpURLConnection)URI.create(base.replaceFirst("/+$","")+path).toURL().openConnection();
            var transport=connection;cancel.bind(transport::disconnect);cancel.check();
            connection.setInstanceFollowRedirects(false);connection.setConnectTimeout((int)Math.clamp(request.timeout().toMillis(),1,10000));
            connection.setReadTimeout((int)Math.clamp(request.timeout().toMillis(),1,60000));
            connection.setRequestMethod("POST");connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type","application/json");connection.setRequestProperty("Accept","text/event-stream");
            if(gemini) connection.setRequestProperty("x-goog-api-key",key);
            else if(anthropic) {connection.setRequestProperty("x-api-key",key);connection.setRequestProperty("anthropic-version","2023-06-01");}
            else connection.setRequestProperty("Authorization","Bearer "+key);
            try(var output=connection.getOutputStream()) {json.writeValue(output,body);}
            int status=connection.getResponseCode();cancel.check();
            if(status!=200) {
                var kind=status==401||status==403?AiProviderException.Kind.PROVIDER_CONFIGURATION
                        :status==404||status==410?AiProviderException.Kind.MODEL_UNAVAILABLE
                        :status==429||status>=500||status==408?AiProviderException.Kind.TRANSIENT:AiProviderException.Kind.INVALID_REQUEST;
                throw new AiProviderException(kind,"AI streaming request rejected").metadata(status,retryAfter(connection.getHeaderField("Retry-After")));
            }
            if(!Objects.toString(connection.getContentType(),"").contains("text/event-stream")) throw invalid();
            var content=new StringBuilder();Long input=null,output=null;boolean terminal=false,finished=false;
            var tools=new AiToolCallBuffer(json,!request.tools().isEmpty());
            var readerJson=request.tools().isEmpty()?json:json.copy().enable(com.fasterxml.jackson.core.JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
            try(var reader=new BufferedReader(new InputStreamReader(connection.getInputStream(),StandardCharsets.UTF_8))) {
                String line;StringBuilder event=new StringBuilder();
                while((line=readLine(reader))!=null) {
                    cancel.check();
                    if(!line.isEmpty()) {
                        if(line.startsWith("data:")) {if(event.length()>0) event.append('\n');event.append(line.substring(5).stripLeading());}
                        if(event.length()>131072) throw invalid();continue;
                    }
                    if(event.isEmpty()) continue;
                    String payload=event.toString();event.setLength(0);
                    if(payload.equals("[DONE]")) {terminal=true;break;}
                    JsonNode root=readerJson.readTree(payload);
                    if(root.has("error") || "error".equals(root.path("type").asText())) throw invalid();
                    String delta="";
                    if(gemini) {
                        var candidate=root.path("candidates").path(0);
                        var parts=candidate.path("content").path("parts");var text=new StringBuilder();
                        for(var part:parts) {if(!part.path("thought").asBoolean(false)) text.append(part.path("text").asText(""));if(part.has("functionCall"))tools.gemini(part.path("functionCall"));}
                        delta=text.toString();
                        String reason=candidate.path("finishReason").asText("");
                        if(!reason.isEmpty()) {if(!reason.equals("STOP")) throw invalid();finished=true;terminal=true;}
                        var usage=root.path("usageMetadata");input=number(usage,"promptTokenCount",input);output=number(usage,"candidatesTokenCount",output);
                    } else if(anthropic) {
                        String type=root.path("type").asText();
                        tools.anthropic(root);
                        if(type.equals("content_block_delta")&&root.path("delta").path("type").asText().equals("text_delta")) delta=root.path("delta").path("text").asText("");
                        if(type.equals("message_start")) input=number(root.path("message").path("usage"),"input_tokens",input);
                        if(type.equals("message_delta")) {
                            output=number(root.path("usage"),"output_tokens",output);
                            String reason=root.path("delta").path("stop_reason").asText("");
                            if(!reason.isEmpty()) {if(!reason.equals("end_turn")&&!reason.equals("stop_sequence")&&!(reason.equals("tool_use")&&!request.tools().isEmpty())) throw invalid();finished=true;}
                        }
                        if(type.equals("message_stop")) {terminal=true;break;}
                    } else {
                        var choice=root.path("choices").path(0);
                        tools.openAi(choice.path("delta"));
                        delta=choice.path("delta").path("content").asText("");
                        if(choice.hasNonNull("finish_reason")) {
                            String reason=choice.path("finish_reason").asText();if(!reason.equals("stop")&&!(reason.equals("tool_calls")&&!request.tools().isEmpty())) throw invalid();finished=true;
                        }
                        var usage=root.path("usage");input=number(usage,"prompt_tokens",input);output=number(usage,"completion_tokens",output);
                    }
                    if(input!=null||output!=null) listener.usage(input,output);
                    if(!delta.isEmpty()) {
                        if(content.length()+delta.length()>64000) throw invalid();
                        content.append(delta);listener.delta(delta);
                    }
                }
            }
            cancel.check();
            var calls=tools.complete();
            if(!terminal||!finished||(content.isEmpty()&&calls.isEmpty())) throw invalid();
            for(var call:calls)listener.toolCall(call);
            return new AiGenerationResult(provider,model,content.toString(),input,output);
        } catch(AiProviderException|java.util.concurrent.CancellationException e) {throw e;}
        catch(Exception e) {
            cancel.check();
            org.slf4j.LoggerFactory.getLogger(AiHttpTextStream.class).debug("AI stream transport failed exceptionType={}",e.getClass().getSimpleName());
            throw new AiProviderException(AiProviderException.Kind.TRANSIENT,e instanceof java.net.SocketTimeoutException?"AI stream timeout":"AI stream interrupted ("+e.getClass().getSimpleName()+")");
        } finally {if(connection!=null) connection.disconnect();}
    }
    private static Long number(JsonNode node,String key,Long before) {
        if(node.path(key).canConvertToLong()&&node.path(key).asLong()>=0)return Long.valueOf(node.path(key).asLong());
        return before;
    }
    private static String readLine(Reader reader) throws IOException {
        var text=new StringBuilder();int c;
        while((c=reader.read())!=-1) {if(c=='\n')break;if(c!='\r')text.append((char)c);if(text.length()>131072)throw new IOException("Event exceeds limit");}
        return c==-1&&text.isEmpty()?null:text.toString();
    }
    private static Duration retryAfter(String value) {
        if(value==null)return null;
        try{return Duration.ofSeconds(Math.clamp(Long.parseLong(value),0,3600));}
        catch(Exception e){try{return Duration.ofSeconds(Math.clamp(Duration.between(Instant.now(),ZonedDateTime.parse(value,java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()).getSeconds(),0,3600));}catch(Exception ignored){return null;}}
    }
    private static AiProviderException invalid() {return new AiProviderException(AiProviderException.Kind.INVALID_RESPONSE,"AI stream is incomplete or unsupported");}
}
