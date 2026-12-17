package com.theieltsspells.aimentor.application.conversation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
        "spring.config.import=","AI_PERSONAL_REQUIRE_HTTPS=false","AI_TUTOR_TIMEOUT_SECONDS=15",
        "app.cors.allowed-origins=http://127.0.0.1:3344","app.dictionary.seed-on-startup=false",
        "app.speech.warmup-enabled=false","app.writing-evaluation.enabled=false","app.zoom.enabled=false",
        "AI_PERSONAL_ACTIVE_KEY_ID=test","AI_PERSONAL_ENCRYPTION_KEYS={\"test\":\"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=\"}"})
@Import(TutorBrowserTests.Authentication.class)
@EnabledIfEnvironmentVariable(named="TUTOR_ANALYSIS_BROWSER_QA",matches="true")
class LearningAnalysisBrowserTests extends LearningAnalysisIntegrationTests {
    @org.springframework.boot.test.web.server.LocalServerPort int port;
    @Test void serveLearningAnalysisWorkspace() throws Exception {
        TutorBrowserTests.studentId=a;TutorBrowserTests.adminId=b;
        var reading=reading("READING");var listening=reading("LISTENING");writing();speaking();
        jdbc.update("update test_attempt_responses set is_correct=true where attempt_id=?",listening.attempt());
        jdbc.update("update test_attempts set submitted_at=now()-interval '10 days',started_at=now()-interval '10 days 1 hour' where student_id=?",a);
        jdbc.update("update student_profiles set target_band=7,target_reading_band=7.5 where user_id=?",a);
        Path dir=Path.of(System.getProperty("tutor.browser.output","target/analysis-browser"));Files.createDirectories(dir);Files.deleteIfExists(dir.resolve("done"));
        Files.writeString(dir.resolve("ready.json"),json.writeValueAsString(Map.of("port",port,"student",a,"admin",b,"reading",reading.ref(com.theieltsspells.shared.application.TutorLearningContext.Type.READING_QUESTION))));
        long deadline=System.nanoTime()+Duration.ofMinutes(20).toNanos();
        while(!Files.exists(dir.resolve("done"))&&System.nanoTime()<deadline)Thread.sleep(500);
        if(!Files.exists(dir.resolve("done")))throw new AssertionError("Analysis browser QA timed out");
    }
}
