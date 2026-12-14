package com.theieltsspells.testing.application;

import com.theieltsspells.testing.application.dto.CreateSystemTestAssignmentRequest;
import com.theieltsspells.shared.application.BusinessRuleException;
import com.theieltsspells.shared.application.ConflictException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import java.time.OffsetDateTime;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real isolated PostgreSQL, including V131, and existing student delivery/security. */
class SystemTestAssignmentIntegrationTests extends AttemptAnnotationsIntegrationTests {
    @Autowired SystemTestAssignmentService systemTests;
    @Autowired StudentPracticeCatalogService catalog;

    UUID published(String skill) {
        UUID previous = attempt(skill, "GRADED");
        UUID version = jdbc.queryForObject("select test_version_id from test_attempts where id=?", UUID.class, previous);
        jdbc.update("update tests set status='PUBLISHED', current_published_version_id=? where id=(select test_id from test_versions where id=?)", version, version);
        return version;
    }
    void studentRole(UUID id) {
        jdbc.update("insert into user_roles(user_id,role) values(?,'STUDENT') on conflict do nothing", id);
    }
    CreateSystemTestAssignmentRequest request(UUID version, int attempts, OffsetDateTime opens, OffsetDateTime closes) {
        return new CreateSystemTestAssignmentRequest(version, opens, closes, (short) attempts, "EXAM", null, true, "Làm bài độc lập.");
    }

    @Test void newStudentsWithoutEnrollmentsSeeTheTestAndUseTheirOwnLimitedAttempts() {
        var created = systemTests.create(request(published("READING"), 1, null, OffsetDateTime.now().plusMinutes(10)), student);
        UUID newcomer = person(); studentRole(newcomer);
        assertThat(systemTests.list(newcomer, "READING", true)).extracting(item -> item.id()).contains(created.id());
        var page = catalog.list(newcomer, com.theieltsspells.shared.persistence.enums.SkillType.READING,
                null, "ALL", "ALL", "", "ALL", 0, 1);
        assertThat(page.content()).hasSize(1);
        assertThat(page.content().getFirst().systemTest().id()).isEqualTo(created.id());
        assertThat(page.content().getFirst().testVersionId()).isEqualTo(created.testVersionId());
        var started = reading.startOrResume(created.id(), newcomer);
        assertThat(reading.startOrResume(created.id(), newcomer).attemptId()).isEqualTo(started.attemptId());
        assertThat(started.courseId()).isNull();
        assertThat(started.expiresAt()).isBeforeOrEqualTo(created.closesAt());
        assertThat(reading.submit(started.attemptId(), newcomer).status()).isEqualTo("GRADED");
        service.save(started.attemptId(), UUID.randomUUID(), mark("s1", "HIGHLIGHT"), newcomer);
        assertThat(service.list(started.attemptId(), newcomer)).hasSize(1);
        assertThatThrownBy(() -> reading.startOrResume(created.id(), newcomer)).isInstanceOf(BusinessRuleException.class).hasMessageContaining("hết số lượt");
        var result = systemTests.results(created.id(), 0, 100);
        assertThat(result.content()).anySatisfy(row -> { assertThat(row.studentId()).isEqualTo(newcomer); assertThat(row.attemptsCount()).isEqualTo(1); });
    }

    @Test void scheduledClosedArchivedAndDuplicateCampaignsRespectTheirLifecycle() {
        studentRole(student);
        UUID version = published("LISTENING");
        var scheduled = systemTests.create(request(version, 2, OffsetDateTime.now().plusHours(1), OffsetDateTime.now().plusDays(1)), student);
        assertThat(systemTests.list(student, "LISTENING", true)).noneMatch(item -> item.id().equals(scheduled.id()));
        assertThatThrownBy(() -> reading.startOrResume(scheduled.id(), student)).isInstanceOf(BusinessRuleException.class).hasMessageContaining("chưa đến");
        assertThatThrownBy(() -> systemTests.create(request(version, 2, null, OffsetDateTime.now().plusDays(1)), student)).isInstanceOf(ConflictException.class);
        systemTests.archive(scheduled.id());
        var open = systemTests.create(request(version, 2, null, OffsetDateTime.now().plusDays(1)), student);
        jdbc.update("update test_assignments set closes_at=now()-interval '1 second' where id=?", open.id());
        assertThat(systemTests.list(student, "LISTENING", true)).noneMatch(item -> item.id().equals(open.id()));
        assertThatThrownBy(() -> reading.startOrResume(open.id(), student)).isInstanceOf(BusinessRuleException.class).hasMessageContaining("đã đóng");
    }

    @Test void onlyGlobalAdministratorsMayManageCampaignsAndResults() throws Exception {
        UUID version = published("READING");
        String body = json.writeValueAsString(request(version, 2, null, OffsetDateTime.now().plusDays(1)));
        mvc.perform(post("/api/v1/admin/system-test-assignments").with(user(student, "teacher")).contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/system-test-assignments").with(user(student, "student")).contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/system-test-assignments").with(user(student, "admin")).contentType("application/json").content(body)).andExpect(status().isCreated());
        mvc.perform(get("/api/v1/admin/system-test-assignments").with(user(student, "teacher"))).andExpect(status().isForbidden());
        studentRole(other);
        mvc.perform(get("/api/v1/student/system-test-assignments?skill=READING").with(user(other, "student"))).andExpect(status().isOk());
    }

    @Test void ordinaryCourseAssignmentsCannotLoseTheirEnrollmentBoundary() {
        studentRole(student);
        assertThatThrownBy(() -> SystemTestAssignmentService.assertAccess(jdbc, UUID.randomUUID(), student))
                .isInstanceOf(com.theieltsspells.shared.application.ResourceNotFoundException.class);
        UUID inactive = person(); studentRole(inactive);
        jdbc.update("update profiles set is_active=false where id=?", inactive);
        assertThatThrownBy(() -> systemTests.list(inactive, "READING", true)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> systemTests.create(request(published("READING"), 1, null, OffsetDateTime.now().minusDays(1)), student)).isInstanceOf(BusinessRuleException.class);
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"READING", "LISTENING"})
    void reportUsesSubmittedAttemptsAndTheBestAttemptForEveryDetailAndExportsExcel(String skill) throws Exception {
        UUID test = jdbc.queryForObject("insert into tests(title,created_by,primary_skill,test_type) values('Report test',?,cast(? as skill_type),'SINGLE_SKILL') returning id",UUID.class,student,skill);
        UUID version = jdbc.queryForObject("insert into test_versions(test_id,version_number,version_label,title,duration_minutes,primary_skill,test_type,published_by,builder_content) values(?,1,'v1','Report test',60,cast(? as skill_type),'SINGLE_SKILL',?,cast(? as jsonb)) returning id",UUID.class,test,skill,student,"{\"coverImage\":{\"fileUrl\":\"/api/v1/files/report-cover/preview\",\"altText\":\"Published cover\"}}");
        jdbc.update("update tests set status='PUBLISHED',current_published_version_id=? where id=?",version,test);
        var campaign = systemTests.create(request(version, 5, null, OffsetDateTime.now().plusDays(1)),student);
        assertThat(campaign.coverImage()).containsEntry("altText","Published cover");
        int sectionCount = skill.equals("READING") ? 3 : 4;
        for(int n=1;n<=sectionCount;n++) {
            jdbc.update("insert into test_version_sections(test_version_id,section_key,section_no,title,display_order) values(?,?,?,?,?)",version,"s"+n,n,"Section "+n,n-1);
            UUID section=jdbc.queryForObject("select id from test_version_sections where test_version_id=? and section_no=?",UUID.class,version,n);
            UUID group=jdbc.queryForObject("insert into test_version_question_groups(test_version_id,section_id,group_key,title,type_format,instructions,display_order) values(?,?,?,'Questions','FILL_IN_BLANK','Write one word',0) returning id",UUID.class,version,section,"g"+n);
            jdbc.update("insert into test_version_questions(test_version_id,group_id,question_key,question_no,type_format,prompt,correct_answers,display_order) values(?,?,?,?,'FILL_IN_BLANK','Answer','[\"yes\"]',0)",version,group,"q"+n,n);
        }
        UUID learner=person(); studentRole(learner);
        UUID best=null;
        for(int n=1;n<=3;n++) {
            UUID attempt=reading.startOrResume(campaign.id(),learner).attemptId();
            reading.submit(attempt,learner);
            jdbc.update("update test_attempts set auto_score=?,final_score=?,started_at=now()-make_interval(secs=>?),submitted_at=now() where id=?",n==1?1:2,n==1?1:2,n==3?50:100,attempt);
            for(int q=1;q<=2;q++) jdbc.update("insert into test_attempt_responses(attempt_id,question_key,question_type,answer,is_correct,auto_score) values(?,?,'FILL_IN_BLANK','{\"value\":\"yes\"}',true,1)",attempt,"q"+q);
            if(n==3) best=attempt;
        }
        reading.startOrResume(campaign.id(),learner); // Exclude the unfinished fourth attempt.
        UUID untouched=person(); studentRole(untouched);
        var report=systemTests.results(campaign.id(),0,1);
        assertThat(report.totalElements()).isEqualTo(1);
        var row=report.content().getFirst();
        assertThat(row.studentId()).isEqualTo(learner);
        assertThat(row.attemptId()).isEqualTo(best);
        assertThat(row.attemptsCount()).isEqualTo(3);
        assertThat(row.averageScore()).isEqualByComparingTo("1.67");
        assertThat(row.durationSeconds()).isEqualTo(50);
        assertThat(row.sections()).hasSize(sectionCount);
        assertThat(row.sections().getFirst().score()).isEqualByComparingTo("1");
        assertThat(row.wrongQuestions()).contains(3);
        assertThat(row.wrongQuestions()).doesNotContain(1,2);
        assertThat(systemTests.results(campaign.id(),1,1).content()).isEmpty();
        // More than one export page: all submitted students must be present in Excel.
        jdbc.update("update profiles set full_name='AAA Report learner' where id=?",learner);
        if(skill.equals("READING")) for(int i=0;i<100;i++) {
            UUID extra=person();
            jdbc.update("insert into test_attempts(test_assignment_id,test_version_id,student_id,attempt_no,status,attempt_origin,started_at,submitted_at,auto_score,final_score) values(?,?,?,1,'GRADED','ASSIGNMENT',now()-interval '1 minute',now(),1,1)",campaign.id(),version,extra);
        }
        mvc.perform(get("/api/v1/admin/system-test-assignments/"+campaign.id()+"/results.xlsx").with(user(student,"teacher"))).andExpect(status().isForbidden());
        byte[] excel=mvc.perform(get("/api/v1/admin/system-test-assignments/"+campaign.id()+"/results.xlsx").with(user(student,"admin"))).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try(var workbook=org.apache.poi.ss.usermodel.WorkbookFactory.create(new java.io.ByteArrayInputStream(excel))) {
            var sheet=workbook.getSheetAt(0);
            assertThat(sheet.getLastRowNum()).isEqualTo(skill.equals("READING")?102:2);
            assertThat(sheet.getRow(2).getCell(1).getNumericCellValue()).isEqualTo(3);
            assertThat(sheet.getRow(2).getCell(3).getNumericCellValue()).isEqualTo(2);
            assertThat(sheet.getRow(1).getCell(6).getStringCellValue()).isEqualTo(skill.equals("READING")?"Passage 1":"Part 1");
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"READING", "LISTENING"})
    void systemChecksAlwaysRequireExamEvenForLegacyPracticeAssignments(String skill) {
        studentRole(student);
        UUID version=published(skill);
        var request=new CreateSystemTestAssignmentRequest(version,null,OffsetDateTime.now().plusDays(1),(short)2,"PRACTICE",null,true,null);
        var campaign=systemTests.create(request,student);
        assertThat(campaign.mode()).isEqualTo("EXAM");
        assertThat(jdbc.queryForObject("select mode from test_assignments where id=?",String.class,campaign.id())).isEqualTo("EXAM");
        // A previously created practice-mode global check must also open as an exam.
        jdbc.update("update test_assignments set mode='PRACTICE' where id=?",campaign.id());
        var started=reading.startOrResume(campaign.id(),student);
        assertThat(started.timerMode()).isEqualTo("EXAM");
        assertThat(started.examInterfaceRequired()).isTrue();
        assertThat(reading.getAttempt(started.attemptId(),student).examInterfaceRequired()).isTrue();
        assertThat(systemTests.list(student,skill,true)).filteredOn(item->item.id().equals(campaign.id())).allSatisfy(item->assertThat(item.mode()).isEqualTo("EXAM"));
        var ordinary=reading.getAttempt(attempt(skill,"IN_PROGRESS"),student);
        assertThat(ordinary.examInterfaceRequired()).isFalse();
    }

}
