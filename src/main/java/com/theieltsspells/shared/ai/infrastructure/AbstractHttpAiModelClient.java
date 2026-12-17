package com.theieltsspells.shared.ai.infrastructure;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.shared.ai.AiProviderException;
import com.theieltsspells.shared.ai.AiRoutingProperties;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

abstract class AbstractHttpAiModelClient {

    protected final ObjectMapper objectMapper;
    protected final AiRoutingProperties properties;
    private final Map<Long, RestTemplate> clients = new ConcurrentHashMap<>();

    protected AbstractHttpAiModelClient(ObjectMapper objectMapper, AiRoutingProperties properties) {
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    protected RestTemplate client(Duration readTimeout) {
        long timeoutMillis = Math.max(1_000, Math.min(readTimeout.toMillis(), 600_000));
        return clients.computeIfAbsent(timeoutMillis, ignored -> {
            SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory() {
                @Override protected void prepareConnection(java.net.HttpURLConnection connection,String method) throws java.io.IOException {
                    super.prepareConnection(connection,method);
                    connection.setInstanceFollowRedirects(false);
                }
            };
            int connectMillis = Math.max(1_000, Math.min(properties.getConnectTimeoutSeconds() * 1_000, 60_000));
            factory.setConnectTimeout(Duration.ofMillis(connectMillis));
            factory.setReadTimeout(Duration.ofMillis(timeoutMillis));
            return new RestTemplate(factory);
        });
    }

    protected Map<String, Object> readObject(String json) {
        if (json == null || json.isBlank()) {
            throw new AiProviderException(AiProviderException.Kind.INVALID_RESPONSE,
                    "Provider returned an empty response");
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() { });
        } catch (Exception exception) {
            throw new AiProviderException(AiProviderException.Kind.INVALID_RESPONSE,
                    "Provider returned malformed JSON");
        }
    }

    protected java.util.List<String> verifyModels(String baseUrl, org.springframework.http.HttpHeaders headers, boolean gemini) {
        try {
            var response=client(Duration.ofSeconds(15)).exchange(baseUrl.replaceFirst("/+$","")+"/models",
                    org.springframework.http.HttpMethod.GET,new org.springframework.http.HttpEntity<>(headers),String.class);
            var body=readObject(response.getBody());
            Object value=body.get(gemini?"models":"data");
            if (!(value instanceof java.util.List<?> models)) throw new AiProviderException(AiProviderException.Kind.INVALID_RESPONSE,"Provider did not return a model list");
            return models.stream().filter(Map.class::isInstance).map(Map.class::cast)
                    .filter(m -> !gemini || m.get("supportedGenerationMethods") instanceof java.util.List<?> methods && methods.contains("generateContent"))
                    .map(m->java.util.Objects.toString(m.get(gemini?"name":"id"),""))
                    .map(m->gemini?m.replaceFirst("^models/",""):m)
                    .filter(m->m.matches("[A-Za-z0-9][A-Za-z0-9._/:-]{0,159}")).distinct().limit(1000).toList();
        } catch(RestClientException e) { throw translate("AI","models",e); }
    }

    protected AiProviderException translate(String provider, String model, RestClientException exception) {
        // HTTP exceptions can retain provider response bodies or sensitive request URLs.
        // Keep only the classified, sanitized message when errors cross the adapter boundary.
        String prefix = provider + " model " + model + " request failed";
        if (exception instanceof ResourceAccessException) {
            return new AiProviderException(AiProviderException.Kind.TRANSIENT,
                    prefix + " because of a timeout or network error");
        }
        if (exception instanceof HttpStatusCodeException statusException) {
            HttpStatusCode status = statusException.getStatusCode();
            if (status.value() == 404 || status.value() == 410) {
                return new AiProviderException(AiProviderException.Kind.MODEL_UNAVAILABLE,
                        prefix + " because the model was not found");
            }
            if (status.value() == 401 || status.value() == 403) {
                return new AiProviderException(AiProviderException.Kind.PROVIDER_CONFIGURATION,
                        prefix + " because provider credentials or permissions are invalid");
            }
            if (status.value() == 408 || status.value() == 409 || status.value() == 429 || status.is5xxServerError()) {
                return new AiProviderException(AiProviderException.Kind.TRANSIENT,
                        prefix + " with transient HTTP status " + status.value())
                        .metadata(status.value(),retryAfter(statusException));
            }
            return new AiProviderException(AiProviderException.Kind.INVALID_REQUEST,
                    prefix + " with non-retryable HTTP status " + status.value());
        }
        return new AiProviderException(AiProviderException.Kind.TRANSIENT, prefix);
    }

    private Duration retryAfter(HttpStatusCodeException exception) {
        var headers=exception.getResponseHeaders();
        String value=headers==null?null:headers.getFirst("Retry-After");
        if(value==null) return null;
        try { return Duration.ofSeconds(Math.clamp(Long.parseLong(value),0,3600)); }
        catch(Exception ignored) {
            try {
                long seconds=java.time.Duration.between(java.time.Instant.now(),java.time.ZonedDateTime.parse(value,
                        java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()).getSeconds();
                return Duration.ofSeconds(Math.clamp(seconds,0,3600));
            } catch(Exception invalid) { return null; }
        }
    }
}
