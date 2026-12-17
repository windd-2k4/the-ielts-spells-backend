package com.theieltsspells.shared.ai.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.shared.ai.*;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.*;
import org.springframework.web.client.RestClientException;

import java.util.*;

/** Text adapters. Image/audio requests remain routed only to clients declaring those capabilities. */
@Configuration
public class AdditionalAiModelClients {
    @Bean AiModelClient openAiClient(ObjectMapper json, AiRoutingProperties properties) {
        return new TextClient(json,properties,AiProvider.OPENAI);
    }
    @Bean AiModelClient openRouterClient(ObjectMapper json, AiRoutingProperties properties) {
        return new TextClient(json,properties,AiProvider.OPENROUTER);
    }
    @Bean AiModelClient anthropicClient(ObjectMapper json, AiRoutingProperties properties) {
        return new TextClient(json,properties,AiProvider.ANTHROPIC);
    }

    public static AiModelClient custom(ObjectMapper json,AiRoutingProperties properties,AiProvider provider,String endpoint) {
        return new TextClient(json,properties,provider,endpoint);
    }
    static final class TextClient extends AbstractHttpAiModelClient implements AiModelClient {
        private final AiProvider provider;
        private final String customEndpoint;
        TextClient(ObjectMapper json,AiRoutingProperties properties,AiProvider provider) {
            this(json,properties,provider,null);
        }
        TextClient(ObjectMapper json,AiRoutingProperties properties,AiProvider provider,String endpoint) {
            super(json,properties); this.provider=provider; this.customEndpoint=endpoint;
        }
        private String endpoint() {
            return customEndpoint==null?properties.provider(provider).getBaseUrl():CustomAiEndpoint.validate(customEndpoint,properties.isAllowPrivateCustomEndpoints());
        }
        @Override public AiProvider provider() { return provider; }
        @Override public List<String> listModels(String apiKey) {
            var headers=new HttpHeaders();
            if(provider==AiProvider.ANTHROPIC) {headers.set("x-api-key",apiKey);headers.set("anthropic-version","2023-06-01");}
            else headers.setBearerAuth(apiKey);
            return verifyModels(endpoint(),headers,false);
        }
        @Override public boolean supportsExplicitCredentials() { return true; }
        @Override public boolean supportsTextStreaming() { return !provider.custom(); }
        @Override public com.theieltsspells.shared.ai.AiGenerationResult stream(String model,com.theieltsspells.shared.ai.AiChatRequest request,String key,
                com.theieltsspells.shared.ai.AiCancellation cancellation,com.theieltsspells.shared.ai.AiTextStream listener) {
            return AiHttpTextStream.execute(objectMapper,provider,endpoint(),model,key,request,cancellation,listener);
        }
        @Override public boolean isConfigured() { return !properties.provider(provider).getApiKey().isBlank(); }
        @Override public AiGenerationResult generate(String model,AiGenerationRequest request) {
            return generate(model,request,properties.provider(provider).getApiKey());
        }
        @Override public AiGenerationResult generate(String model,AiGenerationRequest request,String apiKey) {
            boolean anthropic=provider==AiProvider.ANTHROPIC;
            Map<String,Object> body=new LinkedHashMap<>();
            body.put("model",model);
            body.put("stream",false);
            body.put(provider==AiProvider.OPENAI ? "max_completion_tokens" : "max_tokens",request.maxOutputTokens());
            if (anthropic) {
                body.put("system",request.systemPrompt());
                body.put("messages",List.of(Map.of("role","user","content",request.userPrompt())));
            } else {
                body.put("messages",List.of(Map.of("role","system","content",request.systemPrompt()),
                        Map.of("role","user","content",request.userPrompt())));
            }
            HttpHeaders headers=new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.setAccept(List.of(MediaType.APPLICATION_JSON));
            if (anthropic) {
                headers.set("x-api-key",apiKey);
                headers.set("anthropic-version","2023-06-01");
            } else headers.setBearerAuth(apiKey);
            String url=endpoint().replaceFirst("/+$","")+(anthropic?"/messages":"/chat/completions");
            try {
                var response=readObject(client(request.timeout()).postForObject(url,new HttpEntity<>(body,headers),String.class));
                String content;
                if (anthropic) {
                    if ("max_tokens".equals(response.get("stop_reason"))) throw invalid();
                    var blocks=response.get("content") instanceof List<?> values ? values : List.of();
                    content=blocks.stream().filter(Map.class::isInstance).map(Map.class::cast)
                            .filter(block -> "text".equals(block.get("type"))).map(block -> Objects.toString(block.get("text"),""))
                            .reduce("",String::concat).trim();
                } else {
                    var choices=response.get("choices") instanceof List<?> values ? values : List.of();
                    if (choices.isEmpty() || !(choices.getFirst() instanceof Map<?,?> choice)
                            || "length".equals(choice.get("finish_reason")) || !(choice.get("message") instanceof Map<?,?> message)) throw invalid();
                    content=Objects.toString(message.get("content"),"").trim();
                }
                if (content.isBlank()) throw invalid();
                return new AiGenerationResult(provider,model,content,AiGenerationResult.tokens(response.get("usage"),anthropic?"input_tokens":"prompt_tokens"),AiGenerationResult.tokens(response.get("usage"),anthropic?"output_tokens":"completion_tokens"));
            } catch (RestClientException exception) {
                throw translate(provider.name(),model,exception);
            }
        }
        private AiProviderException invalid() {
            return new AiProviderException(AiProviderException.Kind.INVALID_RESPONSE,"Provider returned empty or truncated text");
        }
    }
}
