package com.theieltsspells.reporting.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;

@Component
public class SupabaseEgressClient {
    private final RestClient client;
    private final String organization;
    private final String token;

    @Autowired
    public SupabaseEgressClient(@Value("${SUPABASE_ORG_SLUG:}") String organization,
                                @Value("${SUPABASE_MANAGEMENT_TOKEN:}") String token) {
        this(organization, token, clientBuilder());
    }

    SupabaseEgressClient(String organization, String token, RestClient.Builder builder) {
        this.organization = organization.strip();
        this.token = token.strip();
        this.client = builder.baseUrl("https://api.supabase.com/v2/organizations/{slug}").build();
    }

    private static RestClient.Builder clientBuilder() {
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(6));
        return RestClient.builder().requestFactory(factory);
    }

    public record Egress(BigDecimal remainingGb, BigDecimal quotaGb, Instant fetchedAt) {}

    public Egress current() {
        if (token.isEmpty() || !organization.matches("[a-zA-Z0-9_-]+")) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Chưa cấu hình Supabase Usage");
        }
        try {
            JsonNode subscription = attributes(client.get().uri("/billing/subscription", organization));
            Instant now = Instant.now();
            Instant start = Instant.parse(subscription.at("/billing_cycle/start").asText());
            Instant end = Instant.parse(subscription.at("/billing_cycle/end").asText());
            if (!start.isBefore(now) || !now.isBefore(end)) throw invalidData();
            BigDecimal quota = uncachedQuota(subscription.path("rates"), now);
            JsonNode usage = attributes(client.get().uri(builder -> builder.path("/usage/meters/egress")
                    .queryParam("start_at", start).queryParam("end_at", now)
                    .queryParam("variants", "uncached").build(organization)));
            // Both quantities use bytes. Cached egress has its own allowance.
            BigDecimal used = bytes(usage.at("/summary/quantity"));
            for (JsonNode variant : usage.at("/summary/variants")) {
                if (!"uncached".equals(variant.path("variant").asText())) throw invalidData();
            }
            return new Egress(quota.subtract(used).max(BigDecimal.ZERO).movePointLeft(9),
                    quota.movePointLeft(9), now);
        } catch (RestClientResponseException ex) {
            String message = switch (ex.getStatusCode().value()) {
                case 401, 403 -> "Kiểm tra token và quyền đọc Supabase";
                case 429 -> "Supabase đang giới hạn lượt tải. Thử lại sau";
                default -> "Không tải được Egress từ Supabase";
            };
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, message);
        } catch (RestClientException | DateTimeParseException ex) {
            throw invalidData();
        }
    }

    private JsonNode attributes(RestClient.RequestHeadersSpec<?> request) {
        JsonNode body = request.headers(headers -> headers.setBearerAuth(token)).retrieve().body(JsonNode.class);
        if (body == null || !body.at("/data/attributes").isObject()) throw invalidData();
        return body.at("/data/attributes");
    }

    private static BigDecimal uncachedQuota(JsonNode rates, Instant now) {
        for (JsonNode rate : rates) {
            if (!"egress".equals(rate.path("meter").asText())
                    || !"uncached".equals(rate.path("variant").asText())) continue;
            JsonNode until = rate.path("effective_to");
            if (until.isTextual() && !Instant.parse(until.asText()).isAfter(now)) continue;
            if (!"organization".equals(rate.at("/included/scope").asText())) throw invalidData();
            return bytes(rate.at("/included/quantity"));
        }
        throw invalidData();
    }

    private static BigDecimal bytes(JsonNode quantity) {
        if (!quantity.isNumber() || quantity.decimalValue().signum() < 0) throw invalidData();
        return quantity.decimalValue();
    }

    private static ResponseStatusException invalidData() {
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Chưa lấy được dữ liệu Egress hợp lệ");
    }
}
