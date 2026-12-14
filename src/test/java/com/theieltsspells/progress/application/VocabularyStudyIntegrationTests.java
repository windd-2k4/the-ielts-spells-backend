package com.theieltsspells.progress.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.theieltsspells.progress.application.dto.ReviewVocabularyCardRequest;
import com.theieltsspells.progress.application.dto.VocabularyReviewRating;
import com.theieltsspells.shared.application.ConflictException;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import java.net.URI;
import java.net.http.*;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.security.interfaces.RSAPrivateKey;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@org.springframework.test.context.ContextConfiguration(classes = {com.theieltsspells.NonFinancialIntegrationApplication.class, VocabularyStudyIntegrationTests.TokenConfiguration.class})
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.config.import=", "app.dictionary.seed-on-startup=false", "app.speech.warmup-enabled=false",
        "app.writing-evaluation.enabled=false", "app.zoom.enabled=false"})
@AutoConfigureMockMvc
@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
class VocabularyStudyIntegrationTests {
    static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:16-alpine");
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        DB.start(); r.add("spring.datasource.url", DB::getJdbcUrl);
        r.add("spring.datasource.username", DB::getUsername); r.add("spring.datasource.password", DB::getPassword);
    }
    @TestConfiguration(proxyBeanMethods = false)
    static class TokenConfiguration {
        static final RSAKey KEY = key();
        private static RSAKey key() {
            try {
                var generator = KeyPairGenerator.getInstance("RSA"); generator.initialize(2048);
                var pair = generator.generateKeyPair();
                return new RSAKey.Builder((RSAPublicKey) pair.getPublic()).privateKey((RSAPrivateKey) pair.getPrivate()).keyID("fsrs-test").build();
            } catch (Exception e) { throw new IllegalStateException(e); }
        }
        @Bean @Primary JwtDecoder fsrsTestDecoder() throws Exception { return NimbusJwtDecoder.withPublicKey(KEY.toRSAPublicKey()).build(); }
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired VocabularyStudyService service;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @LocalServerPort int port;
    UUID student, topic, card;
    static final String BASE = "/api/v1/student/vocabulary";

    @BeforeEach void seed() {
        student = person(); topic = topic(student); card = card(student, topic, "resilient", "kiên cường");
    }
    UUID person() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values(?)", id);
        jdbc.update("insert into profiles(id,full_name,email) values(?,'FSRS Student',?)", id, id + "@example.test");
        jdbc.update("insert into student_profiles(user_id,student_code) values(?,?)", id, "FSRS-" + id);
        return id;
    }
    UUID topic(UUID owner) {
        return jdbc.queryForObject("insert into student_vocabulary_topics(student_id,name) values(?,?) returning id", UUID.class, owner, "Topic " + UUID.randomUUID());
    }
    UUID card(UUID owner, UUID topicId, String term, String meaning) {
        return jdbc.queryForObject("""
                insert into student_vocabulary(student_id,topic_id,term,meaning,mastery_level,last_reviewed_at,example_sentence,note,source_label)
                values(?,?,?,?,5,'2020-01-01T00:00:00Z','Legacy example','Legacy note','Legacy source') returning id
                """, UUID.class, owner, topicId, term, meaning);
    }
    ReviewVocabularyCardRequest request(VocabularyReviewRating rating, int count) { return new ReviewVocabularyCardRequest(UUID.randomUUID(), rating, count); }
    org.springframework.test.web.servlet.request.RequestPostProcessor actor(UUID id, String role) {
        return jwt().jwt(j -> j.subject(id.toString())).authorities(new SimpleGrantedAuthority(role));
    }
    int logs() { return jdbc.queryForObject("select count(*) from student_vocabulary_reviews where student_id=?", Integer.class, student); }

    @Test void legacyVocabularyIsUnchangedAndMissingMeaningsDoNotEnterTheQueue() {
        card(student, topic, "shade", "  ");
        var original = jdbc.queryForMap("select * from student_vocabulary where id=?", card);
        var queue = service.study(student, topic);
        assertThat(queue.desiredRetention()).isEqualTo(.9);
        assertThat(queue.cards()).hasSize(1);
        assertThat(queue.cards().getFirst().state()).isEqualTo("NEW");
        assertThat(queue.cards().getFirst().reviewCount()).isZero();
        assertThat(queue.missingMeaningCount()).isEqualTo(1);
        assertThat(logs()).isZero();
        service.review(student, card, request(VocabularyReviewRating.GOOD, 0));
        assertThat(jdbc.queryForMap("select * from student_vocabulary where id=?", card)).isEqualTo(original);
        assertThat(service.study(student, topic).cards()).isEmpty();
        assertThat(service.study(student, topic).nextDueAt()).isNotNull();
    }

    @Test void allFourRatingsPersistAtomicStateAndRetriesAreIdempotent() throws Exception {
        for (var rating : VocabularyReviewRating.values()) {
            UUID id = card(student, topic, rating.name(), "meaning");
            var request = request(rating, 0);
            var result = service.review(student, id, request);
            assertThat(result.reviewCount()).isEqualTo(1);
            assertThat(result.stability()).isPositive();
            assertThat(result.dueAt()).isAfter(OffsetDateTime.now());
            assertThat(service.review(student, id, request).dueAt()).isEqualTo(result.dueAt());
            mvc.perform(post(BASE + "/cards/" + id + "/reviews").with(actor(student,"student"))
                    .contentType("application/json").content(json.writeValueAsBytes(request(rating, 0))))
                    .andExpect(status().isConflict());
        }
        assertThat(logs()).isEqualTo(4);
        assertThat(jdbc.queryForObject("select min(desired_retention) from student_vocabulary_memory where card_id in(select id from student_vocabulary where student_id=?)", Double.class, student)).isEqualTo(.9);
    }

    @Test void dueCardsComeBeforeNewCardsAndFutureCardsStayOutOfTheQueue() {
        UUID due = card(student, topic, "due", "meaning");
        service.review(student, due, request(VocabularyReviewRating.EASY, 0));
        makeDue(due);
        UUID future = card(student, topic, "future", "meaning");
        service.review(student, future, request(VocabularyReviewRating.EASY, 0));
        var queue = service.study(student, topic);
        assertThat(queue.dueCount()).isEqualTo(1);
        assertThat(queue.cards().getFirst().card().id()).isEqualTo(due);
        assertThat(queue.cards()).noneMatch(c -> c.card().id().equals(future));
        var result = service.review(student, due, request(VocabularyReviewRating.AGAIN, 1));
        assertThat(result.state()).isEqualTo("RELEARNING");
        assertThat(result.reviewCount()).isEqualTo(2);
        assertThat(jdbc.queryForObject("select lapse_count from student_vocabulary_memory where card_id=?", Integer.class, due)).isEqualTo(1);
        assertThatThrownBy(() -> service.review(student, due, request(VocabularyReviewRating.GOOD, 2))).isInstanceOf(ConflictException.class);
    }

    @Test void dailyNewLimitIsSharedAcrossTopicsAndNeverBlocksDueReviews() throws Exception {
        UUID second = topic(student);
        for (int i = 0; i < 20; i++) {
            UUID id = i == 0 ? card : card(student, i % 2 == 0 ? topic : second, "new-" + i, "meaning");
            service.review(student, id, request(VocabularyReviewRating.GOOD, 0));
        }
        UUID extra = card(student, second, "extra", "meaning");
        assertThat(service.study(student, second).newRemainingToday()).isZero();
        assertThat(service.study(student, second).cards()).isEmpty();
        mvc.perform(post(BASE + "/cards/" + extra + "/reviews").with(actor(student,"student"))
                .contentType("application/json").content(json.writeValueAsBytes(request(VocabularyReviewRating.GOOD, 0))))
                .andExpect(status().isUnprocessableEntity());
        makeDue(card);
        assertThat(service.study(student, topic).cards()).hasSize(1);
        service.review(student, card, request(VocabularyReviewRating.GOOD, 1));
        assertThat(logs()).isEqualTo(21);
        // Quota resets at the Vietnamese calendar-day boundary; existing FSRS state remains.
        jdbc.update("update student_vocabulary_reviews set reviewed_at=reviewed_at-interval '2 days' where student_id=?", student);
        assertThat(service.study(student, second).newRemainingToday()).isEqualTo(20);
    }

    @Test void concurrentReviewsOfOneCardOnlyCommitOnce() throws Exception {
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) futures.add(pool.submit(() -> {
                start.await();
                try { service.review(student, card, request(VocabularyReviewRating.GOOD, 0)); return true; }
                catch (ConflictException e) { return false; }
            }));
            start.countDown();
            int successes = 0;
            for (var future : futures) if (future.get(20, TimeUnit.SECONDS)) successes++;
            assertThat(successes).isEqualTo(1);
        }
        assertThat(logs()).isEqualTo(1);
    }

    @Test void endpointsEnforceOwnershipPermissionsAndInputValidation() throws Exception {
        UUID other = person();
        mvc.perform(get(BASE + "/study")).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + "/study").with(actor(student,"unknown"))).andExpect(status().isForbidden());
        mvc.perform(get(BASE + "/study?topicId=invalid").with(actor(student,"student"))).andExpect(status().isBadRequest());
        mvc.perform(get(BASE + "/study?topicId=" + topic).with(actor(other,"student"))).andExpect(status().isNotFound());
        mvc.perform(post(BASE + "/cards/" + card + "/reviews").with(actor(other,"student"))
                .contentType("application/json").content(json.writeValueAsBytes(request(VocabularyReviewRating.GOOD,0)))).andExpect(status().isNotFound());
        mvc.perform(post(BASE + "/cards/" + card + "/reviews").with(actor(student,"unknown"))
                .contentType("application/json").content(json.writeValueAsBytes(request(VocabularyReviewRating.GOOD,0)))).andExpect(status().isForbidden());
        for (String body : List.of("{}", "{\"rating\":\"INVALID\"}", "{\"reviewId\":\"not-uuid\"}",
                "{\"reviewId\":\"" + UUID.randomUUID() + "\",\"rating\":\"GOOD\",\"expectedReviewCount\":-1}")) {
            mvc.perform(post(BASE + "/cards/" + card + "/reviews").with(actor(student,"student"))
                    .contentType("application/json").content(body)).andExpect(status().isBadRequest());
        }
        UUID incomplete = card(student, topic, "incomplete", null);
        mvc.perform(post(BASE + "/cards/" + incomplete + "/reviews").with(actor(student,"student"))
                .contentType("application/json").content(json.writeValueAsBytes(request(VocabularyReviewRating.GOOD,0)))).andExpect(status().isUnprocessableEntity());
        assertThat(logs()).isZero();
    }

    @Test void simultaneousNewCardsCannotExceedTheDailyLimitAcrossTopics() throws Exception {
        for (int i = 0; i < 19; i++) {
            service.review(student, card(student, topic, "used-" + i, "meaning"), request(VocabularyReviewRating.GOOD, 0));
        }
        UUID otherCard = card(student, topic(student), "other-topic", "meaning");
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (UUID id : List.of(card, otherCard)) futures.add(pool.submit(() -> {
                start.await();
                try { service.review(student, id, request(VocabularyReviewRating.GOOD, 0)); return true; }
                catch (com.theieltsspells.shared.application.BusinessRuleException e) { return false; }
            }));
            start.countDown();
            int successes = 0;
            for (var future : futures) if (future.get(20, TimeUnit.SECONDS)) successes++;
            assertThat(successes).isEqualTo(1);
        }
        assertThat(logs()).isEqualTo(20);
        assertThat(service.study(student, null).newRemainingToday()).isZero();
    }

    @Test void reusingAReviewIdForAnotherRatingOrCardDoesNotChangeMemory() {
        var original = request(VocabularyReviewRating.GOOD, 0);
        service.review(student, card, original);
        assertThatThrownBy(() -> service.review(student, card,
                new ReviewVocabularyCardRequest(original.reviewId(), VocabularyReviewRating.AGAIN, 0))).isInstanceOf(ConflictException.class);
        UUID second = card(student, topic, "second", "meaning");
        assertThatThrownBy(() -> service.review(student, second, original)).isInstanceOf(ConflictException.class);
        assertThat(logs()).isEqualTo(1);
    }

    @Test void realHttpWithSignedBearerTokenSchedulesAndPersistsToPostgres() throws Exception {
        var encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(TokenConfiguration.KEY)));
        var claims = JwtClaimsSet.builder().subject(student.toString()).issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300)).claim("user_roles", List.of("student")).build();
        String token = encoder.encode(JwtEncoderParameters.from(claims)).getTokenValue();
        var client = HttpClient.newHttpClient();
        var queue = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + BASE + "/study?topicId=" + topic))
                .header("Authorization", "Bearer " + token).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(queue.statusCode()).isEqualTo(200);
        assertThat(json.readTree(queue.body()).path("cards").size()).isEqualTo(1);
        var req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + BASE + "/cards/" + card + "/reviews"))
                .header("Authorization", "Bearer " + token).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(request(VocabularyReviewRating.EASY,0)))).build();
        for (int retry = 0; retry < 2; retry++) {
            var response = client.send(req, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
            JsonNode body = json.readTree(response.body());
            assertThat(body.path("state").asText()).isEqualTo("REVIEW");
            assertThat(body.path("reviewCount").asInt()).isEqualTo(1);
        }
        assertThat(logs()).isEqualTo(1);
    }

    void makeDue(UUID id) {
        jdbc.update("update student_vocabulary_memory set last_review_at=now()-interval '5 days',due_at=now()-interval '1 day' where card_id=?", id);
    }
}
