package com.theieltsspells.aimentor.application.conversation;

import com.theieltsspells.NonFinancialIntegrationApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.core.env.MapPropertySource;
import java.util.*;

/** Separate JVM entry point used only by the opt-in disposable recovery harness. */
public final class Phase7RecoveryProcess {
    public static void main(String[] ignored) {
        Phase7QaServerTests.allowed=Arrays.stream(System.getenv("PHASE7_SUBJECTS").split(",")).map(UUID::fromString).collect(java.util.stream.Collectors.toSet());
        Phase7QaServerTests.administrator=UUID.fromString(System.getenv("PHASE7_ADMIN"));
        Map<String,Object> p=new HashMap<>();
        p.put("server.port",3363);p.put("server.address","127.0.0.1");p.put("spring.config.import","");
        p.put("spring.datasource.url",System.getenv("PHASE7_DB_URL"));p.put("spring.datasource.username",System.getenv("PHASE7_DB_USER"));p.put("spring.datasource.password",System.getenv("PHASE7_DB_PASSWORD"));
        p.put("AI_PERSONAL_REQUIRE_HTTPS",false);p.put("AI_PERSONAL_ACTIVE_KEY_ID","test");p.put("AI_PERSONAL_ENCRYPTION_KEYS","{\"test\":\"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=\"}");
        p.put("app.dictionary.seed-on-startup",false);p.put("app.speech.warmup-enabled",false);p.put("app.writing-evaluation.enabled",false);p.put("app.zoom.enabled",false);
        p.put("AI_TUTOR_TIMEOUT_SECONDS",20);p.put("AI_TUTOR_TOOLS_ENABLED",true);
        p.put("AI_TUTOR_NATIVE_TOOL_MODELS","OPENAI:qa-model,GEMINI:qa-model,NVIDIA:qa-model,ANTHROPIC:qa-model");
        for(String provider:List.of("openai","gemini","nvidia","anthropic","openrouter")) {
            p.put("app.ai."+provider+".base-url",System.getenv("PHASE7_PROVIDER_BASE"));p.put("app.ai."+provider+".api-key","fake-system-tutor-canary");
        }
        new SpringApplicationBuilder(NonFinancialIntegrationApplication.class,Phase7QaServerTests.Authentication.class)
                .initializers(context->context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("phase7-isolated-process",p))).run();
    }
}
