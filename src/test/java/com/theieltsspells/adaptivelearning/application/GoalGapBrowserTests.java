package com.theieltsspells.adaptivelearning.application;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;

/** Disposable real HTTP service for the goal/gap browser flow; never uses production credentials. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={
        "spring.config.import=", "app.adaptive-learning.enabled=true", "app.dictionary.seed-on-startup=false",
        "app.speech.warmup-enabled=false", "app.writing-evaluation.enabled=false", "app.zoom.enabled=false"})
@Import(GoalGapBrowserTests.Authentication.class)
@EnabledIfEnvironmentVariable(named="GOAL_GAP_BROWSER_QA", matches="true")
class GoalGapBrowserTests extends AdaptiveLearningIntegrationTests {
    static final UUID TEACHER=UUID.fromString("b4000000-0000-4000-8000-000000000001");
    static final Set<UUID> STUDENTS = new HashSet<>();
    @org.springframework.boot.test.web.server.LocalServerPort int port;

    @Test void serveGoalGap() throws Exception {
        org.springframework.test.util.ReflectionTestUtils.setField(masteryPolicies,"activeVersion","weighted-average-v2");
        UUID version=seedReadingVersion(), verified=learner, unverified=UUID.randomUUID(), missing=UUID.randomUUID();
        STUDENTS.addAll(List.of(verified,unverified,missing));
        for(UUID id:List.of(unverified,missing)) {
            jdbc.update("insert into auth.users(id) values(?)",id);
            jdbc.update("insert into profiles(id,full_name,email) values(?,'Goal QA',?)",id,id+"@example.test");
            jdbc.update("insert into student_profiles(user_id,student_code) values(?,?)",id,"GAP-"+id);
        }
        for(UUID id:List.of(verified,unverified)) {
            jdbc.update("update student_profiles set target_reading_band=7.5,planned_exam_date=current_date+30 where user_id=?",id);
            UUID attempt=UUID.randomUUID(), placement=UUID.randomUUID();
            jdbc.update("""
                    insert into test_attempts(id,test_version_id,student_id,attempt_no,status,attempt_origin,submitted_at)
                    values(?,?,?,1,'GRADED','SELF_PRACTICE',now())
                    """,attempt,version,id);
            jdbc.update("insert into student_placement_tests(id,student_id,reading_attempt_id,estimated_reading_band) values(?,?,?,6.5)",placement,id,attempt);
            if(id.equals(verified)) {
                // Verified server snapshot is fixture data; this suite does not exercise all five placement exams.
                jdbc.update("insert into verified_placement_reading(placement_id,student_id,attempt_id,reading_band,verified_at) values(?,?,?,6.5,now())",placement,id,attempt);
            }
        }
        jdbc.update("update student_profiles set target_reading_band=null,planned_exam_date=null where user_id=?",missing);
        publish(new com.theieltsspells.shared.application.ReadingAttemptGradedEvent(UUID.randomUUID(),verified,version,
                "READING","Single observed answer",OffsetDateTime.now(),List.of(
                new com.theieltsspells.shared.application.ReadingAttemptGradedEvent.QuestionEvidence("q1","MATCHING_HEADINGS",true,true)),"PLACEMENT"));
        publish(new com.theieltsspells.shared.application.ReadingAttemptGradedEvent(UUID.randomUUID(),verified,version,
                "READING","Preliminary open completion",OffsetDateTime.now().plusSeconds(1),List.of(
                new com.theieltsspells.shared.application.ReadingAttemptGradedEvent.QuestionEvidence("o1","SENTENCE_COMPLETION",true,true),
                new com.theieltsspells.shared.application.ReadingAttemptGradedEvent.QuestionEvidence("o2","SENTENCE_COMPLETION",true,true),
                new com.theieltsspells.shared.application.ReadingAttemptGradedEvent.QuestionEvidence("o3","SENTENCE_COMPLETION",false,null)),"PLACEMENT"));
        publish(new com.theieltsspells.shared.application.ReadingAttemptGradedEvent(UUID.randomUUID(),verified,version,
                "READING","Due review",OffsetDateTime.now().minusDays(20),java.util.stream.IntStream.range(0,6).mapToObj(i->
                new com.theieltsspells.shared.application.ReadingAttemptGradedEvent.QuestionEvidence("review"+i,"TRUE_FALSE_NOT_GIVEN",true,true)).toList(),"PRACTICE"));
        publish(new com.theieltsspells.shared.application.ReadingAttemptGradedEvent(UUID.randomUUID(),verified,version,
                "READING","Confirmed weakness",OffsetDateTime.now().minusDays(1),java.util.stream.IntStream.range(0,6).mapToObj(i->
                new com.theieltsspells.shared.application.ReadingAttemptGradedEvent.QuestionEvidence("weak"+i,"MULTIPLE_CHOICE",true,false)).toList(),"PRACTICE"));
        UUID overrideCourse=seedOverrideCourse();
        jdbc.update("insert into auth.users(id) values(?) on conflict do nothing",TEACHER);
        jdbc.update("insert into profiles(id,full_name,email) values(?,'Giáo viên kiểm định','teacher-4b@example.test') on conflict do nothing",TEACHER);
        jdbc.update("insert into teacher_profiles(user_id,teacher_code) values(?,'QA-4B') on conflict do nothing",TEACHER);
        jdbc.update("insert into course_teachers(course_id,teacher_id,teaching_role) values(?,?,'TEACHER')",overrideCourse,TEACHER);
        Path folder=Path.of("target/goal-gap-browser");Files.createDirectories(folder);
        Files.deleteIfExists(folder.resolve("done"));
        Files.writeString(folder.resolve("ready.json"),objectMapper.writeValueAsString(Map.of(
                "port",port,"verified",verified,"unverified",unverified,"missing",missing,"course",overrideCourse)));
        long deadline=System.nanoTime()+Duration.ofMinutes(15).toNanos();
        while(!Files.exists(folder.resolve("done")) && System.nanoTime()<deadline) Thread.sleep(500);
        if(!Files.exists(folder.resolve("done"))) throw new AssertionError("Goal/gap browser QA timed out");
        org.springframework.test.util.ReflectionTestUtils.setField(masteryPolicies,"activeVersion","weighted-average-v1");
    }

    @TestConfiguration static class Authentication {
        @Bean @Primary JwtDecoder gapDecoder() {
            return token -> {
                if(token.equals("mastery-qa-admin")) return Jwt.withTokenValue(token).header("alg","test-only")
                        .subject(STUDENTS.iterator().next().toString()).issuedAt(Instant.now())
                        .expiresAt(Instant.now().plusSeconds(3600)).claim("user_roles",List.of("admin")).build();
                if(token.equals("management4b-qa-teacher")) return Jwt.withTokenValue(token).header("alg","test-only").subject(TEACHER.toString())
                        .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(3600)).claim("user_roles",List.of("teacher")).build();
                UUID id;
                try { id=UUID.fromString(token.replace("gap-qa-","")); }
                catch(Exception e) { throw new BadJwtException("Test token required"); }
                if(!STUDENTS.contains(id)) throw new BadJwtException("Unknown QA student");
                return Jwt.withTokenValue(token).header("alg","test-only").subject(id.toString())
                        .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(3600))
                        .claim("user_roles",List.of("student")).build();
            };
        }
        @Bean Tampering tampering(JdbcTemplate jdbc,AdaptiveRecommendationEngine engine) { return new Tampering(jdbc,engine); }
    }
    @org.springframework.boot.test.context.TestComponent
    @RestController static class Tampering {
        private final JdbcTemplate jdbc;
        private final AdaptiveRecommendationEngine engine;
        Tampering(JdbcTemplate jdbc,AdaptiveRecommendationEngine engine) {this.jdbc=jdbc;this.engine=engine;}
        @PostMapping("/api/v1/student/gap-qa/expired-lock")
        Map<String,Object> expiredLock(@org.springframework.security.core.annotation.AuthenticationPrincipal Jwt jwt) {
            UUID learner=UUID.fromString(jwt.getSubject());
            UUID course=jdbc.queryForObject("select course_id from enrollments where student_id=? and status='ACTIVE' limit 1",UUID.class,learner);
            UUID mapping=jdbc.queryForObject("select content_mapping_id from adaptive_recommendations where learner_id=? and status='ACTIVE'",UUID.class,learner);
            UUID id=engine.override(learner,mapping,course,learner,"Disposable expired lock fixture",OffsetDateTime.now().plusDays(1));
            jdbc.update("update adaptive_recommendation_overrides set created_at=now()-interval '2 days',locked_until=now()-interval '1 day' where id=?",id);
            return Map.of("id",id);
        }
        @PostMapping("/api/v1/student/gap-qa/tamper")
        Map<String,Object> tamper(@org.springframework.security.core.annotation.AuthenticationPrincipal Jwt jwt) {
            UUID id=UUID.fromString(jwt.getSubject());
            int rows=jdbc.update("update student_placement_tests set estimated_reading_band=9,reading_attempt_id=null,status='COMPLETED' where student_id=?",id);
            return Map.of("changedRows",rows,
                    "estimatedReadingBand",jdbc.queryForObject("select estimated_reading_band from student_placement_tests where student_id=?",java.math.BigDecimal.class,id),
                    "remainingReadingLinks",jdbc.queryForObject("select count(*) from student_placement_tests where student_id=? and reading_attempt_id is not null",Integer.class,id));
        }
    }
}
