package com.theieltsspells.testing.application;

import org.junit.jupiter.api.Test;
import com.theieltsspells.shared.application.BusinessRuleException;
import java.time.OffsetDateTime;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

/** Reuses the isolated PostgreSQL/auth fixture and its owner-access regression checks. */
class ListeningExamTimingIntegrationTests extends AttemptAnnotationsIntegrationTests {
    @Test void signedHttpRequestsStartTimingAndRestoreReviewWithoutExtendingItsDeadline() throws Exception {
        var encoder = new org.springframework.security.oauth2.jwt.NimbusJwtEncoder(new com.nimbusds.jose.jwk.source.ImmutableJWKSet<>(new com.nimbusds.jose.jwk.JWKSet(TokenConfiguration.KEY)));
        var claims = org.springframework.security.oauth2.jwt.JwtClaimsSet.builder().subject(student.toString()).issuedAt(java.time.Instant.now())
                .expiresAt(java.time.Instant.now().plusSeconds(300)).claim("user_roles", java.util.List.of("student")).build();
        String token = encoder.encode(org.springframework.security.oauth2.jwt.JwtEncoderParameters.from(claims)).getTokenValue();
        UUID id = attempt("LISTENING", "IN_PROGRESS");
        String url = "http://127.0.0.1:" + port + "/api/v1/student/listening/attempts/" + id;
        var client = java.net.http.HttpClient.newHttpClient();
        var start = client.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(url + "/listening-timing?audioSeconds=90&reviewSeconds=120"))
                .header("Authorization", "Bearer " + token).POST(java.net.http.HttpRequest.BodyPublishers.noBody()).build(), java.net.http.HttpResponse.BodyHandlers.ofString());
        assertThat(start.statusCode()).isEqualTo(200);
        assertThat(json.readTree(start.body()).path("listeningReviewSeconds").asInt()).isEqualTo(120);
        var finish = java.net.http.HttpRequest.newBuilder(java.net.URI.create(url + "/listening-audio-finished"))
                .header("Authorization", "Bearer " + token).POST(java.net.http.HttpRequest.BodyPublishers.noBody()).build();
        var first = client.send(finish, java.net.http.HttpResponse.BodyHandlers.ofString());
        var second = client.send(finish, java.net.http.HttpResponse.BodyHandlers.ofString());
        assertThat(first.statusCode()).isEqualTo(200); assertThat(second.statusCode()).isEqualTo(200);
        assertThat(json.readTree(first.body()).path("listeningAudioFinished").asBoolean()).isTrue();
        assertThat(json.readTree(second.body()).path("expiresAt")).isEqualTo(json.readTree(first.body()).path("expiresAt"));
        // Advance only this isolated fixture's deadline, then exercise the real submit endpoint.
        jdbc.update("update test_attempts set expires_at=clock_timestamp()-interval '1 second' where id=?", id);
        var submit = java.net.http.HttpRequest.newBuilder(java.net.URI.create(url + "/submit"))
                .header("Authorization", "Bearer " + token).POST(java.net.http.HttpRequest.BodyPublishers.noBody()).build();
        var submitted = client.send(submit, java.net.http.HttpResponse.BodyHandlers.ofString());
        assertThat(submitted.statusCode()).isEqualTo(200);
        assertThat(json.readTree(submitted.body()).path("status").asText()).isEqualTo("EXPIRED");
        assertThat(jdbc.queryForObject("select submitted_at from test_attempts where id=?", OffsetDateTime.class, id)).isNotNull();
        var repeated = client.send(submit, java.net.http.HttpResponse.BodyHandlers.ofString());
        assertThat(repeated.statusCode()).isEqualTo(200);
        assertThat(json.readTree(repeated.body()).path("submittedAt")).isEqualTo(json.readTree(submitted.body()).path("submittedAt"));
    }

    @Test void legacyListeningWithoutFullAudioMetadataSupportsReviewAndCannotRestartIt() {
        UUID id = attempt("LISTENING", "IN_PROGRESS");
        var configured = reading.configureListeningTiming(id, student, 180, 120);
        assertThat(configured.remainingSeconds()).isBetween(299L, 300L);
        assertThat(configured.listeningReviewSeconds()).isEqualTo(120);
        assertThat(configured.listeningAudioFinished()).isFalse();
        var review = reading.finishListeningAudio(id, student);
        assertThat(review.remainingSeconds()).isBetween(119L, 120L);
        assertThat(review.listeningAudioFinished()).isTrue();
        var deadline = review.expiresAt();
        assertThat(reading.finishListeningAudio(id, student).expiresAt()).isEqualTo(deadline);
        var reconfigured = reading.configureListeningTiming(id, student, 7200, 60);
        assertThat(reconfigured.expiresAt()).isEqualTo(deadline);
        assertThat(reconfigured.listeningReviewSeconds()).isEqualTo(120);
        assertThat(reconfigured.listeningAudioFinished()).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from test_attempt_responses where attempt_id=?", Integer.class, id)).isZero();
    }

    @Test void resumeKeepsTheConfiguredBudgetAndOriginalDurationChoiceRemainsAvailable() {
        UUID id = attempt("LISTENING", "IN_PROGRESS");
        reading.configureListeningTiming(id, student, 180, 120);
        reading.pauseAttempt(id, student);
        var resumed = reading.configureListeningTiming(id, student, 180, 120);
        assertThat(resumed.remainingSeconds()).isBetween(298L, 300L);
        assertThat(resumed.listeningAudioFinished()).isFalse();
        UUID original = attempt("LISTENING", "IN_PROGRESS");
        var fixed = reading.configureListeningTiming(original, student, 180, 0);
        assertThat(fixed.remainingSeconds()).isBetween(3598L, 3600L);
        assertThat(reading.finishListeningAudio(original, student).expiresAt()).isEqualTo(fixed.expiresAt());
    }

    @Test void rejectsNonListeningOtherStudentsExpiredAttemptsAndInvalidTiming() {
        UUID id = attempt("LISTENING", "IN_PROGRESS");
        assertThatThrownBy(() -> reading.configureListeningTiming(id, other, 180, 120)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> reading.finishListeningAudio(id, other)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> reading.configureListeningTiming(id, student, 0, 120)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> reading.configureListeningTiming(id, student, 180, 121)).isInstanceOf(BusinessRuleException.class);
        UUID readingId = attempt("READING", "IN_PROGRESS");
        assertThatThrownBy(() -> reading.configureListeningTiming(readingId, student, 180, 120)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> reading.finishListeningAudio(readingId, student)).isInstanceOf(BusinessRuleException.class);
        jdbc.update("update test_attempts set expires_at=? where id=?", OffsetDateTime.now().minusSeconds(2), id);
        assertThatThrownBy(() -> reading.configureListeningTiming(id, student, 180, 120)).isInstanceOf(BusinessRuleException.class);
    }
}
