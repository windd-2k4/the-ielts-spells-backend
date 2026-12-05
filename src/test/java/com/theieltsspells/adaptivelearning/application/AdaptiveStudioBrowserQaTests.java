package com.theieltsspells.adaptivelearning.application;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.BadJwtException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Opt-in real HTTP/browser test server, backed only by the inherited disposable PostgreSQL container. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.config.import=", "app.adaptive-learning.enabled=true", "app.dictionary.seed-on-startup=false",
        "app.speech.warmup-enabled=false", "app.writing-evaluation.enabled=false", "app.zoom.enabled=false"})
@Import(AdaptiveStudioBrowserQaTests.QaAuthentication.class)
@EnabledIfEnvironmentVariable(named = "ADAPTIVE_STUDIO_UI_QA", matches = "true")
class AdaptiveStudioBrowserQaTests extends AdaptiveLearningIntegrationTests {
    static final UUID ACTOR = UUID.fromString("aa000000-0000-4000-8000-000000000001");
    static UUID qaLearner;
    @LocalServerPort int port;

    @Test void serveBrowserWorkspace() throws Exception {
        UUID version = seedReadingVersion("[\"MATCHING_HEADINGS\",\"TRUE_FALSE_NOT_GIVEN\",\"MULTIPLE_CHOICE\",\"SENTENCE_COMPLETION\"]"); qaLearner = learner;
        jdbc.update("update profiles set full_name='Nguyễn Minh Anh · QA' where id=?", learner);
        jdbc.update("insert into auth.users(id) values(?)", ACTOR);
        jdbc.update("insert into profiles(id,full_name,email) values(?,'Studio QA Admin','studio-admin@example.test')", ACTOR);
        UUID group = jdbc.queryForObject("select id from test_version_question_groups where test_version_id=?", UUID.class, version);
        String[] types = {"TRUE_FALSE_NOT_GIVEN", "MULTIPLE_CHOICE", "SENTENCE_COMPLETION"};
        for (int i = 2; i <= 12; i++) jdbc.update("insert into test_version_questions(test_version_id,group_id,question_key,question_no,type_format,prompt,correct_answers,display_order) values(?,?,?,?,?,?,jsonb_build_array('i'),?)",
                version, group, "q" + i, i, types[(i - 2) % types.length], "Choose the answer supported by the passage, question " + i, i);
        var names = List.of("Nguyễn Minh Anh", "Trần Gia Hân", "Lê Hoàng Nam", "Phạm Bảo Ngọc", "Võ Đức Minh", "Đặng Thảo Vy", "Bùi Khánh Linh", "Đỗ Tuấn Kiệt");
        for (int i = 0; i < names.size(); i++) {
            UUID id = i == 0 ? learner : UUID.randomUUID();
            if (i > 0) {
                jdbc.update("insert into auth.users(id) values(?)", id);
                jdbc.update("insert into profiles(id,full_name,email) values(?,?,?)", id, names.get(i) + " · QA", "studio-" + i + "@example.test");
                jdbc.update("insert into student_profiles(user_id,student_code) values(?,?)", id, "STUDIO-QA-" + i);
            }
            UUID attempt = UUID.randomUUID();
            jdbc.update("insert into test_attempts(id,test_version_id,student_id,attempt_no,status,attempt_origin,started_at,submitted_at) values(?,?,?,1,'GRADED','SELF_PRACTICE',now()-interval '20 minutes',now()-interval '15 minutes')", attempt, version, id);
            for (int q = 1; q <= 12; q++) jdbc.update("insert into test_attempt_responses(attempt_id,question_key,question_type,answer,is_correct) values(?,?,?,cast(? as jsonb),?)",
                    attempt, "q" + q, q == 1 ? "MATCHING_HEADINGS" : types[(q - 2) % types.length], (i + q) % 4 != 0 ? "{\"value\":\"i\"}" : "{\"value\":\"ii\"}", (i + q) % 4 != 0);
            service.synchronize(id);
        }
        studio.createComponent(new com.theieltsspells.adaptivelearning.application.dto.AdaptiveStudioDtos.ComponentWrite("Reading · kiểm định Studio", "Đơn vị QA không có bằng chứng để kiểm tra trạng thái chưa đánh giá.", false), ACTOR);
        Path folder = Path.of("D:/KLTN/artifacts/adaptive-studio"); Files.createDirectories(folder);
        Files.deleteIfExists(folder.resolve("done"));
        Files.writeString(folder.resolve("ready.json"), objectMapper.writeValueAsString(Map.of("port", port, "learnerId", learner, "versionId", version)));
        long deadline = System.nanoTime() + java.time.Duration.ofMinutes(20).toNanos();
        while (!Files.exists(folder.resolve("done")) && System.nanoTime() < deadline) Thread.sleep(500);
        if (!Files.exists(folder.resolve("done"))) throw new AssertionError("Browser QA timed out");
    }

    @TestConfiguration static class QaAuthentication {
        @Bean @Primary JwtDecoder studioQaDecoder() {
            return token -> {
                if (!List.of("studio-qa-admin", "studio-qa-admissions", "studio-qa-student", "studio-qa-teacher").contains(token)) throw new BadJwtException("Test-only token required");
                String role = token.substring("studio-qa-".length());
                return Jwt.withTokenValue(token).header("alg", "test-only").subject((role.equals("student") ? qaLearner : ACTOR).toString())
                        .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(3600)).claim("user_roles", List.of(role)).build();
            };
        }
    }
}
