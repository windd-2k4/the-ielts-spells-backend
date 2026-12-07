package com.theieltsspells.adaptivelearning.application;

import com.theieltsspells.adaptivelearning.application.dto.AdaptiveInterventionRequest;
import com.theieltsspells.shared.application.ConflictException;
import com.theieltsspells.shared.application.ReadingAttemptGradedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@org.springframework.test.context.ContextConfiguration(classes = com.theieltsspells.NonFinancialIntegrationApplication.class)
@SpringBootTest(properties = {"spring.config.import=", "app.adaptive-learning.enabled=true",
        "app.dictionary.seed-on-startup=false", "app.speech.warmup-enabled=false",
        "app.writing-evaluation.enabled=false", "app.zoom.enabled=false"})
@AutoConfigureMockMvc
@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
class AdaptiveLearningIntegrationTests {
    static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>("postgres:16-alpine");
    static final UUID MAPPING = UUID.fromString("a86d0000-0000-4000-8000-000000000001");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        DB.start();
        registry.add("spring.datasource.url", DB::getJdbcUrl);
        registry.add("spring.datasource.username", DB::getUsername);
        registry.add("spring.datasource.password", DB::getPassword);
    }

    @Autowired AdaptiveLearningApplicationService service;
    @Autowired AdaptiveStudioService studio;
    @Autowired AdaptiveJourneyService journey;
    @Autowired JdbcTemplate jdbc;
    @Autowired ApplicationEventPublisher publisher;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;
    @Autowired MockMvc mvc;
    @Autowired com.fasterxml.jackson.databind.ObjectMapper objectMapper;
    UUID learner;

    @BeforeEach void setUp() { learner = UUID.randomUUID(); }

    @Test void studentJourneyAndNotebookAreOwnedAndGroupTheWholeEvidenceSet() throws Exception {
        publish(event());
        var auth = jwt().jwt(j -> j.subject(learner.toString())).authorities(new SimpleGrantedAuthority("student"));
        String root = "/api/v1/student/adaptive-learning";
        mvc.perform(post(root + "/journey/refresh").with(auth).param("learnerId", UUID.randomUUID().toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.profile.learnerId").value(learner.toString()))
                .andExpect(jsonPath("$.graph.threshold").value(.75)).andExpect(jsonPath("$.graph.components[0].learnersWithEvidence").doesNotExist());
        for (String grouping : List.of("COMPONENT", "QUESTION_TYPE", "ATTEMPT", "RECENT", "SKILL")) {
            mvc.perform(get(root + "/mistakes").param("groupBy", grouping).with(auth))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].mistakeCount").value(1));
        }
        mvc.perform(get(root + "/mistakes").param("groupBy", "invalid").with(auth)).andExpect(status().isBadRequest());
        mvc.perform(get(root + "/mistakes").with(jwt().jwt(j -> j.subject(UUID.randomUUID().toString())).authorities(new SimpleGrantedAuthority("student"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(root + "/mistakes/items").param("key", "reading.main-idea").with(auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].questionKey").value("q2"));
        mvc.perform(get(root + "/decisions").with(auth)).andExpect(status().isOk()).andExpect(jsonPath("$.content").isNotEmpty());
    }

    @Test void notebookReviewRechecksResultVisibilityAndNeverUpdatesMastery() throws Exception {
        UUID version = seedReadingVersion(), course = UUID.randomUUID(), assignment = UUID.randomUUID(), attempt = UUID.randomUUID();
        UUID test = jdbc.queryForObject("select test_id from test_versions where id=?", UUID.class, version);
        jdbc.update("insert into courses(id,code,name,skill_pair,total_sessions,capacity,starts_on,status) values(?,?,'Journey privacy','LISTENING_READING',10,10,current_date,'OPEN')", course, "J-" + course);
        jdbc.update("insert into enrollments(course_id,student_id,status) values(?,?,'ACTIVE')", course, learner);
        jdbc.update("insert into test_assignments(id,test_id,test_version_id,course_id,assigned_by,show_result_after_submit) values(?,?,?,?,?,true)", assignment, test, version, course, learner);
        jdbc.update("insert into test_attempts(id,test_assignment_id,test_version_id,student_id,attempt_no,status,submitted_at) values(?,?,?,?,1,'GRADED',now())", attempt, assignment, version, learner);
        jdbc.update("insert into test_attempt_responses(attempt_id,question_key,question_type,answer,is_correct) values(?,'q1','MATCHING_HEADINGS','{\"value\":\"ii\"}',false)", attempt);
        var profile = service.synchronize(learner);
        var auth = jwt().jwt(j -> j.subject(learner.toString())).authorities(new SimpleGrantedAuthority("student"));
        String review = "/api/v1/student/adaptive-learning/mistakes/review";
        var reviewResponse = mvc.perform(get(review).param("attemptId", attempt.toString()).param("questionKey", "q1").with(auth)).andReturn().getResponse();
        assertThat(reviewResponse.getStatus()).as("Adaptive review response: %s", reviewResponse.getContentAsString()).isEqualTo(200);
        var reviewJson = objectMapper.readTree(reviewResponse.getContentAsString());
        assertThat(reviewJson.path("resultVisible").asBoolean()).isTrue();
        assertThat(reviewJson.path("answer").path("value").asText()).isEqualTo("ii");
        assertThat(reviewJson.path("correctAnswers").get(0).asText()).isEqualTo("i");
        assertThat(reviewJson.path("prompt").asText()).isEqualTo("Choose heading");
        assertThat(service.learnerProfile(learner).knowledgeStates()).isEqualTo(profile.knowledgeStates());
        mvc.perform(get(review).param("attemptId", attempt.toString()).param("questionKey", "q1")
                .with(jwt().jwt(j -> j.subject(UUID.randomUUID().toString())).authorities(new SimpleGrantedAuthority("student")))).andExpect(status().isNotFound());
        jdbc.update("update test_assignments set show_result_after_submit=false where id=?", assignment);
        mvc.perform(get(review).param("attemptId", attempt.toString()).param("questionKey", "q1").with(auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$.resultVisible").value(false)).andExpect(jsonPath("$.correctAnswers").isEmpty())
                .andExpect(jsonPath("$.answer").isEmpty()).andExpect(jsonPath("$.explanation").doesNotExist());
        jdbc.update("update enrollments set status='WITHDRAWN' where course_id=? and student_id=?", course, learner);
        mvc.perform(get(review).param("attemptId", attempt.toString()).param("questionKey", "q1").with(auth)).andExpect(status().is4xxClientError());
    }

    @Test void studioModelWritesValidateCyclesAndPersistAudit() throws Exception {
        var actor = UUID.randomUUID();
        var write = new com.theieltsspells.adaptivelearning.application.dto.AdaptiveStudioDtos.ComponentWrite("Studio test", "Reading", true);
        String a = studio.createComponent(write, actor), b = studio.createComponent(write, actor), c = studio.createComponent(write, actor);
        var ab = new com.theieltsspells.adaptivelearning.application.dto.AdaptiveStudioDtos.RelationWrite(a, b, "PREREQUISITE");
        studio.createRelation(ab, actor);
        studio.createRelation(new com.theieltsspells.adaptivelearning.application.dto.AdaptiveStudioDtos.RelationWrite(b, c, "PREREQUISITE"), actor);
        assertThatThrownBy(() -> studio.createRelation(ab, actor)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> studio.createRelation(new com.theieltsspells.adaptivelearning.application.dto.AdaptiveStudioDtos.RelationWrite(c, a, "PREREQUISITE"), actor)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> studio.createRelation(new com.theieltsspells.adaptivelearning.application.dto.AdaptiveStudioDtos.RelationWrite(a, a, "SUPPORTS"), actor)).isInstanceOf(ConflictException.class);
        studio.removeRelation(ab, actor);
        studio.updateComponent(a, new com.theieltsspells.adaptivelearning.application.dto.AdaptiveStudioDtos.ComponentWrite("Updated", null, false), actor);
        assertThat(jdbc.queryForObject("select count(*) from adaptive_model_audit where actor_id=?", Integer.class, actor)).isEqualTo(7);
        for (String role : List.of("student", "teacher", "admissions")) {
            mvc.perform(post("/api/v1/admin/adaptive-learning/studio/components").with(jwt().authorities(new SimpleGrantedAuthority(role)))
                    .contentType("application/json").content(objectMapper.writeValueAsString(write))).andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/v1/admin/adaptive-learning/studio/policy").with(jwt().authorities(new SimpleGrantedAuthority("admissions"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.threshold").value(.75)).andExpect(jsonPath("$.prerequisitesAffectSelection").value(false));
    }

    @Test void studioSimulationUsesRealKernelAndDoesNotWriteLearnerData() throws Exception {
        publish(event());
        var before = service.learnerProfile(learner);
        var component = before.knowledgeStates().getFirst().componentCode();
        int eventCount = jdbc.queryForObject("select count(*) from adaptive_learning_events", Integer.class);
        int decisions = jdbc.queryForObject("select count(*) from adaptive_recommendations", Integer.class);
        mvc.perform(post("/api/v1/admin/adaptive-learning/studio/simulate").with(jwt().authorities(new SimpleGrantedAuthority("admin")))
                .contentType("application/json").content("{\"componentCode\":\"" + component + "\",\"initialMastery\":0.5,\"initialEvidenceCount\":0,\"answers\":[true,false]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.steps[0].eligible").value(false))
                .andExpect(jsonPath("$.steps[1].mastery").value(.6)).andExpect(jsonPath("$.steps[2].mastery").value(.48))
                .andExpect(jsonPath("$.steps[2].confidence").value(.2));
        assertThat(service.learnerProfile(learner).knowledgeStates()).isEqualTo(before.knowledgeStates());
        assertThat(jdbc.queryForObject("select count(*) from adaptive_learning_events", Integer.class)).isEqualTo(eventCount);
        assertThat(jdbc.queryForObject("select count(*) from adaptive_recommendations", Integer.class)).isEqualTo(decisions);
        var matrix = studio.matrix(List.of(learner, UUID.randomUUID()));
        assertThat(matrix).singleElement().satisfies(s -> assertThat(s.mastery()).isEqualByComparingTo("0.4800"));
        assertThat(studio.evidence(learner, null, null, 0, 2).content()).hasSize(2);
        assertThat(studio.evidence(learner, null, false, 0, 20).content()).singleElement().satisfies(e -> assertThat(e.questionKey()).isEqualTo("q2"));
        assertThat(studio.decisions(learner, null, 0, 20).content()).hasSize(1);
    }

    @Test void studioQuestionOverridesRestoreFallbackAndRejectUnknownQuestions() throws Exception {
        UUID version = seedReadingVersion(), actor = UUID.randomUUID();
        var question = studio.questions(version, "", 0, 20).content().getFirst();
        assertThat(question.explicit()).isFalse();
        String code = studio.createComponent(new com.theieltsspells.adaptivelearning.application.dto.AdaptiveStudioDtos.ComponentWrite("Explicit mapping test", "", true), actor);
        studio.mapQuestion(version, question.key(), new com.theieltsspells.adaptivelearning.application.dto.AdaptiveStudioDtos.MappingWrite(code), actor);
        assertThat(studio.questions(version, "", 0, 20).content().getFirst().componentCode()).isEqualTo(code);
        studio.mapQuestion(version, question.key(), new com.theieltsspells.adaptivelearning.application.dto.AdaptiveStudioDtos.MappingWrite(null), actor);
        assertThat(studio.questions(version, "", 0, 20).content().getFirst().componentCode()).isEqualTo(question.componentCode());
        assertThatThrownBy(() -> studio.mapQuestion(version, "missing", new com.theieltsspells.adaptivelearning.application.dto.AdaptiveStudioDtos.MappingWrite(code), actor))
                .isInstanceOf(com.theieltsspells.shared.application.ResourceNotFoundException.class);
        assertThat(studio.activities(actor, null, null, null, 0, 20).content()).isNotEmpty();
    }

    ReadingAttemptGradedEvent event() {
        return new ReadingAttemptGradedEvent(UUID.randomUUID(), learner, UUID.randomUUID(), "READING",
                "Reading practice", OffsetDateTime.now(), List.of(
                new ReadingAttemptGradedEvent.QuestionEvidence("q1", "MATCHING_HEADINGS", true, true),
                new ReadingAttemptGradedEvent.QuestionEvidence("q2", "MATCHING_HEADINGS", true, false),
                new ReadingAttemptGradedEvent.QuestionEvidence("q3", "MATCHING_HEADINGS", false, null)));
    }

    void publish(ReadingAttemptGradedEvent event) throws InterruptedException {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> publisher.publishEvent(event));
        for (int i = 0; i < 200; i++) {
            if (jdbc.queryForObject("select count(*) from adaptive_learning_events where source_event_id=? and processed_at is not null", Integer.class, event.attemptId()) == 1) return;
            Thread.sleep(50);
        }
        throw new AssertionError("Adaptive after-commit listener did not finish");
    }

    @Test void gradedEventIsProcessedOnceAndMistakesAreOwnedByTheLearner() throws Exception {
        var event = event();
        publish(event); publish(event);
        var profile = service.learnerProfile(learner);
        assertThat(profile.knowledgeStates()).singleElement().satisfies(state -> {
            assertThat(state.evidenceCount()).isEqualTo(2);
            assertThat(state.correctCount()).isEqualTo(1);
            assertThat(state.masteryProbability()).isEqualByComparingTo("0.4800");
        });
        assertThat(profile.recentMistakes()).singleElement().satisfies(mistake -> {
            assertThat(mistake.questionKey()).isEqualTo("q2");
            assertThat(mistake.attemptId()).isEqualTo(event.attemptId());
        });
        assertThat(profile.recommendations()).hasSize(1);
        assertThat(service.learnerProfile(UUID.randomUUID()).recentMistakes()).isEmpty();
        mvc.perform(get("/api/v1/student/adaptive-learning/profile").param("learnerId", learner.toString())
                .with(jwt().jwt(j -> j.subject(UUID.randomUUID().toString())).authorities(new SimpleGrantedAuthority("student"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.knowledgeStates").isEmpty()).andExpect(jsonPath("$.recentMistakes").isEmpty());
        mvc.perform(get("/api/v1/student/adaptive-learning/profile")
                .with(jwt().jwt(j -> j.subject(learner.toString())).authorities(new SimpleGrantedAuthority("student"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.recentMistakes[0].questionKey").value("q2"));
    }

    @Test void interventionAndRecalculationPersistHistoryAndDoNotCountEvidenceTwice() throws Exception {
        publish(event());
        UUID actor = UUID.randomUUID();
        var original = service.currentRecommendation(learner).orElseThrow();
        service.acceptRecommendation(original.id(), learner);
        var manual = service.intervene(learner, new AdaptiveInterventionRequest(MAPPING, "Tập trung tìm ý chính trước khi chọn tiêu đề."), actor);
        assertThat(manual.recommendations()).filteredOn(r -> r.status().equals("ACTIVE")).singleElement()
                .satisfies(r -> { assertThat(r.decisionSource()).isEqualTo("MANUAL"); assertThat(r.reason()).contains("Tập trung"); });
        assertThat(jdbc.queryForObject("select count(*) from adaptive_recommendations where learner_id=? and created_by=? and decision_source='MANUAL'", Integer.class, learner, actor)).isEqualTo(1);
        var recalculated = service.recalculate(learner, actor);
        assertThat(recalculated.knowledgeStates().getFirst().evidenceCount()).isEqualTo(2);
        assertThat(recalculated.knowledgeStates().getFirst().masteryProbability()).isEqualByComparingTo("0.4800");
        assertThat(recalculated.recommendations()).hasSize(3);
        assertThat(recalculated.recommendations()).filteredOn(r -> r.status().equals("ACTIVE")).singleElement()
                .satisfies(r -> assertThat(r.decisionSource()).isEqualTo("RECALCULATED"));
        assertThat(recalculated.recommendations()).filteredOn(r -> r.id().equals(original.id())).singleElement()
                .satisfies(r -> assertThat(r.acceptedAt()).isNotNull());
        service.recalculate(learner, actor);
        assertThat(service.learnerProfile(learner).knowledgeStates().getFirst().evidenceCount()).isEqualTo(2);
    }

    @Test void managementMutationsRequireAdminAndValidEvidence() throws Exception {
        publish(event());
        String path = "/api/v1/admin/adaptive-learning/learners/" + learner;
        for (String role : List.of("student", "teacher", "admissions")) {
            mvc.perform(post(path + "/recalculate").with(jwt().authorities(new SimpleGrantedAuthority(role))))
                    .andExpect(status().isForbidden());
            mvc.perform(post(path + "/interventions").with(jwt().authorities(new SimpleGrantedAuthority(role)))
                    .contentType("application/json").content("{\"contentMappingId\":\"" + MAPPING + "\",\"reason\":\"Review\"}"))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(post(path + "/interventions").with(jwt().authorities(new SimpleGrantedAuthority("admin")))
                .contentType("application/json").content("{\"contentMappingId\":\"" + MAPPING + "\",\"reason\":\" \"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(path + "/recalculate").with(jwt().jwt(j -> j.subject(UUID.randomUUID().toString())).authorities(new SimpleGrantedAuthority("admin"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.knowledgeStates[0].evidenceCount").value(2));
        assertThatThrownBy(() -> service.intervene(learner, new AdaptiveInterventionRequest(UUID.randomUUID(), "Review"), UUID.randomUUID()))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.recalculate(UUID.randomUUID(), UUID.randomUUID())).isInstanceOf(ConflictException.class);
    }

    @Test void historicalGradesStartPracticeAndCompletionCloseTheLearningLoop() throws Exception {
        UUID version = seedReadingVersion();
        UUID historical = UUID.randomUUID();
        jdbc.update("""
                insert into public.test_attempts(id,test_version_id,student_id,attempt_no,status,attempt_origin,started_at,submitted_at)
                values(?,?,?,1,'GRADED','SELF_PRACTICE',now()-interval '20 minutes',now()-interval '15 minutes')
                """, historical, version, learner);
        jdbc.update("""
                insert into public.test_attempt_responses(attempt_id,question_key,question_type,answer,is_correct)
                values(?,'q1','MATCHING_HEADINGS','{"value":"ii"}',false)
                """, historical);
        var studentAuth = jwt().jwt(j -> j.subject(learner.toString())).authorities(new SimpleGrantedAuthority("student"));
        var initial = objectMapper.readValue(mvc.perform(post("/api/v1/student/adaptive-learning/refresh").with(studentAuth))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),
                com.theieltsspells.adaptivelearning.application.dto.AdaptiveLearnerProfileResponse.class);
        assertThat(initial.knowledgeStates()).singleElement().satisfies(s -> {
            assertThat(s.evidenceCount()).isEqualTo(1);
            assertThat(s.masteryProbability()).isEqualByComparingTo("0.4000");
        });
        UUID recommendation = initial.recommendations().getFirst().id();
        String startPath = "/api/v1/student/adaptive-learning/recommendations/" + recommendation + "/start";
        var start = objectMapper.readValue(mvc.perform(post(startPath).with(studentAuth))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),
                com.theieltsspells.adaptivelearning.application.dto.AdaptiveStartResponse.class);
        assertThat(start.attemptId()).isNotNull().isNotEqualTo(historical);
        mvc.perform(post(startPath).with(studentAuth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.attemptId").value(start.attemptId().toString()));
        String attemptPath = "/api/v1/student/reading/attempts/" + start.attemptId();
        mvc.perform(get(attemptPath).with(studentAuth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        mvc.perform(post("/api/v1/student/adaptive-learning/recommendations/" + recommendation + "/start")
                .with(jwt().jwt(j -> j.subject(UUID.randomUUID().toString())).authorities(new SimpleGrantedAuthority("student"))))
                .andExpect(status().isNotFound());
        mvc.perform(put(attemptPath + "/responses").with(studentAuth).contentType("application/json").content("""
                {"responses":[{"questionKey":"q1","answer":{"value":"i"},"clientRevision":1}]}
                """)).andExpect(status().isOk());
        mvc.perform(post(attemptPath + "/submit").with(studentAuth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("GRADED"));
        mvc.perform(get(attemptPath + "/result").with(studentAuth)).andExpect(status().isOk());
        var after = objectMapper.readValue(mvc.perform(post("/api/v1/student/adaptive-learning/refresh").with(studentAuth))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),
                com.theieltsspells.adaptivelearning.application.dto.AdaptiveLearnerProfileResponse.class);
        assertThat(after.knowledgeStates().getFirst().evidenceCount()).isEqualTo(2);
        assertThat(after.recommendations()).filteredOn(r -> r.id().equals(recommendation)).singleElement().satisfies(r -> {
            assertThat(r.status()).isEqualTo("COMPLETED");
            assertThat(r.completedAt()).isNotNull();
            assertThat(r.masteryBefore()).isEqualByComparingTo("0.4000");
            assertThat(r.masteryAfter()).isEqualByComparingTo("0.5200");
        });
        assertThat(service.synchronize(learner).knowledgeStates().getFirst().evidenceCount()).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from adaptive_question_type_mappings where question_type='TRUE_FALSE_NOT_GIVEN'", Integer.class)).isEqualTo(1);
    }

    @Test void aPublishedMappingWithoutEligibleContentReturnsAnHonestConflict() throws Exception {
        publish(event());
        UUID rec = service.currentRecommendation(learner).orElseThrow().id();
        // Force a specific missing published version so tests from another learner cannot be selected.
        UUID mapping = UUID.randomUUID();
        jdbc.update("insert into adaptive_content_mappings(id,component_code,target_type,target_id,title,href) values(?,'reading.main-idea','TEST_VERSION',?,'Missing test','/student/practice')", mapping, UUID.randomUUID());
        jdbc.update("update adaptive_recommendations set content_mapping_id=? where id=?", mapping, rec);
        assertThatThrownBy(() -> service.startRecommendation(rec, learner)).isInstanceOf(ConflictException.class);
        assertThat(service.learnerProfile(learner).recommendations().getFirst().practiceAttemptId()).isNull();
    }

    UUID seedReadingVersion() {
        return seedReadingVersion("[\"MATCHING_HEADINGS\"]");
    }

    UUID seedReadingVersion(String tags) {
        UUID test = UUID.randomUUID(), version = UUID.randomUUID(), section = UUID.randomUUID(), group = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values(?)", learner);
        jdbc.update("insert into public.profiles(id,full_name,email) values(?,'Adaptive learner',?)", learner, learner + "@example.test");
        jdbc.update("insert into public.student_profiles(user_id,student_code) values(?,?)", learner, "AD-" + learner);
        jdbc.update("insert into public.tests(id,title,duration_minutes,status,created_by) values(?,'Matching Headings',15,'PUBLISHED',?)", test, learner);
        jdbc.update("""
                insert into public.test_versions(id,test_id,version_number,version_label,title,duration_minutes,primary_skill,test_type,tags,published_by)
                values(?,?,1,'v1','Matching Headings',15,'READING','SINGLE_SKILL',cast(? as jsonb),?)
                """, version, test, tags, learner);
        jdbc.update("update public.tests set current_published_version_id=? where id=?", version, test);
        jdbc.update("insert into test_version_sections(id,test_version_id,section_key,section_no,title,display_order) values(?,?,'p1',1,'Reading',0)", section, version);
        jdbc.update("insert into test_version_question_groups(id,test_version_id,section_id,group_key,title,type_format,instructions,display_order) values(?,?,?,'g1','Headings','MATCHING_HEADINGS','Choose a heading',0)", group, version, section);
        jdbc.update("insert into test_version_questions(test_version_id,group_id,question_key,question_no,type_format,prompt,correct_answers,display_order) values(?,?,'q1',1,'MATCHING_HEADINGS','Choose heading',jsonb_build_array('i'),0)", version, group);
        return version;
    }

    @Test void refreshDoesNotExposeGradesUntilTheAssignmentAllowsResults() {
        UUID version = seedReadingVersion(), course = UUID.randomUUID(), assignment = UUID.randomUUID();
        UUID test = jdbc.queryForObject("select test_id from test_versions where id=?", UUID.class, version);
        jdbc.update("insert into courses(id,code,name,skill_pair,total_sessions,capacity,starts_on,status) values(?,?,'Adaptive privacy','LISTENING_READING',10,10,current_date,'OPEN')", course, "AD-" + course);
        jdbc.update("insert into test_assignments(id,test_id,test_version_id,course_id,assigned_by,show_result_after_submit) values(?,?,?,?,?,false)", assignment, test, version, course, learner);
        jdbc.update("insert into test_attempts(test_assignment_id,test_version_id,student_id,attempt_no,status,submitted_at) values(?,?,?,1,'GRADED',now())", assignment, version, learner);
        service.synchronize(learner);
        assertThat(jdbc.queryForObject("select count(*) from adaptive_learning_events where learner_id=?", Integer.class, learner)).isZero();
        jdbc.update("update test_assignments set show_result_after_submit=true where id=?", assignment);
        service.synchronize(learner);
        assertThat(jdbc.queryForObject("select count(*) from adaptive_learning_events where learner_id=?", Integer.class, learner)).isZero();
        jdbc.update("insert into enrollments(course_id,student_id,status) values(?,?,'ACTIVE')", course, learner);
        service.synchronize(learner);
        assertThat(jdbc.queryForObject("select count(*) from adaptive_learning_events where learner_id=?", Integer.class, learner)).isEqualTo(1);
    }
}
