package com.theieltsspells.identity.application;

import com.theieltsspells.shared.application.CodedApiException;
import com.theieltsspells.identity.StudentPlanService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@org.springframework.test.context.ContextConfiguration(classes = com.theieltsspells.NonFinancialIntegrationApplication.class)
@SpringBootTest(properties={"spring.config.import=","app.dictionary.seed-on-startup=false","app.speech.warmup-enabled=false","app.writing-evaluation.enabled=false","app.zoom.enabled=false"})
@AutoConfigureMockMvc
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
class StudentAccessIntegrationTests {
    static final PostgreSQLContainer<?> DB=new PostgreSQLContainer<>("postgres:16-alpine");
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        DB.start();r.add("spring.datasource.url",DB::getJdbcUrl);r.add("spring.datasource.username",DB::getUsername);r.add("spring.datasource.password",DB::getPassword);
    }
    @Autowired StudentPlanService service;
    @Autowired StudentPlanUpgradeService upgrades;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    UUID student,admin;
    @BeforeEach void seed() {
        student=UUID.randomUUID();admin=UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values(?)",student);
        jdbc.update("insert into public.profiles(id,full_name,email) values(?,'Plan Student',?)",student,student+"@example.test");
        jdbc.update("insert into public.student_profiles(user_id,student_code) values(?,?)",student,"PLAN-"+student);
    }
    org.springframework.test.web.servlet.request.RequestPostProcessor role(String role) { return jwt().jwt(j->j.subject(("student".equals(role)?student:admin).toString())).authorities(new SimpleGrantedAuthority(role)); }
    @Test void directoryActivity() throws Exception {
        var code = UUID.randomUUID();
        jdbc.update("insert into public.student_portal_visits(student_id,last_seen_at) values (?,now())",student);
        jdbc.update("insert into public.practice_bank_access_codes(id,code_hash,code_prefix,class_name,kind,max_users) values (?,?,'TEST','Test','INTERNAL',2)",code,code.toString());
        jdbc.update("insert into public.practice_bank_access_grants(code_id,user_id) values (?,?)",code,student);
        String path = "/api/v1/admin/students?q=PLAN-" + student + "&size=1&order=ATTEMPTS_DESC";
        mvc.perform(get(path + "&recency=ONLINE&codeStatus=USED").with(role("admin")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].submittedCount").value(0))
                .andExpect(jsonPath("$.content[0].lastSeenAt").isNotEmpty())
                .andExpect(jsonPath("$.content[0].codeStatus").value("USED"));
        jdbc.update("update public.practice_bank_access_grants set revoked_at=now() where code_id=?",code);
        mvc.perform(get(path + "&codeStatus=REVOKED").with(role("admin")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].codeStatus").value("REVOKED"));
        mvc.perform(get(path + "&codeStatus=UNUSED").with(role("admin")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
    }

    void pro(int limit) {service.update(student,new StudentPlanService.Update(StudentPlanService.Plan.PRO,limit,service.get(student).revision()),admin);}
    @Test void basicDefaultsToNoPremiumAiAndOnlyAdminCanChangePlan() throws Exception {
        var view=service.get(student);assertThat(view.plan()).isEqualTo(StudentPlanService.Plan.BASIC);assertThat(view.weeklyLimit()).isEqualTo(7);
        assertThat(view.features().values()).allMatch(a->!a.available());assertThat(view.remainingThisWeek()).isZero();
        assertThatThrownBy(()->service.consume(student,StudentPlanService.Feature.SPEAKING_EXAMINER,UUID.randomUUID())).isInstanceOfSatisfying(CodedApiException.class,e->assertThat(e.status().value()).isEqualTo(403));
        mvc.perform(get("/api/v1/student/access-plan").with(role("student"))).andExpect(status().isOk()).andExpect(jsonPath("$.studentId").value(student.toString())).andExpect(jsonPath("$.plan").value("BASIC"));
        String path="/api/v1/admin/students/"+student+"/access-plan",body="{\"plan\":\"PRO\",\"weeklyLimit\":7,\"revision\":0}";
        mvc.perform(put(path).with(role("teacher")).contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(put(path).with(role("student")).contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(put(path).with(role("admin")).contentType("application/json").content(body)).andExpect(status().isOk()).andExpect(jsonPath("$.remainingThisWeek").value(7));
        mvc.perform(put(path).with(role("admin")).contentType("application/json").content(body)).andExpect(status().isConflict());
        mvc.perform(put(path).with(role("admin")).contentType("application/json").content("{\"plan\":\"PRO\",\"weeklyLimit\":-1,\"revision\":1}")).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select count(*) from student_access_plan_history where student_id=?",Integer.class,student)).isEqualTo(1);
    }
    @Test void weeklyLimitIsSharedAcrossThreeFeaturesAndRetriesDoNotSpendAnotherUse() {
        pro(7);UUID resource=UUID.randomUUID();
        service.consume(student,StudentPlanService.Feature.SPEAKING_EXAMINER,resource);
        service.consume(student,StudentPlanService.Feature.SPEAKING_EVALUATION,resource);
        assertThat(service.get(student).usedThisWeek()).isEqualTo(1);
        service.consume(student,StudentPlanService.Feature.SPEAKING_EVALUATION,UUID.randomUUID());
        for(int i=2;i<7;i++)service.consume(student,StudentPlanService.Feature.WRITING_EVALUATION,UUID.randomUUID());
        assertThatThrownBy(()->service.consume(student,StudentPlanService.Feature.SPEAKING_EVALUATION,UUID.randomUUID())).isInstanceOfSatisfying(CodedApiException.class,e->assertThat(e.status().value()).isEqualTo(429));
        service.consume(student,StudentPlanService.Feature.SPEAKING_EXAMINER,resource);
        assertThat(service.availableFor(student,StudentPlanService.Feature.SPEAKING_EXAMINER,resource)).isTrue();
        var view=service.get(student);assertThat(view.usedThisWeek()).isEqualTo(7);assertThat(view.remainingThisWeek()).isZero();
        assertThat(view.features().get(StudentPlanService.Feature.SPEAKING_EXAMINER).used()).isEqualTo(1);
        assertThat(view.features().get(StudentPlanService.Feature.SPEAKING_EVALUATION).available()).isFalse();
        assertThat(view.features().get(StudentPlanService.Feature.WRITING_EVALUATION).available()).isFalse();
        pro(2);assertThat(service.get(student).usedThisWeek()).isEqualTo(7);
        service.update(student,new StudentPlanService.Update(StudentPlanService.Plan.BASIC,2,service.get(student).revision()),admin);
        assertThat(service.availableFor(student,StudentPlanService.Feature.SPEAKING_EXAMINER,resource)).isFalse();
    }
    @Test void resetsAtMondayMidnightVietnamAndCountsOnlyCurrentWeek() {
        pro(7);var view=service.get(student);
        assertThat(view.weekStartsAt().getDayOfWeek()).isEqualTo(DayOfWeek.MONDAY);assertThat(view.weekStartsAt().toLocalTime()).isEqualTo(LocalTime.MIDNIGHT);assertThat(view.weekStartsAt().getOffset()).isEqualTo(ZoneOffset.ofHours(7));
        for(var usedAt:List.of(view.weekStartsAt().minusSeconds(1),view.resetsAt()))
            jdbc.update("insert into student_ai_weekly_usage(student_id,feature,resource_id,used_at) values(?,'WRITING_EVALUATION',?,?)",student,UUID.randomUUID(),usedAt);
        assertThat(service.get(student).features().get(StudentPlanService.Feature.WRITING_EVALUATION).used()).isZero();
    }
    @Test void concurrentRequestsCannotOverspendTheLastWeeklyUse() throws Exception {
        pro(1);var start=new CountDownLatch(1);
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Boolean>> tasks=new ArrayList<>();
            for(int i=0;i<2;i++) {var feature=StudentPlanService.Feature.values()[i];tasks.add(pool.submit(()->{start.await();try{service.consume(student,feature,UUID.randomUUID());return true;}catch(CodedApiException e){if(e.status().value()==429)return false;throw e;}}));}
            start.countDown();int accepted=0;for(var task:tasks)if(task.get(15,TimeUnit.SECONDS))accepted++;
            assertThat(accepted).isEqualTo(1);
        }
        assertThat(service.get(student).usedThisWeek()).isEqualTo(1);
    }
    @Test void directEnrollmentIsAtomicWithoutTuitionAndLegacyRequestsStayPending() throws Exception {
        UUID course=UUID.randomUUID();jdbc.update("insert into public.courses(id,code,name,skill_pair,total_sessions,capacity,starts_on,status) values(?,?,'No fee course','LISTENING_READING',10,10,current_date,'OPEN')",course,"NF-"+course);
        String body="{\"courseId\":\""+course+"\",\"studentId\":\""+student+"\",\"status\":\"ACTIVE\"}";
        mvc.perform(post("/api/v1/admin/enrollments").with(role("admissions")).contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/enrollments").with(role("admin")).contentType("application/json").content(body)).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("ACTIVE")).andExpect(jsonPath("$.startedOn").isNotEmpty());
        mvc.perform(post("/api/v1/admin/enrollments").with(role("admin")).contentType("application/json").content(body)).andExpect(status().isConflict());
        UUID legacyCourse=UUID.randomUUID();jdbc.update("insert into public.courses(id,code,name,skill_pair,total_sessions,capacity,starts_on,status) values(?,?,'Legacy course','LISTENING_READING',10,10,current_date,'OPEN')",legacyCourse,"NF-"+legacyCourse);
        mvc.perform(post("/api/v1/admin/enrollments").with(role("admissions")).contentType("application/json").content("{\"courseId\":\""+legacyCourse+"\",\"studentId\":\""+student+"\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"));
        mvc.perform(get("/api/v1/admin/students?active=true&page=0&size=10").with(role("admin"))).andExpect(status().isOk()).andExpect(jsonPath("$.content").isArray());
    }
    @Test void upgradeRequestIsOwnedIdempotentAndOnlyAdminResolvesIt() throws Exception {
        String path = "/api/v1/student/access-plan/upgrade-request";
        String queue = "/api/v1/admin/student-plan-upgrade-requests";
        mvc.perform(get(path).with(role("student"))).andExpect(status().isOk()).andExpect(jsonPath("$.request").isEmpty());
        mvc.perform(post(path)).andExpect(status().isUnauthorized());
        mvc.perform(post(path).with(role("teacher"))).andExpect(status().isForbidden());
        mvc.perform(post(path).with(role("student"))).andExpect(status().isOk()).andExpect(jsonPath("$.studentId").value(student.toString())).andExpect(jsonPath("$.status").value("PENDING"));
        UUID request = upgrades.current(student).request().id();
        mvc.perform(post(path).with(role("student"))).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(request.toString()));
        assertThat(service.get(student).plan()).isEqualTo(StudentPlanService.Plan.BASIC);
        mvc.perform(get(queue).with(role("student"))).andExpect(status().isForbidden());
        mvc.perform(get(queue).with(role("teacher"))).andExpect(status().isForbidden());
        mvc.perform(get(queue).with(role("admin"))).andExpect(status().isOk()).andExpect(jsonPath("$.content[?(@.id == '"+request+"')]").isNotEmpty());
        mvc.perform(post(queue+"/"+request+"/reject").with(role("student"))).andExpect(status().isForbidden());
        mvc.perform(post(queue+"/"+request+"/reject").with(role("admin"))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));
        assertThat(service.get(student).plan()).isEqualTo(StudentPlanService.Plan.BASIC);
        mvc.perform(post(queue+"/"+request+"/reject").with(role("admin"))).andExpect(status().isConflict());
        UUID second = upgrades.submit(student).id();
        assertThat(second).isNotEqualTo(request);
        pro(7);
        assertThat(upgrades.current(student).request().status()).isEqualTo("APPROVED");
        assertThat(jdbc.queryForObject("select resolved_by from student_plan_upgrade_requests where id=?", UUID.class, second)).isEqualTo(admin);
        assertThat(jdbc.queryForObject("select count(*) from student_plan_upgrade_requests where student_id=? and status='PENDING'", Integer.class, student)).isZero();
        mvc.perform(post(path).with(role("student"))).andExpect(status().isUnprocessableEntity());
        UUID other = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values(?)", other);
        jdbc.update("insert into public.profiles(id,full_name,email) values(?,'Other student',?)", other, other+"@example.test");
        jdbc.update("insert into public.student_profiles(user_id,student_code) values(?,?)", other, "PLAN-"+other);
        mvc.perform(get(path).with(jwt().jwt(j->j.subject(other.toString())).authorities(new SimpleGrantedAuthority("student"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.request").isEmpty());
    }
    @Test void concurrentUpgradeSubmissionCreatesOnePendingRequest() throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        try {
            var results = pool.invokeAll(List.of((Callable<UUID>) () -> upgrades.submit(student).id(), () -> upgrades.submit(student).id()));
            assertThat(results.get(0).get()).isEqualTo(results.get(1).get());
            assertThat(jdbc.queryForObject("select count(*) from student_plan_upgrade_requests where student_id=? and status='PENDING'", Integer.class, student)).isEqualTo(1);
        } finally { pool.shutdownNow(); }
    }

}
