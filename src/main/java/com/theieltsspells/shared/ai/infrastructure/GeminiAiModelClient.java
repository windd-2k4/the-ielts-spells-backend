package com.theieltsspells.shared.ai.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.shared.ai.AiGenerationRequest;
import com.theieltsspells.shared.ai.AiGenerationResult;
import com.theieltsspells.shared.ai.AiModelClient;
import com.theieltsspells.shared.ai.AiProvider;
import com.theieltsspells.shared.ai.AiProviderException;
import com.theieltsspells.shared.ai.AiRoutingProperties;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
public class GeminiAiModelClient extends AbstractHttpAiModelClient implements AiModelClient {

    public GeminiAiModelClient(ObjectMapper objectMapper, AiRoutingProperties properties) {
        super(objectMapper, properties);
    }

    @Override
    public AiProvider provider() {
        return AiProvider.GEMINI;
    }

    @Override public List<String> listModels(String apiKey) {
        var headers=new HttpHeaders();headers.set("x-goog-api-key",apiKey);
        return verifyModels(properties.getGemini().getBaseUrl(),headers,true);
    }

    @Override public boolean supportsExplicitCredentials() { return true; }
        @Override public boolean supportsTextStreaming() { return !provider().custom(); }
        @Override public com.theieltsspells.shared.ai.AiGenerationResult stream(String model,com.theieltsspells.shared.ai.AiChatRequest request,String key,
                com.theieltsspells.shared.ai.AiCancellation cancellation,com.theieltsspells.shared.ai.AiTextStream listener) {
            return AiHttpTextStream.execute(objectMapper,provider(),properties.getGemini().getBaseUrl(),model,key,request,cancellation,listener);
        }

    @Override
    public boolean isConfigured() {
        return !properties.getGemini().getApiKey().isBlank();
    }

    @Override
    public boolean supportsImages() {
        return true;
    }

    @Override
    public boolean supportsAudio() {
        return true;
    }

    @Override
    public AiGenerationResult generate(String model, AiGenerationRequest request) {
        return generate(model, request, properties.getGemini().getApiKey());
    }

    @Override
    public AiGenerationResult generate(String model, AiGenerationRequest request, String apiKey) {
        Map<String, Object> generationConfig = new LinkedHashMap<>();
        if (request.responseMimeType() != null && !request.responseMimeType().isBlank()) {
            generationConfig.put("responseMimeType", request.responseMimeType());
        }
        generationConfig.put("maxOutputTokens", request.maxOutputTokens());
        if (request.temperature() != null && !model.startsWith("gemini-3.5")) {
            generationConfig.put("temperature", request.temperature());
        }
        if (request.disableReasoning() && (model.startsWith("gemini-2.5") || model.startsWith("gemini-2.0"))) {
            generationConfig.put("thinkingConfig", Map.of("thinkingBudget", 0));
        }
        var parts = new ArrayList<Map<String, Object>>();
        parts.add(Map.of("text", request.systemPrompt() + "\n" + request.userPrompt()));
        request.images().forEach(image -> parts.add(Map.of("inlineData", Map.of(
                "mimeType", image.mimeType(), "data", image.base64Data()))));
        request.audio().forEach(audio -> parts.add(Map.of("inlineData", Map.of(
                "mimeType", audio.mimeType(), "data", audio.base64Data()))));
        Map<String, Object> body = Map.of(
                "contents", List.of(Map.of("parts", parts)),
                "generationConfig", generationConfig
        );

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        headers.set("x-goog-api-key", apiKey);

        String url = stripTrailingSlash(properties.getGemini().getBaseUrl())
                + "/models/" + model + ":generateContent";
        try {
            String rawResponse = client(request.timeout()).postForObject(
                    url, new HttpEntity<>(body, headers), String.class
            );
            Map<String, Object> response = readObject(rawResponse);
            List<?> candidates = list(response.get("candidates"));
            if (candidates.isEmpty()) {
                throw new AiProviderException(AiProviderException.Kind.INVALID_RESPONSE,
                        "Gemini response has no candidates");
            }
            Map<?, ?> candidate = map(candidates.getFirst());
            if ("MAX_TOKENS".equalsIgnoreCase(text(candidate.get("finishReason")))) {
                throw new AiProviderException(AiProviderException.Kind.INVALID_RESPONSE,
                        "Gemini response was truncated");
            }
            List<?> responseParts = list(map(candidate.get("content")).get("parts"));
            if (responseParts.isEmpty()) {
                throw new AiProviderException(AiProviderException.Kind.INVALID_RESPONSE,
                        "Gemini response has no content");
            }
            StringBuilder contentBuilder = new StringBuilder();
            for (Object p : responseParts) {
                Map<?, ?> partMap = map(p);
                if (Boolean.TRUE.equals(partMap.get("thought"))) {
                    continue;
                }
                String t = text(partMap.get("text"));
                if (!t.isBlank()) {
                    contentBuilder.append(t);
                }
            }
            String content = contentBuilder.toString().trim();
            if (content.isBlank()) {
                throw new AiProviderException(AiProviderException.Kind.INVALID_RESPONSE,
                        "Gemini response has empty content");
            }
            return new AiGenerationResult(provider(), model, content, AiGenerationResult.tokens(response.get("usageMetadata"),"promptTokenCount"),AiGenerationResult.tokens(response.get("usageMetadata"),"candidatesTokenCount"));
        } catch (AiProviderException exception) {
            throw exception;
        } catch (RestClientException exception) {
            throw translate("Gemini", model, exception);
        }
    }

    private static String stripTrailingSlash(String value) {
        return value == null ? "" : value.replaceFirst("/+$", "");
    }

    private static String text(Object value) {
        return value == null ? "" : value.toString().trim();
    }

    private static List<?> list(Object value) {
        return value instanceof List<?> values ? values : List.of();
    }

    private static Map<?, ?> map(Object value) {
        return value instanceof Map<?, ?> result ? result : Map.of();
    }
}
