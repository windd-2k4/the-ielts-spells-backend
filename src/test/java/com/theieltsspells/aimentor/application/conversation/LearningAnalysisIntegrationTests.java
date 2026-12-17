package com.theieltsspells.aimentor.application.conversation;

import com.theieltsspells.reporting.TutorLearningAnalysis;
import com.theieltsspells.shared.application.TutorLearningContext.*;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import org.springframework.beans.factory.annotation.Autowired;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static com.theieltsspells.aimentor.application.conversation.ConversationTypes.*;

class LearningAnalysisIntegrationTests extends LearningContextIntegrationTests {
    @Autowired TutorLearningAnalysis analysis;
    Ref analysisRef(String range) { return new Ref(Type.LEARNING_ANALYSIS,null,range,null); }
    TutorLearningAnalysis.Analysis report() {
        var end=LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(1);
        return analysis.analyze(a,end.minusDays(30),end);
    }
    @Test void analysisCountsUnknownSeparatelyAndUsesWeightedQuestionAccuracy() {
        var f=reading("READING");var l=reading("LISTENING");
        jdbc.update("update test_attempt_responses set is_correct=true where attempt_id=?",l.attempt());
        var r=report();assertThat(r.attemptCount()).isEqualTo(2);
        var reading=r.skills().stream().filter(s->s.skill().equals("READING")).findFirst().orElseThrow();
        assertThat(reading.accuracy().percent()).isEqualByComparingTo("0");
        assertThat(reading.accuracy().incorrect()).isEqualTo(1);assertThat(reading.accuracy().unknown()).isEqualTo(1);
        assertThat(r.skills().stream().filter(s->s.skill().equals("LISTENING")).findFirst().orElseThrow().accuracy().percent()).isEqualByComparingTo("100");
        assertThat(r.questionTypes()).hasSize(2);assertThat(r.completions().stream().mapToInt(TutorLearningAnalysis.Day::attempts).sum()).isEqualTo(2);
        assertThat(r.sources()).allMatch(s->s.href().endsWith("/result"));
    }
    @Test void analysisNoDataIsNotZeroAndMissingSrsIsNotZeroDue() {
        var r=report();assertThat(r.attemptCount()).isZero();assertThat(r.skills()).allMatch(s->s.accuracy().percent()==null);
        assertThat(r.vocabulary().due()).isNull();assertThat(r.goals().overall()).isNull();assertThat(r.assessments()).isEmpty();assertThat(r.recordedTime().seconds()).isNull();
        var f=reading("READING");jdbc.update("update test_attempt_responses set is_correct=null where attempt_id=?",f.attempt());
        var unknown=report().skills().getFirst().accuracy();assertThat(unknown.percent()).isNull();assertThat(unknown.unknown()).isEqualTo(2);
    }
    @Test void analysisOwnerRoleAndRangeCannotBeForged() throws Exception {
        reading("READING");
        assertThatThrownBy(()->contexts.resolve(b,new Ref(Type.LEARNING_ANALYSIS,a,"DAYS_30",null))).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(()->contexts.resolve(a,analysisRef("DAYS_365"))).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(()->contexts.resolve(a,new Ref(Type.LEARNING_ANALYSIS,a,"DAYS_30",UUID.randomUUID()))).isInstanceOf(ResourceNotFoundException.class);
        var own=contexts.resolve(b,analysisRef("DAYS_30"));assertThat(own.reference().resourceId()).isEqualTo(b);assertThat(own.data().toString()).contains("attemptCount=0");
        mvc.perform(post(BASE+"/tutor/contexts/resolve").with(actor(a,"teacher")).contentType("application/json").content(json.writeValueAsString(analysisRef("DAYS_30")))).andExpect(status().isForbidden());
        mvc.perform(post(BASE+"/tutor/contexts/resolve").with(actor(a,"student")).contentType("application/json").content("{\"type\":\"LEARNING_ANALYSIS\",\"questionKey\":\"DAYS_30\",\"studentId\":\""+b+"\",\"attemptCount\":999}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.analysis.attemptCount").value(1));
    }
    @Test void analysisDateWindowUsesBusinessDayAndRejectsUnsubmittedStatuses() {
        var f=reading("READING");var end=LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(1);var start=end.minusDays(30);
        jdbc.update("update test_attempts set submitted_at=? where id=?",start.atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toOffsetDateTime(),f.attempt());
        assertThat(report().attemptCount()).isEqualTo(1);
        jdbc.update("update test_attempts set submitted_at=submitted_at-interval '1 microsecond' where id=?",f.attempt());assertThat(report().attemptCount()).isZero();
        jdbc.update("update test_attempts set submitted_at=? where id=?",end.atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toOffsetDateTime(),f.attempt());assertThat(report().attemptCount()).isZero();
        jdbc.update("update test_attempts set status='IN_PROGRESS',submitted_at=now() where id=?",f.attempt());assertThat(report().attemptCount()).isZero();
    }
    @Test void analysisReleaseEnrollmentArchiveAndPublicationAreRequired() {
        var f=reading("READING");UUID course=UUID.randomUUID(),assignment=UUID.randomUUID();
        jdbc.update("insert into courses(id,code,name,skill_pair,total_sessions,capacity,starts_on,status) values (?,?,'Analysis QA','LISTENING_READING',10,10,current_date,'OPEN')",course,"ANA-"+course);
        jdbc.update("insert into test_assignments(id,test_id,test_version_id,course_id,assigned_by,show_result_after_submit) values (?,?,?,?,?,true)",assignment,f.test(),f.version(),course,a);
        jdbc.update("update test_attempts set test_assignment_id=?,attempt_origin='ASSIGNMENT' where id=?",assignment,f.attempt());assertThat(report().attemptCount()).isZero();
        jdbc.update("insert into enrollments(course_id,student_id,status) values (?,?,'ACTIVE')",course,a);assertThat(report().attemptCount()).isEqualTo(1);
        assertThat(report().courses()).hasSize(1);assertThat(report().courses().getFirst().skillPair()).isEqualTo("LISTENING_READING");
        jdbc.update("update test_assignments set show_result_after_submit=false where id=?",assignment);assertThat(report().attemptCount()).isZero();
        jdbc.update("update test_assignments set show_result_after_submit=true,archived_at=now() where id=?",assignment);assertThat(report().attemptCount()).isZero();
        jdbc.update("update test_assignments set archived_at=null where id=?",assignment);jdbc.update("update tests set status='DRAFT' where id=?",f.test());assertThat(report().attemptCount()).isZero();
    }
    @Test void analysisActiveOtherVersionOfRootTestRemovesHistoricalMetrics() {
        var f=reading("READING");assertThat(report().attemptCount()).isEqualTo(1);UUID v=UUID.randomUUID();
        jdbc.update("insert into test_versions(id,test_id,version_number,version_label,title,duration_minutes,primary_skill,test_type,published_by) values (?,?,2,'v2','Later',60,'READING','SINGLE_SKILL',?)",v,f.test(),a);
        jdbc.update("insert into test_attempts(id,test_version_id,student_id,attempt_no,status,attempt_origin) values (?,?,?,2,'IN_PROGRESS','SELF_PRACTICE')",UUID.randomUUID(),v,a);
        assertThat(report().attemptCount()).isZero();assertThat(report().questionTypes()).isEmpty();assertThat(report().sources()).isEmpty();
    }
    @Test void analysisPublishedBandsUseExistingStudentProjectionAndExcludeTeacherDraft() {
        var w=writing();speaking();
        jdbc.update("update writing_evaluations set overall_band_teacher=7 where test_attempt_response_id in (select id from test_attempt_responses where attempt_id=?)",w.resourceId());
        var r=report();assertThat(r.assessments()).anyMatch(s->s.source().equals("PUBLISHED_TEACHER")&&s.band().intValue()==7);
        // Part-1-only fixture has a stored overall value, but student delivery deliberately withholds an overall band.
        assertThat(r.assessments()).noneMatch(s->s.skill().equals("SPEAKING")&&s.source().equals("EXISTING_AI"));
        assertThat(r.skills().stream().filter(s->s.skill().equals("WRITING")||s.skill().equals("SPEAKING"))).allMatch(s->s.accuracy().percent()==null);
        jdbc.update("update writing_evaluations set teacher_status='REVIEWED',overall_band_teacher=9 where test_attempt_response_id in (select id from test_attempt_responses where attempt_id=?)",w.resourceId());
        assertThat(report().assessments()).noneMatch(s->s.source().equals("PUBLISHED_TEACHER"));
    }
    @Test void analysisVocabularyCurrentSnapshotReviewWindowAndOwnership() {
        UUID card=UUID.randomUUID(),other=UUID.randomUUID(),topic=UUID.randomUUID(),otherTopic=UUID.randomUUID();
        jdbc.update("insert into student_vocabulary_topics(id,student_id,name) values (?,?,'Owned'),(?,?,'Private')",topic,a,otherTopic,b);
        jdbc.update("insert into student_vocabulary(id,student_id,topic_id,term,meaning,mastery_level) values (?,?,?,'source','meaning',0),(?,?,?,'private','meaning',0)",card,a,topic,other,b,otherTopic);
        jdbc.update("insert into student_vocabulary_memory(card_id,state,stability,difficulty,due_at,last_review_at,review_count,algorithm_version) values (?,'REVIEW',1,5,now()-interval '1 hour',now()-interval '2 days',1,'QA_FSRS')",card);
        var r=report();assertThat(r.vocabulary().total()).isEqualTo(1);assertThat(r.vocabulary().due()).isEqualTo(1);
        jdbc.update("update student_vocabulary_memory set due_at=now()+interval '1 day' where card_id=?",card);assertThat(report().vocabulary().due()).isZero();
        jdbc.update("insert into student_vocabulary_reviews(id,card_id,student_id,rating,previous_review_count,reviewed_at,next_state,next_stability,next_difficulty,next_due_at,desired_retention,algorithm_version) values (?,?,?,'GOOD',0,now(),'REVIEW',1,5,now()+interval '1 day',0.9,'QA_FSRS')",UUID.randomUUID(),card,a);
        assertThat(report().vocabulary().reviewsInWindow()).isEqualTo(1);
        jdbc.update("update student_profiles set target_band=7,target_reading_band=7.5 where user_id=?",a);
        assertThat(report().goals().overall()).isEqualByComparingTo("7");assertThat(report().goals().reading()).isEqualByComparingTo("7.5");
    }
    @Test void analysisConsentProviderApprovalAndExistingTutorFeatureAreEnforced() throws Exception {
        reading("READING");var c=service.create(a,null);contexts.change(a,c.id(),analysisRef("DAYS_7"));
        assertThatThrownBy(()->send(c.id(),"Explain","qa-model")).hasMessageContaining("Xác nhận");assertThat(bodies).isEmpty();
        var g=contextual(c.id(),"Summarize with dates and sample count");assertThat(await(g.id()).status()).isEqualTo(Status.COMPLETED);
        assertThat(bodies.getLast().toString()).contains("LEARNING_ANALYSIS","attemptCount","denominators").doesNotContain("The library opens at nine.","The library opens at ten.");
        assertThat(contexts.feature(analysisRef("DAYS_7"))).isEqualTo(com.theieltsspells.aimentor.application.access.AiAccessTypes.Feature.TUTOR);
        jdbc.update("update ai_access_provider_approvals set learning_context_enabled=false");
        assertThatThrownBy(()->contextual(c.id(),"Again")).hasMessageContaining("chưa được duyệt");
    }
    @Test void analysisSourceChangeRedactsHistoryAndBlocksReplayBeforeProvider() throws Exception {
        var f=reading("READING");var c=service.create(a,null);contexts.change(a,c.id(),analysisRef("DAYS_30"));
        var first=contextual(c.id(),"PRIVATE_ANALYSIS_TURN");assertThat(await(first.id()).status()).isEqualTo(Status.COMPLETED);int calls=bodies.size();
        jdbc.update("update tests set status='DRAFT' where id=?",f.test());
        assertThat(service.get(a,first.id()).learningContext().allowed()).isFalse();
        assertThat(service.history(a,c.id(),Long.MAX_VALUE).messages()).noneMatch(m->m.content().contains("PRIVATE_ANALYSIS_TURN"));
        assertThatThrownBy(()->engine.regenerate(a,first.id(),new Regenerate(UUID.randomUUID(),system("qa-model"),LearningContextService.CONSENT,"OPENAI"))).isInstanceOf(ResourceNotFoundException.class);
        assertThat(bodies).hasSize(calls);
    }
    @Test void analysisCapIsDeclaredAndChartsUseExactlySameSample() {
        var f=reading("READING");
        jdbc.update("insert into test_attempts(test_version_id,student_id,attempt_no,status,attempt_origin,submitted_at) select ?,?,s,'GRADED','SELF_PRACTICE',now() from generate_series(2,1002) s",f.version(),a);
        var r=report();assertThat(r.truncated()).isTrue();assertThat(r.attemptCount()).isEqualTo(1000);
        assertThat(r.completions().stream().mapToInt(TutorLearningAnalysis.Day::attempts).sum()).isEqualTo(1000);
        assertThat(r.sources()).hasSize(20);assertThat(r.limitations()).anyMatch(s->s.contains("giới hạn ở 1000"));
    }
    @Test void analysisAccuracyWeightsQuestionsInsteadOfAveragingAttemptPercentages() {
        reading("READING");var second=reading("READING");
        jdbc.update("update test_attempt_responses set is_correct=true where attempt_id=?",second.attempt());
        jdbc.update("insert into test_attempt_responses(attempt_id,question_key,question_type,answer,is_correct,auto_score) values (?,'q2','TRUE_FALSE_NOT_GIVEN','{\"value\":\"NOT GIVEN\"}',true,1)",second.attempt());
        var r=report().skills().getFirst().accuracy();assertThat(r.correct()).isEqualTo(2);assertThat(r.incorrect()).isEqualTo(1);assertThat(r.percent()).isEqualByComparingTo("66.7");
    }
    @Test void analysisMicroPracticeExcludesQuestionsOutsidePersistedSelection() {
        var f=reading("READING");String component="QA-"+UUID.randomUUID();UUID mapping=UUID.randomUUID(),recommendation=UUID.randomUUID();
        jdbc.update("insert into adaptive_knowledge_components(code,name,skill) values (?,'Synthetic analysis selection fixture','READING')",component);
        jdbc.update("insert into adaptive_content_mappings(id,component_code,target_type,target_id,title,href) values (?,?,'TEST_VERSION',?,'QA','/student/practice')",mapping,component,f.version());
        jdbc.update("insert into adaptive_recommendations(id,learner_id,component_code,content_mapping_id,source_attempt_id,title,href,reason,mastery_at_decision,confidence_at_decision,model_version,status) values (?,?,?,?,?,'QA','/student/practice','Synthetic fixture',0.5,0.5,'qa-only','COMPLETED')",recommendation,a,component,mapping,f.attempt());
        jdbc.update("update test_attempts set adaptive_recommendation_id=? where id=?",recommendation,f.attempt());
        jdbc.update("insert into test_attempt_question_selections(attempt_id,question_key) values (?,'q1')",f.attempt());
        var r=report().skills().getFirst().accuracy();assertThat(r.incorrect()).isEqualTo(1);assertThat(r.unknown()).isZero();assertThat(r.percent()).isEqualByComparingTo("0");
    }
    @Test void analysisCourseAndAssignmentSnapshotsRespectActiveEnrollmentAndPublication() {
        UUID course=UUID.randomUUID(),program=UUID.randomUUID(),module=UUID.randomUUID(),activity=UUID.randomUUID(),assignment=UUID.randomUUID(),placement=UUID.randomUUID();
        jdbc.update("insert into course_programs(id,code,name) values (?,?,'Synthetic curriculum')",program,"ANA-P-"+program);
        jdbc.update("insert into course_modules(id,program_id,title,skill) values (?,?,'Reading','READING')",module,program);
        jdbc.update("insert into learning_activities(id,module_id,title,skill,activity_type,completion_method) values (?,?,'Reading task','READING','MANUAL_RESULT','MANUAL_ONLY')",activity,module);
        jdbc.update("insert into courses(id,code,name,skill_pair,total_sessions,capacity,starts_on,status) values (?,?,'Analysis QA course','LISTENING_READING',10,10,current_date,'OPEN')",course,"ANA-C-"+course);
        jdbc.update("insert into enrollments(course_id,student_id,status) values (?,?,'ACTIVE')",course,a);
        jdbc.update("insert into course_sessions(course_id,session_no,starts_at,ends_at,status) values (?,1,now()-interval '2 hours',now()-interval '1 hour','COMPLETED'),(?,2,now()+interval '1 day',now()+interval '25 hours','SCHEDULED'),(?,3,now()-interval '4 hours',now()-interval '3 hours','CANCELLED')",course,course,course);
        jdbc.update("insert into assignments(id,course_id,created_by,title,assignment_type,status) values (?,?,?,'Synthetic assignment','general','PUBLISHED')",assignment,course,a);
        jdbc.update("insert into course_activities(id,course_id,activity_id,assignment_id,is_published) values (?,?,?,?,true)",placement,course,activity,assignment);
        var test=reading("READING");
        jdbc.update("insert into student_activity_attempts(class_activity_id,student_id,source,status,submitted_at,test_attempt_id,duration_seconds) values (?,?,'WEB','WAITING_REVIEW',now(),?,600)",placement,a,test.attempt());
        var r=report();assertThat(r.courses().getFirst().completedSessions()).isEqualTo(1);assertThat(r.courses().getFirst().totalSessions()).isEqualTo(2);
        assertThat(r.assignments().available()).isEqualTo(1);assertThat(r.assignments().submitted()).isEqualTo(1);
        assertThat(r.recordedTime().seconds()).isEqualTo(600);assertThat(r.recordedTime().attempts()).isEqualTo(1);
        jdbc.update("update student_activity_attempts set source='STUDENT_MANUAL' where class_activity_id=?",placement);assertThat(report().recordedTime().seconds()).isNull();
        jdbc.update("update course_activities set is_published=false where id=?",placement);assertThat(report().assignments().available()).isZero();
        jdbc.update("update course_activities set is_published=true where id=?",placement);jdbc.update("update assignments set status='DRAFT' where id=?",assignment);assertThat(report().assignments().available()).isZero();
        jdbc.update("update enrollments set status='WITHDRAWN' where course_id=? and student_id=?",course,a);assertThat(report().courses()).isEmpty();assertThat(report().assignments().available()).isZero();
    }
}
