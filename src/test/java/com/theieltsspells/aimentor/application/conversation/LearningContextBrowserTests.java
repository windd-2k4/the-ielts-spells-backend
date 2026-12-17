package com.theieltsspells.aimentor.application.conversation;

import com.theieltsspells.aimentor.application.access.AiAccessTypes.*;
import com.theieltsspells.shared.ai.AiProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
        "spring.config.import=","AI_PERSONAL_REQUIRE_HTTPS=false","AI_TUTOR_TIMEOUT_SECONDS=15",
        "app.cors.allowed-origins=http://127.0.0.1:3342","app.dictionary.seed-on-startup=false",
        "app.speech.warmup-enabled=false","app.writing-evaluation.enabled=false","app.zoom.enabled=false",
        "AI_PERSONAL_ACTIVE_KEY_ID=test","AI_PERSONAL_ENCRYPTION_KEYS={\"test\":\"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=\"}"})
@Import(TutorBrowserTests.Authentication.class)
@EnabledIfEnvironmentVariable(named="TUTOR_CONTEXT_BROWSER_QA",matches="true")
class LearningContextBrowserTests extends LearningContextIntegrationTests {
    @org.springframework.boot.test.web.server.LocalServerPort int port;
    @Test void serveLearningContextWorkspace() throws Exception {
        TutorBrowserTests.studentId=a;TutorBrowserTests.adminId=b;
        connections.save(a,AiProvider.OPENAI,new SaveConnection("fake-personal-context-canary",0));
        connections.preference(a,new PreferenceUpdate(Feature.TUTOR,Source.PERSONAL,AiProvider.OPENAI,"personal-ai-v1"));
        connections.preference(a,new PreferenceUpdate(Feature.MISTAKE_EXPLANATION,Source.PERSONAL,AiProvider.OPENAI,"personal-ai-v1"));
        jdbc.update("update ai_feature_access_policies set policy='PERSONAL_PREFERRED' where feature in ('TUTOR','MISTAKE_EXPLANATION')");
        var reading=reading("READING");var listening=reading("LISTENING");var writing=writing();var speaking=speaking();
        // Named synthetic Notebook fixture; no production fallback or AI writes.
        jdbc.update("insert into adaptive_learning_events(id,source_event_id,event_type,learner_id,attempt_id,occurred_at,payload,processed_at) values (?,?,'READING_ATTEMPT_GRADED',?,?,now(),cast(? as jsonb),now())",UUID.randomUUID(),UUID.randomUUID(),a,reading.attempt(),json.writeValueAsString(Map.of("testVersionId",reading.version(),"title","READING Context QA","evidence",List.of(Map.of("questionKey","q1","questionType","TRUE_FALSE_NOT_GIVEN","answered",true,"correct",false)))));
        jdbc.update("insert into user_roles(user_id,role) values (?,'STUDENT') on conflict do nothing",a);
        var map=new LinkedHashMap<String,Object>();map.put("port",port);map.put("student",a);map.put("admin",b);
        map.put("reading",reading.ref(com.theieltsspells.shared.application.TutorLearningContext.Type.READING_QUESTION));
        map.put("listening",listening.ref(com.theieltsspells.shared.application.TutorLearningContext.Type.LISTENING_QUESTION));
        map.put("writing",writing);map.put("speaking",speaking);
        map.put("otherConversation",service.create(b,"Private other-user conversation").id());
        UUID otherAttempt=UUID.randomUUID();
        jdbc.update("insert into test_attempts(id,test_version_id,student_id,attempt_no,status,attempt_origin,submitted_at) values (?,?,?,1,'GRADED','SELF_PRACTICE',now())",otherAttempt,reading.version(),b);
        map.put("otherAttempt",otherAttempt);
        Path directory=Path.of(System.getProperty("tutor.browser.output","target/context-browser"));Files.createDirectories(directory);Files.deleteIfExists(directory.resolve("done"));
        Files.writeString(directory.resolve("ready.json"),json.writeValueAsString(map));
        long deadline=System.nanoTime()+Duration.ofMinutes(20).toNanos();
        while(!Files.exists(directory.resolve("done"))&&System.nanoTime()<deadline)Thread.sleep(500);
        if(!Files.exists(directory.resolve("done")))throw new AssertionError("Context browser QA timed out");
    }
}
