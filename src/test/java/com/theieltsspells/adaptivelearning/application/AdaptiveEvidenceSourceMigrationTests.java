package com.theieltsspells.adaptivelearning.application;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AdaptiveEvidenceSourceMigrationTests {
    @Test
    void backfillsOnlyPersistedPlacementEvidenceAndLeavesUnknownAsPractice() {
        try (var db = new PostgreSQLContainer<>("postgres:16-alpine")) {
            db.start();
            var dataSource = new DriverManagerDataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword());
            Flyway.configure().dataSource(dataSource).locations("classpath:db/migration")
                    .target(MigrationVersion.fromVersion("131")).load().migrate();
            var jdbc = new JdbcTemplate(dataSource);
            UUID student = UUID.randomUUID(), test = UUID.randomUUID(), version = UUID.randomUUID();
            UUID listeningTest = UUID.randomUUID(), listeningVersion = UUID.randomUUID();
            UUID placementAttempt = UUID.randomUUID(), practiceAttempt = UUID.randomUUID();
            UUID listeningAttempt = UUID.randomUUID();
            jdbc.update("insert into auth.users(id) values(?)", student);
            jdbc.update("insert into public.profiles(id,full_name,email) values(?,'Migration learner',?)",
                    student, student + "@example.test");
            jdbc.update("insert into public.student_profiles(user_id,student_code) values(?,?)", student,
                    "MIG-" + student);
            jdbc.update("insert into public.tests(id,title,duration_minutes,status,created_by) values(?,'Reading',60,'PUBLISHED',?)",
                    test, student);
            jdbc.update("""
                    insert into public.test_versions(id,test_id,version_number,version_label,title,
                      duration_minutes,primary_skill,test_type,published_by)
                    values(?,?,1,'v1','Reading',60,'READING','SINGLE_SKILL',?)
                    """, version, test, student);
            jdbc.update("insert into public.tests(id,title,duration_minutes,status,created_by) values(?,'Listening',60,'PUBLISHED',?)",
                    listeningTest, student);
            jdbc.update("""
                    insert into public.test_versions(id,test_id,version_number,version_label,title,
                      duration_minutes,primary_skill,test_type,published_by)
                    values(?,?,1,'v1','Listening',60,'LISTENING','SINGLE_SKILL',?)
                    """, listeningVersion, listeningTest, student);
            int attemptNo = 1;
            for (var attempt : new UUID[]{placementAttempt, practiceAttempt, listeningAttempt}) {
                jdbc.update("""
                        insert into public.test_attempts(id,test_version_id,student_id,attempt_no,status,
                          attempt_origin,submitted_at)
                        values(?,?,?,?,'GRADED','SELF_PRACTICE',now())
                        """, attempt, attempt.equals(listeningAttempt) ? listeningVersion : version,
                        student, attemptNo++);
                jdbc.update("""
                        insert into public.adaptive_learning_events(id,source_event_id,event_type,
                          learner_id,attempt_id,occurred_at,payload)
                        values(?,?,'READING_ATTEMPT_GRADED',?,?,now(),'{}'::jsonb)
                        """, UUID.randomUUID(), attempt, student, attempt);
            }
            jdbc.update("""
                    insert into public.student_placement_tests(student_id,reading_attempt_id,listening_attempt_id)
                    values(?,?,?)
                    """, student, placementAttempt, listeningAttempt);
            int before = jdbc.queryForObject("select count(*) from public.adaptive_learning_events", Integer.class);

            Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
            int after = jdbc.queryForObject("select count(*) from public.adaptive_learning_events", Integer.class);
            int placementCount = jdbc.queryForObject("select count(*) from public.adaptive_learning_events where source='PLACEMENT'",
                    Integer.class);
            assertThat(before).isEqualTo(3);
            assertThat(after).isEqualTo(before);
            assertThat(placementCount).isEqualTo(1);
            assertThat(jdbc.queryForObject("select source from public.adaptive_learning_events where attempt_id=?",
                    String.class, placementAttempt)).isEqualTo("PLACEMENT");
            assertThat(jdbc.queryForObject("select payload->>'source' from public.adaptive_learning_events where attempt_id=?",
                    String.class, placementAttempt)).isEqualTo("PLACEMENT");
            assertThat(jdbc.queryForObject("select metadata->>'adaptiveEvidenceSource' from public.test_attempts where id=?",
                    String.class, placementAttempt)).isEqualTo("PLACEMENT");
            assertThat(jdbc.queryForObject("select source from public.adaptive_learning_events where attempt_id=?",
                    String.class, practiceAttempt)).isEqualTo("PRACTICE");
            assertThat(jdbc.queryForObject("select source from public.adaptive_learning_events where attempt_id=?",
                    String.class, listeningAttempt)).isEqualTo("PRACTICE");
            System.out.printf("V132 fixture evidence before=%d after=%d PLACEMENT=%d (Reading only)%n",
                    before, after, placementCount);
        }
    }
}
