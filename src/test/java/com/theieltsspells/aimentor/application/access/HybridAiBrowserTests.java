package com.theieltsspells.aimentor.application.access;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.security.oauth2.jwt.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;

/** Opt-in disposable HTTP backend for the real AI Connections browser flow. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
        "spring.config.import=","AI_PERSONAL_REQUIRE_HTTPS=false","app.dictionary.seed-on-startup=false",
        "app.speech.warmup-enabled=false","app.writing-evaluation.enabled=false","app.zoom.enabled=false",
        "app.ai.retry.max-retries-per-model=0","AI_PERSONAL_ACTIVE_KEY_ID=test",
        "AI_PERSONAL_ENCRYPTION_KEYS={\"test\":\"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=\"}"})
@Import(HybridAiBrowserTests.Authentication.class)
@EnabledIfEnvironmentVariable(named="HYBRID_AI_BROWSER_QA",matches="true")
class HybridAiBrowserTests extends HybridAiAccessIntegrationTests {
    static final Set<UUID> STUDENTS=new HashSet<>();
    static UUID ADMIN_ID;
    @org.springframework.boot.test.web.server.LocalServerPort int port;
    @Test void serveHybridAccess() throws Exception {
        STUDENTS.add(a);STUDENTS.add(b);ADMIN_ID=admin;
        Path directory=Path.of(System.getProperty("hybrid.browser.output","target/spellie-phase1-browser"));
        Files.createDirectories(directory);Files.deleteIfExists(directory.resolve("done"));
        Files.writeString(directory.resolve("ready.json"),json.writeValueAsString(Map.of("port",port,"student",a,"otherStudent",b,"admin",admin)));
        long deadline=System.nanoTime()+Duration.ofMinutes(12).toNanos();
        while(!Files.exists(directory.resolve("done"))&&System.nanoTime()<deadline) Thread.sleep(500);
        if(!Files.exists(directory.resolve("done"))) throw new AssertionError("Hybrid AI browser QA timed out");
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject("select count(*) from ai_personal_connections where owner_id=?",Long.class,a)).isZero();
    }
    @TestConfiguration static class Authentication {
        @Bean @Primary JwtDecoder hybridQaDecoder() {
            return token->{
                boolean admin=token.startsWith("hybrid-admin-");UUID id;
                try {id=UUID.fromString(token.replace(admin?"hybrid-admin-":"hybrid-qa-",""));}
                catch(Exception e) {throw new BadJwtException("Synthetic QA token required");}
                if(admin?!id.equals(ADMIN_ID):!STUDENTS.contains(id)) throw new BadJwtException("Unknown synthetic QA subject");
                return Jwt.withTokenValue(token).header("alg","test-only").subject(id.toString()).issuedAt(Instant.now())
                        .expiresAt(Instant.now().plusSeconds(3600)).claim("user_roles",List.of(admin?"admin":"student")).build();
            };
        }
    }
}
