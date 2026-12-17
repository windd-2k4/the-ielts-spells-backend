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
import static com.theieltsspells.aimentor.application.access.AiAccessTypes.*;
import static com.theieltsspells.aimentor.application.access.AiMigrationTypes.*;
import com.theieltsspells.shared.ai.*;

/** Opt-in browser host: real Spring/PostgreSQL and business owners; only authentication/provider are synthetic. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT,properties={
        "server.port=3358","spring.config.import=","AI_PERSONAL_REQUIRE_HTTPS=false",
        "app.cors.allowed-origins=http://127.0.0.1:3357,http://127.0.0.1:5392,http://127.0.0.1:3359",
        "app.dictionary.seed-on-startup=false","app.speech.warmup-enabled=false","app.writing-evaluation.enabled=false",
        "app.zoom.enabled=false","app.ai.retry.max-retries-per-model=0",
        "AI_PERSONAL_ACTIVE_KEY_ID=test","AI_PERSONAL_ENCRYPTION_KEYS={\"test\":\"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=\"}"})
@Import(ExistingAiMigrationBrowserTests.Authentication.class)
@EnabledIfEnvironmentVariable(named="EXISTING_AI_BROWSER_QA",matches="true")
class ExistingAiMigrationBrowserTests extends ExistingAiMigrationIntegrationTests {
    static UUID learner,other,administrator;
    static Set<UUID> allowed=Set.of();
    @Test void serveMigrationBrowser() throws Exception {
        learner=UUID.fromString("65000000-0000-4000-8000-000000000001");other=UUID.fromString("65000000-0000-4000-8000-000000000002");administrator=UUID.fromString("65000000-0000-4000-8000-000000000003");
        for(UUID id:List.of(learner,other,administrator)) {
            jdbc.update("insert into auth.users(id) values (?) on conflict do nothing",id);
            jdbc.update("insert into profiles(id,full_name) values (?,'Disposable migration browser account') on conflict do nothing",id);
        }
        for(UUID id:List.of(learner,other))jdbc.update("insert into student_profiles(user_id,student_code,date_of_birth) values (?,?,'1995-01-01') on conflict do nothing",id,"QA-"+id);
        a=learner;b=other;allowed=Set.of(learner,other,administrator);
        for(UUID id:List.of(learner,other))jdbc.update("insert into user_roles(user_id,role) values (?,'STUDENT') on conflict do nothing",id);
        jdbc.update("insert into user_roles(user_id,role) values (?,'ADMIN') on conflict do nothing",administrator);
        enabled();save(learner,GOOD);
        adminService.policy(administrator,Feature.MENTOR,new PolicyUpdate(Policy.PERSONAL_PREFERRED,true,20,12000,2048,0));
        migration.rollout(administrator,Feature.OPERATIONS,new RolloutUpdate(true,0));
        migration.systemPool(administrator,new SystemPool(true,1000,2000000,10,100,200000,0));
        var directory=Path.of(System.getProperty("migration.browser.output","target/existing-ai-browser"));Files.createDirectories(directory);
        Files.deleteIfExists(directory.resolve("done"));
        Files.writeString(directory.resolve("ready.json"),json.writeValueAsString(Map.of("port",3358,"student",learner,"other",other,"admin",administrator)));
        long deadline=System.nanoTime()+Duration.ofMinutes(25).toNanos();
        while(!Files.exists(directory.resolve("done"))&&System.nanoTime()<deadline)Thread.sleep(500);
        if(!Files.exists(directory.resolve("done")))throw new AssertionError("Migration browser QA timed out");
    }
    @TestConfiguration static class Authentication {
        @Bean @Primary JwtDecoder migrationQaDecoder() {
            return token->{try {
                UUID id=UUID.fromString(new com.fasterxml.jackson.databind.ObjectMapper().readTree(Base64.getUrlDecoder().decode(token.split("\\.")[1])).path("sub").asText());
                if(!allowed.contains(id))throw new BadJwtException("Unknown QA subject");
                return Jwt.withTokenValue(token).header("alg","test-only").subject(id.toString()).issuedAt(Instant.now())
                        .expiresAt(Instant.now().plusSeconds(3600)).claim("user_roles",List.of(id.equals(administrator)?"admin":"student")).build();
            }catch(Exception e){throw new BadJwtException("Disposable QA identity required");}};
        }
    }
}
