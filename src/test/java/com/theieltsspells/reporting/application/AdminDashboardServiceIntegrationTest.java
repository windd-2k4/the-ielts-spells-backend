package com.theieltsspells.reporting.application;

import com.theieltsspells.learninglibrary.application.LearningLibraryApplicationService;
import com.theieltsspells.studentportal.application.StudentPortalService;
import com.theieltsspells.testing.application.PracticeBankAccessService;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"spring.task.scheduling.enabled=false", "SUPABASE_MANAGEMENT_TOKEN="})
@AutoConfigureMockMvc
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional
class AdminDashboardServiceIntegrationTest {

    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("admin_dashboard")
            .withUsername("dashboard_test")
            .withPassword("dashboard_test");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        POSTGRES.start();
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("spring.flyway.enabled", () -> "true");
    }

    @Autowired
    private AdminDashboardService service;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private StudentPortalService portal;

    @Autowired
    private PracticeBankAccessService codes;

    @Autowired
    private LearningLibraryApplicationService library;

    @Autowired
    private MockMvc mvc;

    @Test
    void exposesOnlyAggregateCountsToAdminsAndRecordsOnlyTheSignedInVisitor() throws Exception {
        UUID student = student();
        var learner = jwt().jwt(token -> token.subject(student.toString()))
                .authorities(new SimpleGrantedAuthority("student"));
        var admin = jwt().jwt(token -> token.subject(UUID.randomUUID().toString()))
                .authorities(new SimpleGrantedAuthority("admin"));
        mvc.perform(get("/api/v1/admin/dashboard/egress").with(learner)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/dashboard/egress").with(admin))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("Chưa cấu hình Supabase Usage"));
        String path = "/api/v1/admin/test-bank/access-codes/counts";
        mvc.perform(get(path).with(learner)).andExpect(status().isForbidden());
        mvc.perform(get(path).with(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").isNumber()).andExpect(jsonPath("$.available").isNumber())
                .andExpect(jsonPath("$.code").doesNotExist());
        mvc.perform(post("/api/v1/student/portal/visit")).andExpect(status().isUnauthorized());
        double before = service.overview().kpis().activeStudents().value();
        mvc.perform(post("/api/v1/student/portal/visit").with(learner)).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/admin/dashboard").with(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.kpis.activeStudents.value").value(before + 1));
        mvc.perform(get("/api/v1/admin/library/dashboard").with(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.inUse").isNumber())
                .andExpect(jsonPath("$.summary.awaitingReview").isNumber());
    }

    private UUID student() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into public.profiles(id, full_name, email) values (?, 'Dashboard', ?)",
                id, id + "@example.test");
        jdbc.update("insert into public.student_profiles(user_id,student_code) values (?,?)",
                id, "HV-" + id.toString().substring(0, 8));
        return id;
    }

    @Test
    void countsRecentDistinctActiveAccountsWithoutEnrollmentAndExcludesTheSevenDayBoundary() {
        var recent = student();
        var inactive = student();
        var locked = student();
        var baseline = service.overview().kpis().activeStudents().value();
        portal.recordVisit(recent);
        portal.recordVisit(locked);
        jdbc.update("update public.profiles set is_active = false where id = ?", locked);
        jdbc.update("""
                insert into public.student_presence(student_id, activity, last_seen_at)
                values (?, 'OFFLINE', now() - interval '168 hours'), (?, 'ONLINE', now())
                """, inactive, recent);
        assertThat(service.overview("30d", UUID.randomUUID()).kpis().activeStudents().value())
                .isEqualTo(baseline + 1);
        jdbc.update("insert into public.student_mobile_activities(student_id, activity_type) values (?, 'QUIZ')", inactive);
        assertThat(service.overview().kpis().activeStudents().value()).isEqualTo(baseline + 2);
    }

    @Test
    void countsUnexpiredCodesWithCapacityAndIgnoresRevokedGrants() {
        var user = student();
        var before = codes.counts();
        jdbc.update("""
                insert into public.practice_bank_access_codes
                  (code_hash,code_prefix,class_name,kind,max_users,duration_months,first_activated_at,expires_at)
                values ('a','a','Full','INTERNAL',1,null,now(),null),
                       ('b','b','New','CLASS',1,1,null,null),
                       ('c','c','Expired','CLASS',1,1,now()-interval '31 days',now())
                """);
        jdbc.update("""
                insert into public.practice_bank_access_grants(code_id,user_id)
                select id, ? from public.practice_bank_access_codes where code_hash='a'
                """, user);
        assertThat(codes.counts().total()).isEqualTo(before.total() + 3);
        assertThat(codes.counts().available()).isEqualTo(before.available() + 1);
        jdbc.update("update public.practice_bank_access_grants set revoked_at=now() where user_id=?", user);
        assertThat(codes.counts().available()).isEqualTo(before.available() + 2);
    }

    @Test
    void countsPublishedContentAndReviewStatesConsistentlyAcrossBothLibraryEndpoints() {
        UUID user = student();
        var before = library.summary();
        jdbc.update("""
                insert into public.tests(title, duration_minutes, status, created_by, primary_skill, test_type)
                values ('Live', 60, 'PUBLISHED', ?, 'READING', 'SINGLE_SKILL'),
                       ('Draft', 60, 'DRAFT', ?, 'READING', 'SINGLE_SKILL'),
                       ('Review', 60, 'SCHEDULED', ?, 'READING', 'SINGLE_SKILL'),
                       ('Old', 60, 'ARCHIVED', ?, 'READING', 'SINGLE_SKILL')
                """, user, user, user, user);
        var after = library.dashboard().summary();
        assertThat(after).isEqualTo(library.summary());
        assertThat(after.tests()).isEqualTo(before.tests() + 3);
        assertThat(after.inUse()).isEqualTo(before.inUse() + 1);
        assertThat(after.awaitingReview()).isEqualTo(before.awaitingReview() + 2);
    }

    @Test
    void countsReferencedMediaOnceAndSkipsUnusedOrArchivedUploads() {
        UUID user = student();
        var before = library.summary();
        UUID resource = jdbc.queryForObject("""
                insert into public.learning_resources(title,skill,category,resource_type,scope,created_by)
                values ('Audio','GENERAL','MEDIA','AUDIO','GLOBAL',?) returning id
                """, UUID.class, user);
        UUID file = UUID.randomUUID();
        jdbc.update("""
                insert into public.learning_resource_files
                  (id,resource_id,storage_provider,object_path,original_filename,mime_type,size_bytes,archived_at)
                values (?,?,'LOCAL','used','a.mp3','audio/mpeg',1,null),
                       (gen_random_uuid(),?,'LOCAL','unused','b.mp3','audio/mpeg',1,null),
                       (gen_random_uuid(),?,'LOCAL','old','c.mp3','audio/mpeg',1,now())
                """, file, resource, resource, resource);
        UUID test = jdbc.queryForObject("""
                insert into public.tests(title,duration_minutes,status,created_by,primary_skill,test_type)
                values ('Audio test',60,'PUBLISHED',?,'LISTENING','SINGLE_SKILL') returning id
                """, UUID.class, user);
        UUID version = jdbc.queryForObject("""
                insert into public.test_versions(test_id,version_number,version_label,title,duration_minutes,
                  primary_skill,test_type,published_by,builder_content)
                values (?,1,'v1','Audio test',60,'LISTENING','SINGLE_SKILL',?,
                  jsonb_build_object('audioUrl',?::text,'repeat',?::text)) returning id
                """, UUID.class, test, user, "/admin/library/files/" + file + "/content",
                "/admin/library/files/" + file + "/content");
        jdbc.update("update public.tests set current_published_version_id=? where id=?", version, test);
        var after = library.summary();
        assertThat(after.resources()).isEqualTo(before.resources());
        assertThat(after.media()).isEqualTo(before.media() + 2);
        assertThat(after.inUse()).isEqualTo(before.inUse() + 2);
    }

    @Test
    void countsPendingAttemptsOnceRegardlessOfAiStatusAndExcludesReviewedWork() {
        UUID user = student();
        long baseline = (long) service.overview().kpis().pendingGradingCount().value();
        UUID writing = submittedAttempt(user, "WRITING");
        UUID speaking = submittedAttempt(user, "SPEAKING");
        jdbc.update("""
                insert into public.test_attempt_responses(attempt_id,question_key,question_type)
                values (?, 'one', 'WRITING'), (?, 'two', 'WRITING')
                """, writing, writing);
        jdbc.update("""
                insert into public.writing_evaluations
                  (test_attempt_response_id,task_type,essay_text,rubric_version,prompt_version,status)
                select id, 'task_2', 'essay', 'v1', 'v1', 'NOT_ELIGIBLE'
                from public.test_attempt_responses where attempt_id=?
                """, writing);
        jdbc.update("""
                insert into public.speaking_evaluations(attempt_id,student_id,question_key)
                values (?, ?, '__ATTEMPT__'), (?, ?, 'part-one')
                """, speaking, user, speaking, user);
        var result = service.overview();
        assertThat(result.kpis().pendingGradingCount().value()).isEqualTo(baseline + 2);
        assertThat(result.actionItems()).anyMatch(item -> item.id().equals("act-grading") && item.count() == baseline + 2);
        jdbc.update("""
                update public.writing_evaluations set teacher_status='PUBLISHED', status='AI_COMPLETED'
                where test_attempt_response_id in (select id from public.test_attempt_responses where attempt_id=?)
                """, writing);
        jdbc.update("""
                update public.speaking_evaluations set teacher_status='REVIEWED'
                where attempt_id=? and question_key='__ATTEMPT__'
                """, speaking);
        assertThat(service.overview().kpis().pendingGradingCount().value()).isEqualTo(baseline);
    }

    private UUID submittedAttempt(UUID user, String skill) {
        UUID version = jdbc.queryForObject("""
                with test as (
                  insert into public.tests(title, duration_minutes, status, created_by, primary_skill, test_type)
                  values ('Practice', 60, 'PUBLISHED', ?, cast(? as public.skill_type), 'SINGLE_SKILL')
                  returning *
                )
                insert into public.test_versions(test_id,version_number,version_label,title,duration_minutes,
                  primary_skill,test_type,published_by)
                select id,1,'v1',title,duration_minutes,primary_skill,test_type,created_by from test returning id
                """, UUID.class, user, skill);
        return jdbc.queryForObject("""
                insert into public.test_attempts(test_version_id,student_id,attempt_no,status,attempt_origin,submitted_at)
                values (?,?,1,'SUBMITTED','SELF_PRACTICE',now()) returning id
                """, UUID.class, version, user);
    }

    @Test
    void dashboardUsesRecordedAttendanceAndRealRoutes() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        jdbc.update("insert into public.profiles(id, full_name, email) values (?, 'Dashboard Student', 'dashboard@example.test')",
                studentId);
        jdbc.update("""
                insert into public.student_profiles(user_id, student_code, current_band, target_band)
                values (?, 'HV-DASHBOARD', 5.0, 6.5)
                """, studentId);
        jdbc.update("""
                insert into public.courses(id, code, name, capacity, starts_on, status, skill_pair, total_sessions)
                values (?, 'DASH-01', 'Dashboard Course', 20, ?, 'ACTIVE', 'LISTENING_READING', 3)
                """, courseId, LocalDate.now().minusDays(7));
        jdbc.update("""
                insert into public.enrollments(course_id, student_id, status, enrolled_at)
                values (?, ?, 'ACTIVE', now() - interval '30 days')
                """, courseId, studentId);

        for (int index = 0; index < 3; index++) {
            UUID sessionId = UUID.randomUUID();
            OffsetDateTime startsAt = OffsetDateTime.now().minusDays(3L - index);
            jdbc.update("""
                    insert into public.course_sessions(id, course_id, session_no, title, starts_at, ends_at, status)
                    values (?, ?, ?, ?, ?, ?, 'COMPLETED')
                    """, sessionId, courseId, (short) (index + 1), "Session " + (index + 1), startsAt,
                    startsAt.plusHours(2));
            jdbc.update("""
                    insert into public.attendance_records(session_id, student_id, status, is_confirmed)
                    values (?, ?, cast(? as public.attendance_status), true)
                    """, sessionId, studentId, index == 0 ? "PRESENT" : "ABSENT");
        }

        portal.recordVisit(studentId);
        var dashboard = service.overview("7d", courseId);

        assertThat(dashboard.kpis().activeStudents().value()).isEqualTo(1);
        assertThat(dashboard.kpis().averageAttendanceRate().formattedValue()).isEqualTo("33%");
        assertThat(dashboard.kpis().pendingLeads().targetRoute()).isEqualTo("/students?tab=leads");
        assertThat(dashboard.kpis().pendingGradingCount().targetRoute()).isEqualTo("/writing-evaluations");
        assertThat(dashboard.trend().points()).hasSize(3)
                .allSatisfy(point -> assertThat(point.attendanceRate()).isIn(0.0, 100.0));
        assertThat(dashboard.atRiskStudents()).singleElement()
                .satisfies(student -> {
                    assertThat(student.missedSessions()).isEqualTo(2);
                    assertThat(student.riskReason()).isEqualTo("2 buổi vắng");
                });
        assertThat(dashboard.coursePerformances()).singleElement()
                .satisfies(course -> assertThat(course.attendanceRate()).isEqualTo(33));
    }
}
