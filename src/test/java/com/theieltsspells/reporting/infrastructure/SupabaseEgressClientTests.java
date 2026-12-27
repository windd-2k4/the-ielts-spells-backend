package com.theieltsspells.reporting.infrastructure;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class SupabaseEgressClientTests {
    private static final String BASE = "https://api.supabase.com/v2/organizations/demo";
    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final SupabaseEgressClient client = new SupabaseEgressClient("demo", "fixture", builder);

    private void respond(String summary) {
        Instant start = Instant.now().minusSeconds(86400);
        server.expect(requestTo(BASE + "/billing/subscription")).andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer fixture"))
                .andRespond(withSuccess("""
                        {"data":{"attributes":{"billing_cycle":{"start":"%s","end":"%s"},"rates":[
                          {"meter":"egress","variant":"cached","included":{"scope":"organization","quantity":1000}},
                          {"meter":"egress","variant":"uncached","included":{"scope":"organization","quantity":250000000000}}
                        ]}}}
                        """.formatted(start, start.plusSeconds(2592000)), MediaType.APPLICATION_JSON));
        server.expect(requestTo(startsWith(BASE + "/usage/meters/egress?")))
                .andExpect(method(HttpMethod.GET)).andExpect(queryParam("variants", "uncached"))
                .andExpect(queryParam("start_at", start.toString())).andExpect(queryParam("end_at", startsWith("2")))
                .andRespond(withSuccess("""
                        {"data":{"attributes":{"summary":%s}}}
                        """.formatted(summary), MediaType.APPLICATION_JSON));
    }

    @Test
    void readsOnlyUncachedBytesInTheCurrentCycle() {
        respond("""
                {"quantity":7835000000,"variants":[{"variant":"uncached","quantity":7835000000}]}
                """);
        var result = client.current();
        assertThat(result.quotaGb()).isEqualByComparingTo("250");
        assertThat(result.remainingGb()).isEqualByComparingTo("242.165");
        server.verify();
    }

    @Test
    void clampsOverageAtZero() {
        respond("{\"quantity\":251000000000}");
        assertThat(client.current().remainingGb()).isZero();
    }

    @Test
    void missingUsageIsNotZeroUsage() {
        respond("{}");
        assertThatThrownBy(client::current).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void neverReturnsRawProviderFailures() {
        server.expect(requestTo(BASE + "/billing/subscription"))
                .andRespond(withStatus(HttpStatus.FORBIDDEN).body("internal details"));
        assertThatThrownBy(client::current).isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("502").hasMessageNotContaining("internal details");
    }
}
