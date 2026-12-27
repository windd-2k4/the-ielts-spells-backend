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
@SpringBootTest(properties = {"spring.config.import=", "app.adaptive-learning.enabled=true", "app.adaptive-learning.mastery-version=weighted-average-v1",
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
    @Autowired com.theieltsspells.studentportal.application.StudentPlacementService placementService;
    @Autowired com.theieltsspells.studentportal.application.StudentLearningGapService gapService;
    @Autowired MasteryPolicies masteryPolicies;
    @Autowired com.theieltsspells.testing.application.PracticeBankAccessService practiceBankAccessService;
    @org.springframework.boot.test.mock.mockito.SpyBean AdaptiveEvidenceProjection evidenceProjection;
    UUID learner;

    @Test void unchangedJourneyRefreshUsesDurableProjectionWithoutReplayOrWrites() throws Exception {
        publish(event());
        var auth=jwt().jwt(j->j.subject(learner.toString())).authorities(new SimpleGrantedAuthority("student"));
        String path="/api/v1/student/adaptive-learning/journey/refresh";
        mvc.perform(post(path).with(auth)).andExpect(status().isOk());
        var projected=jdbc.queryForMap("select numeric_policy,states,projected_at from adaptive_rank_projections where learner_id=?",learner);
        var run=jdbc.queryForMap("select * from adaptive_recommendation_runs where learner_id=?",learner);
        var decisions=jdbc.queryForList("select id,updated_at from adaptive_recommendations where learner_id=? order by id",learner);
        var states=jdbc.queryForList("select * from adaptive_learner_knowledge_states where learner_id=? order by component_code",learner);
        org.mockito.Mockito.clearInvocations(evidenceProjection);
        for(int i=0;i<3;i++) mvc.perform(post(path).with(auth)).andExpect(status().isOk());
        org.mockito.Mockito.verify(evidenceProjection,org.mockito.Mockito.never()).replay(learner);
        assertThat(jdbc.queryForMap("select numeric_policy,states,projected_at from adaptive_rank_projections where learner_id=?",learner)).isEqualTo(projected);
        assertThat(jdbc.queryForMap("select * from adaptive_recommendation_runs where learner_id=?",learner)).isEqualTo(run);
        assertThat(jdbc.queryForList("select id,updated_at from adaptive_recommendations where learner_id=? order by id",learner)).isEqualTo(decisions);
        assertThat(jdbc.queryForList("select * from adaptive_learner_knowledge_states where learner_id=? order by component_code",learner)).isEqualTo(states);
        // Content changes require a new selection, but no numerical replay.
        jdbc.update("update adaptive_content_mappings set priority=priority+1 where id=?",MAPPING);
        mvc.perform(post(path).with(auth)).andExpect(status().isOk());
        org.mockito.Mockito.verify(evidenceProjection,org.mockito.Mockito.never()).replay(learner);
        // Effective question mapping changes invalidate the numeric projection.
        jdbc.update("update adaptive_question_type_mappings set component_code=component_code where question_type='MATCHING_HEADINGS'");
        mvc.perform(post(path).with(auth)).andExpect(status().isOk());
        org.mockito.Mockito.verify(evidenceProjection,org.mockito.Mockito.times(1)).replay(learner);
        // A late old-dated event also invalidates the projection; no duplicate evidence.
        publish(event());
        mvc.perform(post(path).with(auth)).andExpect(status().isOk());
        org.mockito.Mockito.verify(evidenceProjection,org.mockito.Mockito.times(2)).replay(learner);
    }

    @Test void classroomEndpointsRestrictTeacherScopeAndAggregateOmissionsSeparately() throws Exception {
        UUID course=seedOverrideCourse(),teacher=UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values(?)",teacher);
        jdbc.update("insert into profiles(id,full_name,email) values(?,'Teacher',?)",teacher,teacher+"@example.test");
        jdbc.update("insert into teacher_profiles(user_id,teacher_code) values(?,?)",teacher,"T-"+teacher);
        jdbc.update("insert into course_teachers(course_id,teacher_id,teaching_role) values(?,?,'TEACHER')",course,teacher);
        publish(new ReadingAttemptGradedEvent(UUID.randomUUID(),learner,UUID.randomUUID(),"READING","Classroom omissions",OffsetDateTime.now(),List.of(
                new ReadingAttemptGradedEvent.QuestionEvidence("a","SENTENCE_COMPLETION",true,false),
                new ReadingAttemptGradedEvent.QuestionEvidence("b","SENTENCE_COMPLETION",false,null)),"PLACEMENT"));
        var auth=jwt().jwt(j->j.subject(teacher.toString())).authorities(new SimpleGrantedAuthority("teacher"));
        String path="/api/v1/admin/courses/"+course+"/adaptive-learning";
        mvc.perform(get(path).with(auth)).andExpect(status().isOk()).andExpect(jsonPath("$.learnerCount").value(1))
                .andExpect(jsonPath("$.commonMistakes[0].presented").value(2)).andExpect(jsonPath("$.commonMistakes[0].unanswered").value(1));
        mvc.perform(get(path+"/learners").with(auth)).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get(path+"/learners/"+learner+"/evidence").with(auth)).andExpect(status().isOk()).andExpect(jsonPath("$.content[0].source").value("PLACEMENT"));
        mvc.perform(get(path+"/learners/"+UUID.randomUUID()).with(auth)).andExpect(status().isForbidden());
        mvc.perform(get(path.replace(course.toString(),UUID.randomUUID().toString())).with(auth)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/adaptive-learning/classrooms").with(auth)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
    }

    @Test void unobservedFormatsUseObservedMinimumInNewPolicyAndKeepOldVersion() {
        var policy=recommendationPolicies.active();
        assertThat(recommendationPolicies.version()).isEqualTo("priority-frequency-v2");
        assertThat(policy.defaultImpact()).isEqualTo(policy.typeImpacts().values().stream().mapToDouble(Double::doubleValue).min().orElseThrow());
        assertThat(policy.defaultImpact()).isEqualTo(.102506);
        assertThat(jdbc.queryForObject("select (parameters->>'defaultImpact')::numeric from adaptive_recommendation_policies where version='priority-frequency-v1'",java.math.BigDecimal.class)).isEqualByComparingTo("1");
    }


    @Test void preliminaryHighMasteryStillGetsPracticeAndBlanksStaySeparate() throws Exception {
        org.springframework.test.util.ReflectionTestUtils.setField(masteryPolicies,"activeVersion","weighted-average-v2");
        try {
            var version=UUID.randomUUID();var now=OffsetDateTime.now();
            publish(new ReadingAttemptGradedEvent(UUID.randomUUID(),learner,version,"READING","Preliminary",now,List.of(
                    new ReadingAttemptGradedEvent.QuestionEvidence("q1","SENTENCE_COMPLETION",true,true),
                    new ReadingAttemptGradedEvent.QuestionEvidence("q2","SENTENCE_COMPLETION",true,true)),"PLACEMENT"));
            var first=service.learnerProfile(learner).knowledgeStates().getFirst();
            assertThat(first.assessmentStatus()).isEqualTo("PROVISIONAL");
            assertThat(first.thresholdReached()).isFalse();
            assertThat(first.masteryProbability()).isGreaterThan(new java.math.BigDecimal(".75"));
            assertThat(service.currentRecommendation(learner)).isPresent();
            publish(new ReadingAttemptGradedEvent(UUID.randomUUID(),learner,version,"READING","Blanks",now.plusSeconds(1),List.of(
                    new ReadingAttemptGradedEvent.QuestionEvidence("q3","SENTENCE_COMPLETION",false,null),
                    new ReadingAttemptGradedEvent.QuestionEvidence("q4","SENTENCE_COMPLETION",false,null),
                    new ReadingAttemptGradedEvent.QuestionEvidence("q5","MULTIPLE_CHOICE",false,null)),"PLACEMENT"));
            var after=service.learnerProfile(learner);
            assertThat(after.knowledgeStates()).containsExactly(first);
            assertThat(after.omissionMetrics()).filteredOn(m->m.componentCode().equals(first.componentCode())).singleElement().satisfies(m->{
                assertThat(m.presentedCount()).isEqualTo(4);assertThat(m.unansweredCount()).isEqualTo(2);
                assertThat(m.unansweredRate()).isEqualByComparingTo(".5");
            });
            assertThat(after.omissionMetrics()).anySatisfy(m->{assertThat(m.presentedCount()).isEqualTo(1);assertThat(m.unansweredRate()).isEqualByComparingTo("1");});
            service.synchronize(learner);service.synchronize(learner);
            assertThat(service.learnerProfile(learner).omissionMetrics()).isEqualTo(after.omissionMetrics());
            publish(new ReadingAttemptGradedEvent(UUID.randomUUID(),learner,version,"READING","Confirm",now.plusSeconds(2),List.of(
                    new ReadingAttemptGradedEvent.QuestionEvidence("q6","SENTENCE_COMPLETION",true,true),
                    new ReadingAttemptGradedEvent.QuestionEvidence("q7","SENTENCE_COMPLETION",true,true),
                    new ReadingAttemptGradedEvent.QuestionEvidence("q8","SENTENCE_COMPLETION",true,true))));
            assertThat(service.learnerProfile(learner).knowledgeStates().getFirst().thresholdReached()).isTrue();
            assertThat(service.currentRecommendation(learner)).isEmpty();
            var fixture=new com.fasterxml.jackson.databind.ObjectMapper().readTree(java.nio.file.Files.readString(java.nio.file.Path.of("scripts/mastery-simulation/config.json")));
            for(String id:List.of("weighted-average-v1","weighted-average-v2"))
                assertThat(masteryPolicies.get(id)).isEqualTo(objectMapper.treeToValue(fixture.path("policies").path(id),com.theieltsspells.adaptivelearning.domain.MasteryKernel.Policy.class));
        } finally {org.springframework.test.util.ReflectionTestUtils.setField(masteryPolicies,"activeVersion","weighted-average-v1");}
    }

    @Test void v2EngineSimulationReplayAndRollbackUseTheSameKernel() throws Exception {
        org.springframework.test.util.ReflectionTestUtils.setField(masteryPolicies,"activeVersion","weighted-average-v2");
        try {
            var answers=List.of(true,false,true,false,true,true);
            var time=OffsetDateTime.now();
            for(int i=0;i<answers.size();i++) {
                publish(new ReadingAttemptGradedEvent(UUID.randomUUID(),learner,UUID.randomUUID(),"READING","v2 placement",
                        time.plusSeconds(i),List.of(new ReadingAttemptGradedEvent.QuestionEvidence("q1","MATCHING_HEADINGS",true,answers.get(i))),"PLACEMENT"));
                if(i==0) assertThat(gapService.get(learner).weakestKnowledge()).filteredOn(k->k.evidenceCount()==1)
                        .allSatisfy(k->assertThat(k.mastery()).isNull());
            }
            var state=service.learnerProfile(learner).knowledgeStates().getFirst();
            var simulation=studio.simulate(new com.theieltsspells.adaptivelearning.application.dto.AdaptiveStudioDtos.SimulationRequest(
                    state.componentCode(),new java.math.BigDecimal("0.5"),0,answers,"weighted-average-v2",
                    java.util.Collections.nCopies(answers.size(),"MATCHING_HEADINGS"),List.of()));
            var last=simulation.steps().getLast();
            assertThat(state.modelVersion()).isEqualTo("weighted-average-v2");
            assertThat(last.mastery()).isEqualByComparingTo(state.masteryProbability());
            assertThat(last.confidence()).isEqualByComparingTo(state.confidence());
            assertThat(service.recalculate(learner,UUID.randomUUID()).knowledgeStates()).isEqualTo(List.of(state));
            service.synchronize(learner);service.synchronize(learner);
            assertThat(service.learnerProfile(learner).knowledgeStates().getFirst().evidenceCount()).isEqualTo(answers.size());
            assertThat(jdbc.queryForObject("select count(*) from adaptive_learning_events where learner_id=? and source='PLACEMENT'",Integer.class,learner)).isEqualTo(answers.size());
            org.springframework.test.util.ReflectionTestUtils.setField(masteryPolicies,"activeVersion","weighted-average-v1");
            var legacy=service.synchronize(learner).knowledgeStates().getFirst();
            assertThat(legacy.modelVersion()).isEqualTo("weighted-average-v1");
            assertThat(legacy.masteryProbability()).isNotEqualByComparingTo(state.masteryProbability());
        } finally {
            org.springframework.test.util.ReflectionTestUtils.setField(masteryPolicies,"activeVersion","weighted-average-v1");
        }
    }

    @BeforeEach void setUp() {
        learner=UUID.randomUUID(); seedReadingVersion();
        var accessCode = practiceBankAccessService.create(
                new com.theieltsspells.testing.application.dto.PracticeBankAccessDtos.CreateCodeRequest(
                        "Adaptive integration", "INTERNAL", null, 1), learner);
        practiceBankAccessService.redeem(accessCode.code(), learner);
        UUID open=seedReadingVersion("[\"SENTENCE_COMPLETION\"]");
        jdbc.update("update test_version_questions set type_format='SENTENCE_COMPLETION',correct_answers='[\"word\"]' where test_version_id=?",open);
        jdbc.update("update test_version_question_groups set type_format='SENTENCE_COMPLETION' where test_version_id=?",open);
    }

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

    @Test void placementSourceSurvivesRefreshWithoutDuplicatingEvidence() throws Exception {
        var base = event();
        var placementEvent = new ReadingAttemptGradedEvent(base.attemptId(), base.learnerId(),
                base.testVersionId(), base.skill(), base.title(), base.submittedAt(), base.evidence(), "PLACEMENT");
        publish(placementEvent);
        service.synchronize(learner);
        service.synchronize(learner);
        assertThat(jdbc.queryForObject("select source from adaptive_learning_events where source_event_id=?",
                String.class, base.attemptId())).isEqualTo("PLACEMENT");
        assertThat(jdbc.queryForObject("select count(*) from adaptive_learning_events where source_event_id=?",
                Integer.class, base.attemptId())).isEqualTo(1);
        assertThat(service.learnerProfile(learner).knowledgeStates().getFirst().evidenceCount()).isEqualTo(2);
    }

    @Test void historicalEventPayloadWithoutSourceDefaultsToPractice() throws Exception {
        var original = event();
        var legacy = objectMapper.valueToTree(original);
        ((com.fasterxml.jackson.databind.node.ObjectNode) legacy).remove("source");
        var restored = objectMapper.treeToValue(legacy, ReadingAttemptGradedEvent.class);
        assertThat(restored.source()).isEqualTo("PRACTICE");
    }

    @Test void placementRejectsAnotherLearnersAttemptAndWrongVersion() {
        UUID version = seedReadingVersion(), attempt = UUID.randomUUID(), placementId = UUID.randomUUID();
        jdbc.update("""
                insert into public.test_attempts(id,test_version_id,student_id,attempt_no,status,attempt_origin)
                values(?,?,?,1,'IN_PROGRESS','SELF_PRACTICE')
                """, attempt, version, learner);
        jdbc.update("insert into public.student_placement_tests(id,student_id) values(?,?)", placementId, learner);
        assertThatThrownBy(() -> placementService.link(placementId, learner, "reading", attempt))
                .isInstanceOf(ConflictException.class).hasMessageContaining("không thuộc phần thi");

        UUID stranger = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values(?)", stranger);
        jdbc.update("insert into public.profiles(id,full_name,email) values(?,'Other learner',?)",
                stranger, stranger + "@example.test");
        jdbc.update("insert into public.student_profiles(user_id,student_code) values(?,?)", stranger,
                "AD-" + stranger);
        UUID strangerAttempt = UUID.randomUUID();
        jdbc.update("""
                insert into public.test_attempts(id,test_version_id,student_id,attempt_no,status,attempt_origin)
                values(?,?,?,1,'IN_PROGRESS','SELF_PRACTICE')
                """, strangerAttempt, version, stranger);
        assertThatThrownBy(() -> placementService.link(placementId, learner, "reading", strangerAttempt))
                .isInstanceOf(com.theieltsspells.shared.application.ResourceNotFoundException.class);

        UUID course = UUID.randomUUID(), assignment = UUID.randomUUID(), assignedAttempt = UUID.randomUUID();
        UUID test = jdbc.queryForObject("select test_id from public.test_versions where id=?", UUID.class, version);
        jdbc.update("""
                insert into public.courses(id,code,name,skill_pair,total_sessions,capacity,starts_on,status)
                values(?,?,'Assignment course','LISTENING_READING',10,10,current_date,'OPEN')
                """, course, "PLC-" + course);
        jdbc.update("""
                insert into public.test_assignments(id,test_id,test_version_id,course_id,assigned_by)
                values(?,?,?,?,?)
                """, assignment, test, version, course, learner);
        jdbc.update("""
                insert into public.test_attempts(id,test_assignment_id,test_version_id,student_id,attempt_no,status)
                values(?,?,?,?,1,'IN_PROGRESS')
                """, assignedAttempt, assignment, version, learner);
        assertThatThrownBy(() -> placementService.link(placementId, learner, "reading", assignedAttempt))
                .isInstanceOf(com.theieltsspells.shared.application.ResourceNotFoundException.class);
    }

    @Test void completingAnAlreadyCompletedPlacementTwicePreservesStoredResult() {
        seedReadingVersion();
        UUID placementId = UUID.randomUUID();
        jdbc.update("""
                insert into public.student_placement_tests(id,student_id,status,estimated_reading_band,
                  estimated_overall_band,completed_at)
                values(?,?,'COMPLETED',6.5,6.0,now())
                """, placementId, learner);
        var first = placementService.complete(placementId, learner, null);
        var second = placementService.complete(placementId, learner,
                objectMapper.createObjectNode().put("estimatedReadingBand", 9));
        assertThat(second).isEqualTo(first);
        assertThat(jdbc.queryForObject("select count(*) from public.student_placement_tests where id=?",
                Integer.class, placementId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select estimated_reading_band from public.student_placement_tests where id=?",
                java.math.BigDecimal.class, placementId)).isEqualByComparingTo("6.5");
    }

    @Test void gapUsesOnlyBackendVerifiedSnapshotAndExistingPortalGoal() {
        UUID version = seedReadingVersion(), attempt = UUID.randomUUID(), placementId = UUID.randomUUID();
        jdbc.update("""
                insert into public.test_attempts(id,test_version_id,student_id,attempt_no,status,attempt_origin)
                values(?,?,?,1,'IN_PROGRESS','SELF_PRACTICE')
                """, attempt,version,learner);
        jdbc.update("insert into public.student_placement_tests(id,student_id,reading_attempt_id) values(?,?,?)",
                placementId,learner,attempt);
        var initial = gapService.get(learner);
        assertThat(initial.bandStatus()).isEqualTo("UNVERIFIED");
        assertThat(initial.readingBand()).isNull();
        assertThat(initial.gap()).isNull();
        assertThat(initial.weakestKnowledge()).isNotEmpty().allSatisfy(k -> {
            assertThat(k.status()).isEqualTo("UNASSESSED");
            assertThat(k.mastery()).isNull();
        });
        jdbc.update("update public.student_profiles set target_reading_band=7.5,planned_exam_date=null where user_id=?",learner);
        jdbc.update("""
                insert into public.verified_placement_reading(placement_id,student_id,attempt_id,reading_band,verified_at)
                values(?,?,?,6.5,now())
                """,placementId,learner,attempt);
        jdbc.update("update public.student_placement_tests set estimated_reading_band=9,reading_attempt_id=null,status='COMPLETED' where id=?",placementId);
        var verified = gapService.get(learner);
        assertThat(verified.readingBand()).isEqualByComparingTo("6.5");
        assertThat(verified.gap()).isEqualByComparingTo("1.0");
        assertThat(verified.targetType()).isEqualTo("READING");
        assertThat(verified.daysRemaining()).isNull();
        jdbc.update("update public.student_profiles set target_reading_band=null where user_id=?",learner);
        assertThat(gapService.get(learner).gap()).isNull();
        assertThat(jdbc.queryForObject("select has_table_privilege('authenticated','public.verified_placement_reading','UPDATE')",Boolean.class)).isFalse();
    }

    @Test void interventionAndRecalculationPersistHistoryAndDoNotCountEvidenceTwice() throws Exception {
        publish(event());
        UUID actor = UUID.randomUUID();
        var original = service.currentRecommendation(learner).orElseThrow();
        service.acceptRecommendation(original.id(), learner);
        var manual = service.intervene(learner, new AdaptiveInterventionRequest(MAPPING, "Tập trung tìm ý chính trước khi chọn tiêu đề.",seedOverrideCourse(),OffsetDateTime.now().plusDays(1)), actor);
        assertThat(manual.recommendations()).filteredOn(r -> r.status().equals("ACTIVE")).singleElement()
                .satisfies(r -> { assertThat(r.decisionSource()).isEqualTo("MANUAL"); assertThat(r.reasonDetails().teacherReason()).contains("Tập trung"); });
        assertThat(jdbc.queryForObject("select count(*) from adaptive_recommendations where learner_id=? and created_by=? and decision_source='MANUAL'", Integer.class, learner, actor)).isEqualTo(1);
        var recalculated = service.recalculate(learner, actor);
        assertThat(recalculated.knowledgeStates().getFirst().evidenceCount()).isEqualTo(2);
        assertThat(recalculated.knowledgeStates().getFirst().masteryProbability()).isEqualByComparingTo("0.4800");
        assertThat(recalculated.recommendations()).hasSize(2);
        assertThat(recalculated.recommendations()).filteredOn(r -> r.status().equals("ACTIVE")).singleElement()
                .satisfies(r -> assertThat(r.decisionSource()).isEqualTo("MANUAL"));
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
                    .contentType("application/json").content(objectMapper.writeValueAsString(java.util.Map.of("contentMappingId",MAPPING,"reason","Review","courseId",UUID.randomUUID(),"lockedUntil",OffsetDateTime.now().plusDays(1).toString()))))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(post(path + "/interventions").with(jwt().authorities(new SimpleGrantedAuthority("admin")))
                .contentType("application/json").content("{\"contentMappingId\":\"" + MAPPING + "\",\"reason\":\" \"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(path + "/recalculate").with(jwt().jwt(j -> j.subject(UUID.randomUUID().toString())).authorities(new SimpleGrantedAuthority("admin"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.knowledgeStates[0].evidenceCount").value(2));
        assertThatThrownBy(() -> service.intervene(learner, new AdaptiveInterventionRequest(UUID.randomUUID(), "Review",seedOverrideCourse(),OffsetDateTime.now().plusDays(1)), UUID.randomUUID()))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.recalculate(UUID.randomUUID(), UUID.randomUUID())).isInstanceOf(ConflictException.class);
    }

    @Test void historicalGradesStartPracticeAndCompletionCloseTheLearningLoop() throws Exception {
        UUID version = seedReadingVersion();
        jdbc.update("insert into test_version_questions(test_version_id,group_id,question_key,question_no,type_format,prompt,correct_answers,display_order) select test_version_id,group_id,'q2',2,type_format,prompt,correct_answers,1 from test_version_questions where test_version_id=?",version);
        UUID historical = UUID.randomUUID();
        jdbc.update("""
                insert into public.test_attempts(id,test_version_id,student_id,attempt_no,status,attempt_origin,started_at,submitted_at)
                values(?,?,?,1,'GRADED','SELF_PRACTICE',now()-interval '20 minutes',now()-interval '15 minutes')
                """, historical, version, learner);
        jdbc.update("""
                insert into public.test_attempt_responses(attempt_id,question_key,question_type,answer,is_correct)
                values(?,'q1','MATCHING_HEADINGS','{"value":"ii"}',false)
                """, historical);
        jdbc.update("insert into test_attempt_responses(attempt_id,question_key,question_type,answer,is_correct) values(?,'q2','MATCHING_HEADINGS','{\"value\":\"ii\"}',false)",historical);
        var studentAuth = jwt().jwt(j -> j.subject(learner.toString())).authorities(new SimpleGrantedAuthority("student"));
        var initial = objectMapper.readValue(mvc.perform(post("/api/v1/student/adaptive-learning/refresh").with(studentAuth))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),
                com.theieltsspells.adaptivelearning.application.dto.AdaptiveLearnerProfileResponse.class);
        assertThat(initial.knowledgeStates()).singleElement().satisfies(s -> {
            assertThat(s.evidenceCount()).isEqualTo(2);
            assertThat(s.masteryProbability()).isEqualByComparingTo("0.3200");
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
        assertThat(after.knowledgeStates().getFirst().evidenceCount()).isEqualTo(3);
        assertThat(after.recommendations()).filteredOn(r -> r.id().equals(recommendation)).singleElement().satisfies(r -> {
            assertThat(r.status()).isEqualTo("COMPLETED");
            assertThat(r.completedAt()).isNotNull();
            assertThat(r.masteryBefore()).isLessThan(new java.math.BigDecimal("0.32"));
            assertThat(r.masteryAfter()).isNull();
        });
        assertThat(service.synchronize(learner).knowledgeStates().getFirst().evidenceCount()).isEqualTo(3);
        assertThat(jdbc.queryForObject("select count(*) from adaptive_question_type_mappings where question_type='TRUE_FALSE_NOT_GIVEN'", Integer.class)).isEqualTo(1);
        org.springframework.test.util.ReflectionTestUtils.setField(masteryPolicies,"activeVersion","weighted-average-v2");
        try {
            service.recalculate(learner,UUID.randomUUID());
            assertThat(jdbc.queryForObject("select mastery_after from adaptive_recommendations where id=?",java.math.BigDecimal.class,recommendation))
                    .isNull();
            assertThat(jdbc.queryForObject("select model_version from adaptive_recommendations where id=?",String.class,recommendation))
                    .isEqualTo("weighted-average-v2");
            // Simulate a v1 practice still pending when the configured policy switches.
            jdbc.update("update adaptive_recommendations set completed_at=null,status='ACCEPTED',mastery_after=null,model_version='weighted-average-v1' where id=?",recommendation);
            service.recalculate(learner,UUID.randomUUID());
            assertThat(jdbc.queryForObject("select status from adaptive_recommendations where id=?",String.class,recommendation))
                    .isEqualTo("COMPLETED");
            assertThat(jdbc.queryForObject("select mastery_after from adaptive_recommendations where id=?",java.math.BigDecimal.class,recommendation))
                    .isNull();
        } finally {
            org.springframework.test.util.ReflectionTestUtils.setField(masteryPolicies,"activeVersion","weighted-average-v1");
        }
    }

    @Test void aPublishedMappingWithoutEligibleContentReturnsAnHonestConflict() throws Exception {
        publish(event());
        UUID rec = service.currentRecommendation(learner).orElseThrow().id();
        // Force a specific missing published version so tests from another learner cannot be selected.
        UUID mapping = UUID.randomUUID();
        jdbc.update("insert into adaptive_content_mappings(id,component_code,target_type,target_id,title,href) values(?,'reading.main-idea','TEST_VERSION',?,'Missing test',?)", mapping, UUID.randomUUID(),"/student/practice?qa="+mapping);
        jdbc.update("update adaptive_recommendations set content_mapping_id=?,practice_plan=null where id=?", mapping, rec);
        assertThatThrownBy(() -> service.startRecommendation(rec, learner)).isInstanceOf(ConflictException.class);
        assertThat(service.learnerProfile(learner).recommendations().getFirst().practiceAttemptId()).isNull();
    }

    @Autowired com.theieltsspells.testing.PlacementAttemptAccess placementAttempts;
    @Autowired com.theieltsspells.studentportal.application.StudentPortalService portal;
    @Autowired com.theieltsspells.reporting.application.StudentLearningInsightsService insights;
    @Autowired AdaptiveRecommendationEngine engine;
    @Autowired RecommendationPolicies recommendationPolicies;

    @Test void priorityUsesImpactThenFallsBackAndReportsExhaustedContent() throws Exception {
        String previousPolicyVersion=recommendationPolicies.version();
        String open=jdbc.queryForObject("select component_code from adaptive_question_type_mappings where question_type='SENTENCE_COMPLETION'",String.class);
        var policy=objectMapper.valueToTree(recommendationPolicies.active());
        ((com.fasterxml.jackson.databind.node.ObjectNode)policy).set("typeImpacts",objectMapper.createObjectNode().put("MATCHING_HEADINGS",.1).put("SENTENCE_COMPLETION",2));
        String version="priority-test-"+UUID.randomUUID();
        jdbc.update("insert into adaptive_recommendation_policies(version,parameters) values(?,cast(? as jsonb))",version,policy.toString());
        org.springframework.test.util.ReflectionTestUtils.setField(recommendationPolicies,"version",version);
        var disabled=new java.util.ArrayList<UUID>();
        try {
            var answers=new java.util.ArrayList<ReadingAttemptGradedEvent.QuestionEvidence>();
            for(int i=0;i<5;i++) {
                answers.add(new ReadingAttemptGradedEvent.QuestionEvidence("h"+i,"MATCHING_HEADINGS",true,false));
                answers.add(new ReadingAttemptGradedEvent.QuestionEvidence("s"+i,"SENTENCE_COMPLETION",true,i%2==0));
            }
            publish(new ReadingAttemptGradedEvent(UUID.randomUUID(),learner,UUID.randomUUID(),"READING","Impact",OffsetDateTime.now(),answers));
            var recommendation=service.currentRecommendation(learner).orElseThrow();
            assertThat(recommendation.componentCode()).isEqualTo(open);
            assertThat(recommendation.reasonDetails().impactWeight()).isEqualTo(2);
            for(String code:List.of(open,"reading.main-idea")) {
                disabled.addAll(jdbc.queryForList("select id from adaptive_content_mappings where component_code=? and active",UUID.class,code));
                jdbc.update("update adaptive_content_mappings set active=false where component_code=?",code);
                service.synchronize(learner);
                if(code.equals(open)) {
                    var fallback=service.currentRecommendation(learner).orElseThrow();
                    assertThat(fallback.componentCode()).isEqualTo("reading.main-idea");
                    assertThat(fallback.reasonDetails().skippedContent()).anySatisfy(k->assertThat(k.componentCode()).isEqualTo(open));
                }
            }
            assertThat(service.currentRecommendation(learner)).isEmpty();
            assertThat(engine.selection(learner).status()).isEqualTo("NO_CONTENT");
            assertThat(engine.selection(learner).skippedContent()).hasSizeGreaterThanOrEqualTo(2);
        } finally {
            for(UUID id:disabled) jdbc.update("update adaptive_content_mappings set active=true where id=?",id);
            org.springframework.test.util.ReflectionTestUtils.setField(recommendationPolicies,"version",previousPolicyVersion);
        }
    }

    @Test void teacherOverrideIsCourseScopedLockedAuditedAndCancellable() throws Exception {
        publish(event());
        UUID course=seedOverrideCourse(),teacher=UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values(?)",teacher);
        jdbc.update("insert into profiles(id,full_name,email) values(?,'Teacher',?)",teacher,teacher+"@example.test");
        jdbc.update("insert into teacher_profiles(user_id,teacher_code) values(?,?)",teacher,"T-"+teacher);
        jdbc.update("insert into course_teachers(course_id,teacher_id,teaching_role) values(?,?,'TEACHER')",course,teacher);
        String base="/api/v1/admin/courses/"+course+"/adaptive-learning/learners/"+learner+"/overrides";
        var auth=jwt().jwt(j->j.subject(teacher.toString())).authorities(new SimpleGrantedAuthority("teacher"));
        String body=objectMapper.writeValueAsString(java.util.Map.of("contentMappingId",MAPPING,"reason","Teacher plan","lockedUntil",OffsetDateTime.now().plusDays(1).toString()));
        mvc.perform(post(base).with(jwt().jwt(j->j.subject(UUID.randomUUID().toString())).authorities(new SimpleGrantedAuthority("teacher"))).contentType("application/json").content(body)).andExpect(status().isForbidden());
        String overlong=objectMapper.writeValueAsString(java.util.Map.of("contentMappingId",MAPPING,"reason","Too long","lockedUntil",OffsetDateTime.now().plusDays(31).toString()));
        mvc.perform(post(base).with(auth).contentType("application/json").content(overlong)).andExpect(status().isConflict());
        String maximum=objectMapper.writeValueAsString(java.util.Map.of("contentMappingId",MAPPING,"reason","At maximum","lockedUntil",OffsetDateTime.now().plusDays(30).toString()));
        org.springframework.test.util.ReflectionTestUtils.setField(engine,"overrideMaxDays",1);
        mvc.perform(post(base).with(auth).contentType("application/json").content(maximum)).andExpect(status().isConflict());
        org.springframework.test.util.ReflectionTestUtils.setField(engine,"overrideMaxDays",30);
        var created=mvc.perform(post(base).with(auth).contentType("application/json").content(maximum)).andExpect(status().isOk()).andReturn();
        UUID override=UUID.fromString(objectMapper.readTree(created.getResponse().getContentAsString()).path("id").asText());
        UUID manual=service.currentRecommendation(learner).orElseThrow().id();
        publish(event());
        assertThat(service.learnerProfile(learner).knowledgeStates().getFirst().evidenceCount()).isEqualTo(4);
        assertThat(service.currentRecommendation(learner).orElseThrow().evidenceCount()).isEqualTo(2);
        assertThat(service.currentRecommendation(learner).orElseThrow().reasonDetails().evidenceCount()).isEqualTo(2);
        service.recalculate(learner,teacher); service.synchronize(learner);
        assertThat(service.currentRecommendation(learner).orElseThrow().id()).isEqualTo(manual);
        assertThat(engine.selection(learner).status()).isEqualTo("LOCKED");
        mvc.perform(get(base).with(auth)).andExpect(status().isOk()).andExpect(jsonPath("$[0].created_by").value(teacher.toString()));
        mvc.perform(post(base+"/"+override+"/cancel").with(auth).contentType("application/json").content("{\"reason\":\" \"}")).andExpect(status().isBadRequest());
        mvc.perform(post(base+"/"+override+"/cancel").with(auth).contentType("application/json").content("{\"reason\":\"Change teaching plan\"}")).andExpect(status().isOk());
        assertThat(service.currentRecommendation(learner).orElseThrow().id()).isNotEqualTo(manual);
        assertThat(jdbc.queryForObject("select count(*) from adaptive_model_audit where object_type='OVERRIDE' and object_key=?",Integer.class,override.toString())).isEqualTo(2);
        UUID expired=engine.override(learner,MAPPING,course,teacher,"Temporary plan",OffsetDateTime.now().plusDays(1));
        UUID expiring=service.currentRecommendation(learner).orElseThrow().id();
        jdbc.update("update adaptive_recommendation_overrides set created_at=now()-interval '2 days',locked_until=now()-interval '1 day' where id=?",expired);
        mvc.perform(post("/api/v1/student/adaptive-learning/journey/refresh").with(jwt().jwt(j->j.subject(learner.toString())).authorities(new SimpleGrantedAuthority("student"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.profile.selection.status").value("READY"))
                .andExpect(jsonPath("$.priorities[0].policyVersion").exists()).andExpect(jsonPath("$.weeklyProgress.timeZone").value("Asia/Ho_Chi_Minh"));
        assertThat(engine.selection(learner).status()).isEqualTo("READY");
        assertThat(service.currentRecommendation(learner).orElseThrow().id()).isNotEqualTo(expiring);
        try {
            org.springframework.test.util.ReflectionTestUtils.setField(engine,"enabled",false);
            assertThatThrownBy(()->engine.override(learner,MAPPING,course,teacher,"Disabled",OffsetDateTime.now().plusDays(1))).isInstanceOf(ConflictException.class);
            engine.refresh(learner,UUID.randomUUID(),"AUTOMATIC",null);
            assertThat(engine.selection(learner).status()).isEqualTo("DISABLED");
        } finally { org.springframework.test.util.ReflectionTestUtils.setField(engine,"enabled",true); }
        // Enrolled learner in an unrelated course is not in this teacher's scope.
        UUID other=seedOverrideCourse();
        mvc.perform(get(base.replace(course.toString(),other.toString())).with(auth)).andExpect(status().isForbidden());
    }

    @Test void microPracticeDeliversAndGradesOnlyItsPinnedGroup() throws Exception {
        UUID version=seedReadingVersion(),section=jdbc.queryForObject("select id from test_version_sections where test_version_id=?",UUID.class,version),group=UUID.randomUUID(),mapping=UUID.randomUUID();
        jdbc.update("update test_version_sections set content_html='<p>Published passage context remains available.</p>' where test_version_id=?",version);
        jdbc.update("insert into test_version_question_groups(id,test_version_id,section_id,group_key,title,type_format,instructions,display_order) values(?,?,?,'g-other','Other','SENTENCE_COMPLETION','Fill',1)",group,version,section);
        jdbc.update("insert into test_version_questions(test_version_id,group_id,question_key,question_no,type_format,prompt,correct_answers,display_order) values(?,?,'outside',99,'SENTENCE_COMPLETION','Other','[\"word\"]',1)",version,group);
        jdbc.update("insert into adaptive_content_mappings(id,component_code,target_type,target_id,title,href,priority) values(?,'reading.main-idea','TEST_VERSION',?,'Micro group',?,9999)",mapping,version,"/student/practice?test="+version);
        try {
            publish(event());
            var rec=service.currentRecommendation(learner).orElseThrow();
            var start=service.startRecommendation(rec.id(),learner);
            assertThat(service.startRecommendation(rec.id(),learner).attemptId()).isEqualTo(start.attemptId());
            assertThatThrownBy(()->placementAttempts.requireOwned(start.attemptId(),learner,version,"READING")).isInstanceOf(com.theieltsspells.shared.application.ResourceNotFoundException.class);
            var auth=jwt().jwt(j->j.subject(learner.toString())).authorities(new SimpleGrantedAuthority("student"));
            String path="/api/v1/student/reading/attempts/"+start.attemptId();
            mvc.perform(get(path).with(auth)).andExpect(status().isOk()).andExpect(jsonPath("$.sections[0].contentHtml").value("<p>Published passage context remains available.</p>")).andExpect(jsonPath("$.sections[0].questionGroups.length()").value(1)).andExpect(jsonPath("$.sections[0].questionGroups[0].questions.length()").value(1));
            mvc.perform(put(path+"/responses").with(auth).contentType("application/json").content("{\"responses\":[{\"questionKey\":\"outside\",\"answer\":{\"value\":\"word\"},\"clientRevision\":1}]}" )).andExpect(status().is4xxClientError());
            assertThat(service.learnerProfile(learner).recommendations()).filteredOn(r->r.id().equals(rec.id())).singleElement().satisfies(r->assertThat(r.completedAt()).isNull());
            mvc.perform(put(path+"/responses").with(auth).contentType("application/json").content("{\"responses\":[{\"questionKey\":\"q1\",\"answer\":{\"value\":\"i\"},\"clientRevision\":1}]}" )).andExpect(status().isOk());
            mvc.perform(post(path+"/submit").with(auth)).andExpect(status().isOk()).andExpect(jsonPath("$.questions.length()").value(1)).andExpect(jsonPath("$.unansweredCount").value(0));
            service.synchronize(learner);
            assertThat(service.learnerProfile(learner).recommendations()).filteredOn(r->r.id().equals(rec.id())).singleElement().satisfies(r->assertThat(r.status()).isEqualTo("COMPLETED"));
            assertThat(portal.attemptHistory(learner)).filteredOn(r->r.attemptId().equals(start.attemptId())).singleElement().satisfies(r->{
                assertThat(r.totalQuestions()).isEqualTo(1); assertThat(r.maxScore()).isEqualByComparingTo("1");
            });
            var detail=insights.getAttemptDetail(learner,start.attemptId());
            assertThat(detail.questions()).hasSize(1);assertThat(detail.unansweredCount()).isZero();
            assertThat(detail.allowedDurationSeconds()).isEqualTo(180);
            assertThat(insights.get(learner).summary().averageScorePercent()).isEqualTo(100);
        } finally { jdbc.update("update adaptive_content_mappings set active=false where id=?",mapping); }
    }

    @Test void concurrentRefreshKeepsOneActiveAndOneEvidenceEvent() throws Exception {
        publish(event());
        UUID id=service.currentRecommendation(learner).orElseThrow().id();
        jdbc.update("update adaptive_recommendations set status='SUPERSEDED' where id=?",id);
        var tasks=new java.util.ArrayList<java.util.concurrent.CompletableFuture<Void>>();
        for(int i=0;i<6;i++) tasks.add(java.util.concurrent.CompletableFuture.runAsync(()->service.synchronize(learner)));
        java.util.concurrent.CompletableFuture.allOf(tasks.toArray(java.util.concurrent.CompletableFuture[]::new)).get(60,java.util.concurrent.TimeUnit.SECONDS);
        assertThat(jdbc.queryForObject("select count(*) from adaptive_recommendations where learner_id=? and status='ACTIVE'",Integer.class,learner)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from adaptive_learning_events where learner_id=?",Integer.class,learner)).isEqualTo(1);
        UUID created=service.currentRecommendation(learner).orElseThrow().id();
        assertThat(created).isNotEqualTo(id);
        service.synchronize(learner);service.synchronize(learner);
        assertThat(service.currentRecommendation(learner).orElseThrow().id()).isEqualTo(created);
        assertThat(jdbc.queryForObject("select count(*) from adaptive_recommendations where learner_id=?",Integer.class,learner)).isEqualTo(2);
    }

    UUID seedOverrideCourse() {
        UUID course=UUID.randomUUID();
        jdbc.update("insert into courses(id,code,name,skill_pair,total_sessions,capacity,starts_on,status) values(?,?,'Override scope','LISTENING_READING',10,10,current_date,'OPEN')",course,"O-"+course);
        jdbc.update("insert into enrollments(course_id,student_id,status) values(?,?,'ACTIVE')",course,learner);
        return course;
    }

    UUID seedReadingVersion() {
        return seedReadingVersion("[\"MATCHING_HEADINGS\"]");
    }

    UUID seedReadingVersion(String tags) {
        UUID test = UUID.randomUUID(), version = UUID.randomUUID(), section = UUID.randomUUID(), group = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values(?) on conflict do nothing", learner);
        jdbc.update("insert into public.profiles(id,full_name,email) values(?,'Adaptive learner',?) on conflict do nothing", learner, learner + "@example.test");
        jdbc.update("insert into public.student_profiles(user_id,student_code) values(?,?) on conflict do nothing", learner, "AD-" + learner);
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
