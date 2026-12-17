package com.theieltsspells.aimentor.application.conversation;

import com.theieltsspells.aimentor.application.access.AiAccessTypes.*;
import com.theieltsspells.shared.ai.AiProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.security.oauth2.jwt.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
        "spring.config.import=","AI_PERSONAL_REQUIRE_HTTPS=false","AI_TUTOR_TIMEOUT_SECONDS=15",
        "app.cors.allowed-origins=http://127.0.0.1:3346","app.dictionary.seed-on-startup=false",
        "app.speech.warmup-enabled=false","app.writing-evaluation.enabled=false","app.zoom.enabled=false",
        "AI_PERSONAL_ACTIVE_KEY_ID=test","AI_PERSONAL_ENCRYPTION_KEYS={\"test\":\"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=\"}"})
@Import(AdaptiveTutorBrowserTests.Authentication.class)
@EnabledIfEnvironmentVariable(named="ADAPTIVE_TUTOR_BROWSER_QA",matches="true")
class AdaptiveTutorBrowserTests extends AdaptiveTutorIntegrationTests {
    static UUID admin, primaryStudent, emptyStudent, personalStudent, primaryTest;
    static Set<UUID> allowed=Set.of();
    @org.springframework.boot.test.web.server.LocalServerPort int port;
    @Test void serveAdaptiveTutor() throws Exception {
        admin=b;primaryStudent=a;var primary=learned();primaryTest=primary.reading().test();
        emptyStudent=student();a=student();personalStudent=a;var personal=learned();a=primaryStudent;
        for(UUID id:List.of(primaryStudent,emptyStudent,personalStudent))jdbc.update("insert into user_roles(user_id,role) values (?,'STUDENT') on conflict do nothing",id);
        allowed=Set.of(admin,primaryStudent,emptyStudent,personalStudent);
        connections.save(personalStudent,AiProvider.OPENAI,new SaveConnection("fake-adaptive-personal-canary",0));
        connections.preference(personalStudent,new PreferenceUpdate(Feature.TUTOR,Source.PERSONAL,AiProvider.OPENAI,"personal-ai-v1"));
        jdbc.update("update ai_feature_access_policies set policy='PERSONAL_PREFERRED' where feature='TUTOR'");
        Path dir=Path.of(System.getProperty("tutor.browser.output","target/adaptive-browser"));Files.createDirectories(dir);Files.deleteIfExists(dir.resolve("done"));
        Files.writeString(dir.resolve("ready.json"),json.writeValueAsString(Map.of("port",port,"student",primaryStudent,"empty",emptyStudent,"personal",personalStudent,"admin",admin,"component",primary.code(),"recommendation",primary.recommendation(),"attempt",primary.reading().attempt(),"version",primary.reading().version(),"personalComponent",personal.code())));
        long deadline=System.nanoTime()+Duration.ofMinutes(20).toNanos();while(!Files.exists(dir.resolve("done"))&&System.nanoTime()<deadline)Thread.sleep(500);
        if(!Files.exists(dir.resolve("done")))throw new AssertionError("Adaptive Tutor browser QA timed out");
    }
    @TestConfiguration static class Authentication {
        @Bean @Primary JwtDecoder adaptiveTutorQaDecoder() {
            return token->{try {
                UUID id=UUID.fromString(MAPPER.readTree(Base64.getUrlDecoder().decode(token.split("\\.")[1])).path("sub").asText());
                if(!allowed.contains(id))throw new BadJwtException("Unknown QA subject");
                return Jwt.withTokenValue(token).header("alg","test-only").subject(id.toString()).issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(3600)).claim("user_roles",List.of(id.equals(admin)?"admin":"student")).build();
            }catch(Exception e){throw new BadJwtException("Synthetic QA identity required");}};
        }
        @Bean QaSources adaptiveQaSources(org.springframework.jdbc.core.JdbcTemplate jdbc) {return new QaSources(jdbc);}
    }
    /** Test-only fixture control; excluded by normal component scanning and never present in main sources. */
    @org.springframework.boot.test.context.TestComponent
    @org.springframework.web.bind.annotation.RestController
    static class QaSources {
        private final org.springframework.jdbc.core.JdbcTemplate jdbc;
        QaSources(org.springframework.jdbc.core.JdbcTemplate jdbc) {this.jdbc=jdbc;}
        @org.springframework.web.bind.annotation.GetMapping("/api/v1/student/tutor-adaptive-qa/state")
        @org.springframework.security.access.prepost.PreAuthorize("hasAuthority('student')")
        Map<String,Object> state(@org.springframework.security.core.annotation.AuthenticationPrincipal Jwt jwt) {
            UUID owner=UUID.fromString(jwt.getSubject());return Map.of("states",jdbc.queryForList("select component_code,mastery_probability,evidence_count,model_version from adaptive_learner_knowledge_states where learner_id=? order by component_code",owner),"recommendations",jdbc.queryForList("select id,status,practice_attempt_id from adaptive_recommendations where learner_id=? order by id",owner));
        }
        @org.springframework.web.bind.annotation.PostMapping("/api/v1/student/tutor-adaptive-qa/revoke")
        @org.springframework.security.access.prepost.PreAuthorize("hasAuthority('student')")
        void revoke(@org.springframework.security.core.annotation.AuthenticationPrincipal Jwt jwt) {
            if(!primaryStudent.toString().equals(jwt.getSubject()))throw new org.springframework.security.access.AccessDeniedException("QA fixture owner required");
            jdbc.update("update tests set status='DRAFT' where id=? and created_by=?",primaryTest,primaryStudent);
        }
    }
}
