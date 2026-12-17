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
import static com.theieltsspells.aimentor.application.access.AiAccessTypes.CONSENT_VERSION;

/** Opt-in fixture: actual Spring/PostgreSQL/owner services; only JWT and native provider are synthetic. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT,properties={
        "server.port=3348","spring.config.import=","AI_PERSONAL_REQUIRE_HTTPS=false","AI_TUTOR_TIMEOUT_SECONDS=20",
        "app.cors.allowed-origins=http://127.0.0.1:3347","app.dictionary.seed-on-startup=false",
        "app.speech.warmup-enabled=false","app.writing-evaluation.enabled=false","app.zoom.enabled=false",
        "AI_PERSONAL_ACTIVE_KEY_ID=test","AI_PERSONAL_ENCRYPTION_KEYS={\"test\":\"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=\"}"})
@Import(LearningToolBrowserTests.Authentication.class)
@EnabledIfEnvironmentVariable(named="LEARNING_TOOL_BROWSER_QA",matches="true")
class LearningToolBrowserTests extends LearningToolIntegrationTests {
    static UUID admin,primaryStudent,emptyStudent,personalStudent,primaryTest;
    static Set<UUID> allowed=Set.of();
    @org.springframework.boot.test.web.server.LocalServerPort int port;
    @Test void serveLearningTools() throws Exception {
        admin=b;primaryStudent=a;var primary=learned();primaryTest=primary.reading().test();
        practiceVersion=primary.reading().version();mistakeAttempt=primary.reading().attempt();
        emptyStudent=student();personalStudent=student();
        for(UUID id:List.of(primaryStudent,emptyStudent,personalStudent))jdbc.update("insert into user_roles(user_id,role) values (?,'STUDENT') on conflict do nothing",id);
        allowed=Set.of(admin,primaryStudent,emptyStudent,personalStudent);
        connections.save(personalStudent,AiProvider.OPENAI,new SaveConnection("fake-native-personal-canary",0));
        connections.preference(personalStudent,new PreferenceUpdate(Feature.TUTOR,Source.PERSONAL,AiProvider.OPENAI,CONSENT_VERSION));
        jdbc.update("update ai_feature_access_policies set policy='PERSONAL_PREFERRED' where feature='TUTOR'");
        Path dir=Path.of(System.getProperty("tutor.browser.output","target/learning-tool-browser"));Files.createDirectories(dir);Files.deleteIfExists(dir.resolve("done"));
        Files.writeString(dir.resolve("ready.json"),json.writeValueAsString(Map.of("port",port,"student",primaryStudent,"empty",emptyStudent,"personal",personalStudent,"admin",admin,"component",primary.code(),"attempt",mistakeAttempt,"version",practiceVersion)));
        long deadline=System.nanoTime()+Duration.ofMinutes(20).toNanos();while(!Files.exists(dir.resolve("done"))&&System.nanoTime()<deadline)Thread.sleep(500);
        if(!Files.exists(dir.resolve("done")))throw new AssertionError("Learning tools browser QA timed out");
    }
    @TestConfiguration static class Authentication {
        @Bean @Primary JwtDecoder learningToolsQaDecoder() {
            return token->{try {
                UUID id=UUID.fromString(MAPPER.readTree(Base64.getUrlDecoder().decode(token.split("\\.")[1])).path("sub").asText());
                if(!allowed.contains(id))throw new BadJwtException("Unknown QA subject");
                return Jwt.withTokenValue(token).header("alg","test-only").subject(id.toString()).issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(3600)).claim("user_roles",List.of(id.equals(admin)?"admin":"student")).build();
            }catch(Exception e){throw new BadJwtException("Synthetic QA identity required");}};
        }
        @Bean QaSources learningToolsQaSources(org.springframework.jdbc.core.JdbcTemplate jdbc) {return new QaSources(jdbc);}
    }
    @org.springframework.boot.test.context.TestComponent
    @org.springframework.web.bind.annotation.RestController
    static class QaSources {
        private final org.springframework.jdbc.core.JdbcTemplate jdbc;
        QaSources(org.springframework.jdbc.core.JdbcTemplate jdbc){this.jdbc=jdbc;}
        private UUID owner(Jwt jwt){UUID id=UUID.fromString(jwt.getSubject());if(!allowed.contains(id)||id.equals(admin))throw new org.springframework.security.access.AccessDeniedException("QA fixture owner required");return id;}
        @org.springframework.web.bind.annotation.GetMapping("/api/v1/student/tutor-tools-qa/state")
        @org.springframework.security.access.prepost.PreAuthorize("hasAuthority('student')")
        Map<String,Object> state(@org.springframework.security.core.annotation.AuthenticationPrincipal Jwt jwt){
            UUID id=owner(jwt);return Map.of("cards",jdbc.queryForList("select id,term,meaning from student_vocabulary where student_id=? order by term",id),"attempts",jdbc.queryForList("select id,status,metadata->>'tutorProposalId' proposal from test_attempts where student_id=? and metadata->>'tutorProposalId' is not null",id),"reviews",jdbc.queryForObject("select count(*) from student_vocabulary_reviews where student_id=?",Integer.class,id));
        }
        @org.springframework.web.bind.annotation.PostMapping("/api/v1/student/tutor-tools-qa/expire/{id}")
        @org.springframework.security.access.prepost.PreAuthorize("hasAuthority('student')")
        void expire(@org.springframework.security.core.annotation.AuthenticationPrincipal Jwt jwt,@org.springframework.web.bind.annotation.PathVariable UUID id){jdbc.update("update ai_tool_actions set expires_at=now()-interval '1 minute' where id=? and owner_id=? and status='AWAITING_CONFIRMATION'",id,owner(jwt));}
        @org.springframework.web.bind.annotation.PostMapping("/api/v1/student/tutor-tools-qa/release/{id}")
        @org.springframework.security.access.prepost.PreAuthorize("hasAuthority('student')")
        void release(@org.springframework.security.core.annotation.AuthenticationPrincipal Jwt jwt,@org.springframework.web.bind.annotation.PathVariable UUID id){jdbc.update("update test_attempts set status='EXPIRED',submitted_at=now() where id=? and student_id=? and metadata->>'tutorProposalId' is not null",id,owner(jwt));}
        @org.springframework.web.bind.annotation.PostMapping("/api/v1/student/tutor-tools-qa/revoke")
        @org.springframework.security.access.prepost.PreAuthorize("hasAuthority('student')")
        void revoke(@org.springframework.security.core.annotation.AuthenticationPrincipal Jwt jwt){if(!owner(jwt).equals(primaryStudent))throw new org.springframework.security.access.AccessDeniedException("QA source owner required");jdbc.update("update tests set status='DRAFT' where id=? and created_by=?",primaryTest,primaryStudent);}
    }
}
