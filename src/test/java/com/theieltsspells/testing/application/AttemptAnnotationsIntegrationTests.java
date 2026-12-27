package com.theieltsspells.testing.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.shared.application.BusinessRuleException;
import com.theieltsspells.testing.application.dto.SaveReadingAnnotationRequest;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@org.springframework.test.context.ContextConfiguration(classes = {com.theieltsspells.NonFinancialIntegrationApplication.class, AttemptAnnotationsIntegrationTests.TokenConfiguration.class})
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"spring.config.import=", "app.dictionary.seed-on-startup=false", "app.speech.warmup-enabled=false", "app.writing-evaluation.enabled=false", "app.zoom.enabled=false"})
@AutoConfigureMockMvc
@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
class AttemptAnnotationsIntegrationTests {
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    static class TokenConfiguration {
        static final com.nimbusds.jose.jwk.RSAKey KEY = key();
        private static com.nimbusds.jose.jwk.RSAKey key() {
            try {
                var generator = java.security.KeyPairGenerator.getInstance("RSA"); generator.initialize(2048);
                var pair = generator.generateKeyPair();
                return new com.nimbusds.jose.jwk.RSAKey.Builder((java.security.interfaces.RSAPublicKey) pair.getPublic())
                        .privateKey((java.security.interfaces.RSAPrivateKey) pair.getPrivate()).keyID("annotations-test").build();
            } catch (Exception failure) { throw new IllegalStateException(failure); }
        }
        @org.springframework.context.annotation.Bean @org.springframework.context.annotation.Primary
        org.springframework.security.oauth2.jwt.JwtDecoder annotationsDecoder() throws Exception {
            return org.springframework.security.oauth2.jwt.NimbusJwtDecoder.withPublicKey(KEY.toRSAPublicKey()).build();
        }
    }
    @org.springframework.boot.test.web.server.LocalServerPort int port;
    static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:16-alpine");
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        DB.start(); r.add("spring.datasource.url", DB::getJdbcUrl); r.add("spring.datasource.username", DB::getUsername); r.add("spring.datasource.password", DB::getPassword);
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired StudentAttemptAnnotationService service;
    @Autowired StudentReadingDeliveryService reading;
    @Autowired PracticeBankAccessService practiceBankAccessService;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    UUID student, other;
    @BeforeEach void seed() {
        student = person();
        other = person();
        for (UUID account : List.of(student, other)) {
            var code = practiceBankAccessService.create(
                    new com.theieltsspells.testing.application.dto.PracticeBankAccessDtos.CreateCodeRequest(
                            "Attempt integration", "INTERNAL", null, 1), account);
            practiceBankAccessService.redeem(code.code(), account);
        }
    }
    UUID person() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values(?)", id);
        jdbc.update("insert into profiles(id,full_name,email) values(?,'Annotation test',?)", id, id + "@example.test");
        jdbc.update("insert into student_profiles(user_id,student_code) values(?,?)", id, "ANN-" + id);
        return id;
    }
    UUID attempt(String skill, String status) {
        UUID test = jdbc.queryForObject("insert into tests(title,created_by,primary_skill,test_type) values('Annotation test',?,cast(? as skill_type),'SINGLE_SKILL') returning id", UUID.class, student, skill);
        UUID version = jdbc.queryForObject("""
                insert into test_versions(test_id,version_number,version_label,title,duration_minutes,primary_skill,test_type,published_by)
                values(?,1,'v1','Annotation test',60,cast(? as skill_type),'SINGLE_SKILL',?) returning id
                """, UUID.class, test, skill, student);
        jdbc.update("insert into test_version_sections(test_version_id,section_key,section_no,title,content_html,display_order) values(?,'s1',1,'Section 1','<p>Resilient students learn.</p>',0)", version);
        return jdbc.queryForObject("""
                insert into test_attempts(test_version_id,student_id,attempt_no,status,attempt_origin,auto_score,final_score,expires_at)
                values(?,?,1,cast(? as attempt_status),'SELF_PRACTICE',5,6,now()+interval '1 hour') returning id
                """, UUID.class, version, student, status);
    }
    SaveReadingAnnotationRequest mark(String key, String type) { return new SaveReadingAnnotationRequest(key,type,"YELLOW",0,9,"Resilient",""," students learn.",type.equals("NOTE") ? "Ghi chú thật" : null); }
    org.springframework.test.web.servlet.request.RequestPostProcessor user(UUID id, String role) { return jwt().jwt(j -> j.subject(id.toString())).authorities(new SimpleGrantedAuthority(role)); }
    String base(UUID attempt) { return "/api/v1/student/attempts/" + attempt + "/annotations"; }

    @Test void realHttpWithSignedTokenPersistsStudyMarks() throws Exception {
        var encoder = new org.springframework.security.oauth2.jwt.NimbusJwtEncoder(
                new com.nimbusds.jose.jwk.source.ImmutableJWKSet<>(new com.nimbusds.jose.jwk.JWKSet(TokenConfiguration.KEY)));
        var claims = org.springframework.security.oauth2.jwt.JwtClaimsSet.builder().subject(student.toString())
                .issuedAt(java.time.Instant.now()).expiresAt(java.time.Instant.now().plusSeconds(300))
                .claim("user_roles", List.of("student")).build();
        String token = encoder.encode(org.springframework.security.oauth2.jwt.JwtEncoderParameters.from(claims)).getTokenValue();
        UUID attempt = attempt("LISTENING", "GRADED"), id = UUID.randomUUID();
        var request = java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:" + port + base(attempt) + "/" + id))
                .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                .PUT(java.net.http.HttpRequest.BodyPublishers.ofString(json.writeValueAsString(mark("s1", "NOTE")))).build();
        var response = java.net.http.HttpClient.newHttpClient().send(request, java.net.http.HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(json.readTree(response.body()).path("id").asText()).isEqualTo(id.toString());
        assertThat(jdbc.queryForObject("select note_text from test_attempt_annotations where id=?", String.class, id)).isEqualTo("Ghi chú thật");
    }

    @ParameterizedTest @ValueSource(strings = {"READING", "LISTENING", "SPEAKING", "WRITING"})
    void allSkillsPersistOverlappingStylesAndNotesAfterSubmitWithoutChangingScores(String skill) throws Exception {
        UUID attempt = attempt(skill,"GRADED");
        var original = jdbc.queryForMap("select * from test_attempts where id=?",attempt);
        String key = skill.equals("READING") || skill.equals("LISTENING") ? "s1" : "surface:" + skill.toLowerCase(Locale.ROOT) + ":q1:prompt";
        for (String type : List.of("HIGHLIGHT","UNDERLINE","STRIKETHROUGH","NOTE")) {
            UUID id = UUID.randomUUID();
            mvc.perform(put(base(attempt)+"/"+id).with(user(student,"student")).contentType("application/json").content(json.writeValueAsBytes(mark(key,type))))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id.toString())).andExpect(jsonPath("$.type").value(type));
        }
        mvc.perform(get(base(attempt)).with(user(student,"student"))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(4));
        assertThat(jdbc.queryForMap("select * from test_attempts where id=?",attempt)).isEqualTo(original);
    }

    @Test void marksStayWithTheirExactAttemptAndCannotBeReadOrOverwrittenByAnotherStudent() throws Exception {
        UUID attempt = attempt("READING","IN_PROGRESS"); UUID id = UUID.randomUUID();
        reading.saveAnnotation(attempt,id,mark("s1","HIGHLIGHT"),student);
        UUID second = attempt("READING","GRADED");
        assertThat(service.list(second,student)).isEmpty();
        mvc.perform(get(base(attempt)).with(user(other,"student"))).andExpect(status().isNotFound());
        mvc.perform(put(base(attempt)+"/"+id).with(user(other,"student")).contentType("application/json").content(json.writeValueAsBytes(mark("s1","NOTE")))).andExpect(status().isNotFound());
        mvc.perform(delete(base(attempt)+"/"+id).with(user(other,"student"))).andExpect(status().isNotFound());
        assertThat(service.list(attempt,student)).hasSize(1);
        mvc.perform(put(base(second)+"/"+id).with(user(student,"student")).contentType("application/json").content(json.writeValueAsBytes(mark("s1","NOTE")))).andExpect(status().isNotFound());
        service.delete(attempt,id,student);
        assertThat(service.list(attempt,student)).isEmpty();
    }

    @Test void legacyRoutesAlsoAllowReviewNotesAndKeepOriginalMarks() {
        UUID attempt = attempt("LISTENING","GRADED"); UUID highlight = UUID.randomUUID();
        reading.saveAnnotation(attempt,highlight,mark("s1","HIGHLIGHT"),student);
        reading.saveAnnotation(attempt,UUID.randomUUID(),mark("s1","UNDERLINE"),student);
        assertThat(service.list(attempt,student)).hasSize(2);
        reading.deleteAnnotation(attempt,highlight,student);
        assertThat(service.list(attempt,student)).singleElement().satisfies(item -> assertThat(item.type()).isEqualTo("UNDERLINE"));
    }

    @Test void rejectsExpiredActiveEditsInvalidScopesMalformedBodiesAndUnauthorizedCalls() throws Exception {
        UUID attempt = attempt("READING","IN_PROGRESS");
        mvc.perform(get(base(attempt))).andExpect(status().isUnauthorized());
        mvc.perform(get(base(attempt)).with(user(student,"unknown"))).andExpect(status().isForbidden());
        mvc.perform(put(base(attempt)+"/"+UUID.randomUUID()).with(user(student,"student")).contentType("application/json").content("{}")).andExpect(status().isBadRequest());
        assertThatThrownBy(() -> service.save(attempt,UUID.randomUUID(),mark("not-a-section","NOTE"),student)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> service.save(attempt,UUID.randomUUID(),mark("surface:writing:q1:prompt","NOTE"),student)).isInstanceOf(BusinessRuleException.class);
        jdbc.update("update test_attempts set expires_at=now()-interval '1 minute',paused_remaining_seconds=null where id=?",attempt);
        assertThatThrownBy(() -> service.save(attempt,UUID.randomUUID(),mark("s1","NOTE"),student)).isInstanceOf(BusinessRuleException.class);
        assertThat(service.list(attempt,student)).isEmpty();
    }
}
