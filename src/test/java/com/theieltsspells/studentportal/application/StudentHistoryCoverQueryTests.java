package com.theieltsspells.studentportal.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;

class StudentHistoryCoverQueryTests {
    @Test
    void returnsThePublishedVersionCoverWithoutChangingScoresOrLeakingOtherStudents() {
        try (var db = new PostgreSQLContainer<>("postgres:16-alpine")) {
            db.start();
            var jdbc = new JdbcTemplate(new DriverManagerDataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword()));
            // Minimal projection schema: actual PostgreSQL validates JSON/group-by and score aggregation.
            jdbc.execute("create table test_versions(id uuid primary key,title text,primary_skill text,builder_content jsonb)");
            jdbc.execute("create table test_assignments(id uuid primary key)");
            jdbc.execute("create table test_attempts(id uuid primary key,student_id uuid,test_assignment_id uuid,test_version_id uuid,attempt_origin text,status text,started_at timestamptz,submitted_at timestamptz,last_saved_at timestamptz,final_score numeric,auto_score numeric)");
            jdbc.execute("alter table test_attempts add column adaptive_recommendation_id uuid");
            jdbc.execute("create table test_attempt_question_selections(attempt_id uuid,question_key text,primary key(attempt_id,question_key))");
            jdbc.execute("create table test_version_questions(id uuid primary key,test_version_id uuid,question_key text,max_score numeric)");
            jdbc.execute("create table test_attempt_responses(id uuid primary key,attempt_id uuid,question_key text,is_correct boolean)");
            UUID student = UUID.randomUUID(), other = UUID.randomUUID(), reading = UUID.randomUUID(), writing = UUID.randomUUID();
            jdbc.update("insert into test_versions values(?,'Bird migration','READING',?::jsonb)", reading,
                    "{\"coverImage\":{\"fileUrl\":\"/student/test-assets/birds/content\",\"altText\":\"Bird migration\"}}");
            jdbc.update("insert into test_versions values(?,'Writing graph','WRITING',?::jsonb)", writing,
                    "{\"coverImage\":{\"fileUrl\":\"old-cover\"},\"tasks\":[{\"taskNo\":2},{\"taskNo\":1,\"imageUrl\":\"/student/test-assets/chart/content\"}]}");
            UUID attempt = UUID.randomUUID();
            jdbc.update("insert into test_attempts(id,student_id,test_version_id,attempt_origin,status,started_at,submitted_at,auto_score) values(?,?,?,'SELF_PRACTICE','SUBMITTED',now(),now(),1)", attempt, student, reading);
            jdbc.update("insert into test_attempts(id,student_id,test_version_id,attempt_origin,status,started_at) values(?,?,?,'SELF_PRACTICE','IN_PROGRESS',now())", UUID.randomUUID(), student, writing);
            jdbc.update("insert into test_attempts(id,student_id,test_version_id,attempt_origin,status,started_at) values(?,?,?,'SELF_PRACTICE','IN_PROGRESS',now())", UUID.randomUUID(), other, reading);
            jdbc.update("insert into test_version_questions values(?,?,'q1',1),(?,?,'q2',1)", UUID.randomUUID(), reading, UUID.randomUUID(), reading);
            jdbc.update("insert into test_attempt_responses values(?,?, 'q1',true)", UUID.randomUUID(), attempt);
            var service = new StudentPortalService(jdbc, new ObjectMapper().findAndRegisterModules());
            var history = service.attemptHistory(student);
            assertThat(history).hasSize(2);
            var read = history.stream().filter(item -> item.attemptId().equals(attempt)).findFirst().orElseThrow();
            assertThat(read.coverImage()).containsEntry("fileUrl", "/student/test-assets/birds/content");
            assertThat(read.maxScore()).isEqualByComparingTo("2");
            assertThat(read.score()).isEqualByComparingTo("1");
            assertThat(read.correctCount()).isEqualTo(1);
            assertThat(read.totalQuestions()).isEqualTo(2);
            assertThat(history.stream().filter(item -> item.skill().equals("WRITING")).findFirst().orElseThrow().coverImage())
                    .containsEntry("fileUrl", "/student/test-assets/chart/content");
        }
    }
}
