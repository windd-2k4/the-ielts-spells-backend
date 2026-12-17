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
        "app.cors.allowed-origins=http://127.0.0.1:3342","app.dictionary.seed-on-startup=false",
        "app.speech.warmup-enabled=false","app.writing-evaluation.enabled=false","app.zoom.enabled=false",
        "AI_PERSONAL_ACTIVE_KEY_ID=test","AI_PERSONAL_ENCRYPTION_KEYS={\"test\":\"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=\"}"})
@Import(TutorBrowserTests.Authentication.class)
@EnabledIfEnvironmentVariable(named="TUTOR_BROWSER_QA",matches="true")
class TutorBrowserTests extends ConversationIntegrationTests {
    static UUID studentId,adminId;
    @org.springframework.boot.test.web.server.LocalServerPort int port;
    @Test void serveTutorWorkspace() throws Exception {
        studentId=a;adminId=b;
        var other=service.create(b,"Private other-user conversation");
        connections.save(a,AiProvider.OPENAI,new SaveConnection("fake-personal-tutor-canary",0));
        connections.preference(a,new PreferenceUpdate(Feature.TUTOR,Source.PERSONAL,AiProvider.OPENAI,"personal-ai-v1"));
        jdbc.update("update ai_feature_access_policies set policy='PERSONAL_PREFERRED' where feature='TUTOR'");
        Path directory=Path.of(System.getProperty("tutor.browser.output","target/tutor-browser"));Files.createDirectories(directory);Files.deleteIfExists(directory.resolve("done"));
        Files.writeString(directory.resolve("ready.json"),json.writeValueAsString(Map.of("port",port,"student",a,"admin",b,"otherConversation",other.id())));
        long deadline=System.nanoTime()+Duration.ofMinutes(15).toNanos();
        while(!Files.exists(directory.resolve("done"))&&System.nanoTime()<deadline)Thread.sleep(500);
        if(!Files.exists(directory.resolve("done")))throw new AssertionError("Tutor browser QA timed out");
    }
    @TestConfiguration static class Authentication {
        @Bean @Primary JwtDecoder tutorQaDecoder() {
            return token->{
                try {
                    var node=MAPPER.readTree(Base64.getUrlDecoder().decode(token.split("\\.")[1]));
                    UUID id=UUID.fromString(node.path("sub").asText());
                    if(!id.equals(studentId)&&!id.equals(adminId))throw new BadJwtException("Unknown QA subject");
                    return Jwt.withTokenValue(token).header("alg","test-only").subject(id.toString()).issuedAt(Instant.now())
                            .expiresAt(Instant.now().plusSeconds(3600)).claim("user_roles",List.of(id.equals(adminId)?"admin":"student")).build();
                }catch(Exception e){throw new BadJwtException("Synthetic QA token required");}
            };
        }
    }
}
