package com.theieltsspells.aimentor.application.access;

import com.theieltsspells.shared.ai.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import java.time.Duration;
import java.util.*;
import static com.theieltsspells.aimentor.application.access.AiAccessTypes.*;
import static com.theieltsspells.aimentor.application.access.AiMigrationTypes.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real owner services/PostgreSQL, inherited local HTTP provider fixture; no business-service mock. */
class ExistingAiMigrationIntegrationTests extends HybridAiAccessIntegrationTests {
    @Autowired AiMigrationService migration;
    @Autowired AiAssessmentJobs assessmentJobs;
    @Autowired com.theieltsspells.testing.application.TestBankApplicationService testBank;
    @Autowired com.theieltsspells.testing.application.StudentWritingDeliveryService writingDelivery;
    @Autowired com.theieltsspells.writingevaluation.application.WritingEvaluationApplicationService writingEvaluations;
    @Autowired com.theieltsspells.writingevaluation.infrastructure.WritingAiEvaluator writingEvaluator;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;
    @Autowired com.theieltsspells.notification.WritingNotificationService notifications;
    @Autowired com.theieltsspells.testing.application.SpeakingEvaluationService speakingEvaluations;
    @Autowired com.theieltsspells.testing.application.SpeakingEvaluationWorker speakingWorker;
    @Autowired com.theieltsspells.testing.application.SpeakingExamSessionService examinerSessions;
    @Autowired com.theieltsspells.testing.application.SpeakingAdaptiveFollowUpService followUps;
    @Autowired AiSettingsService aiSettings;
    @Autowired com.theieltsspells.studentportal.application.StudentPlacementService placements;
    static final String MENTOR="/api/v1/ai-mentor/chat";
    static final String CHAT="{\"userMessage\":\"Explain the word curious\",\"mode\":\"VOCAB\"}";
    @BeforeEach void migrationSetup(org.junit.jupiter.api.TestInfo info) {
        String method=info.getTestMethod().map(java.lang.reflect.Method::getName).orElse("");
        if(!method.startsWith("migration")&&!method.startsWith("serveMigration"))return;
        jdbc.update("delete from ai_business_executions");jdbc.update("delete from ai_learning_data_consents");
        jdbc.update("delete from ai_model_data_capabilities");jdbc.update("delete from ai_task_routes");
        jdbc.update("update ai_feature_rollouts set enabled=false,revision=0");
        jdbc.update("update ai_system_pool set enabled=false,daily_requests=1000,daily_tokens=2000000,concurrent_requests=10,assessment_reserved_requests=100,assessment_reserved_tokens=200000,revision=0");
        jdbc.update("update ai_feature_access_policies set policy='SYSTEM_ONLY' where feature in ('MENTOR','DICTIONARY_SELF','WRITING_SELF','SPEAKING_SELF','QUICK_SPEAKING','EXAMINER_SELF')");
        jdbc.update("update writing_evaluations set status='FAILED' where status='QUEUED'");
        jdbc.update("delete from writing_ai_daily_usage");
        jdbc.update("update speaking_evaluations set status='FAILED' where status='QUEUED'");
        jdbc.update("update ai_access_provider_approvals set learning_context_enabled=true");
        jdbc.update("insert into ai_task_routes(task,position,provider,model) values ('CHAT',0,'OPENAI','qa-model')");
        inferenceText.set("{\"enReply\":\"Curious means eager to learn.\",\"viReply\":\"Tò mò là muốn tìm hiểu.\",\"suggestedChips\":[],\"extractedVocab\":[],\"microQuest\":null,\"actionCard\":null}");
    }
    @AfterEach void restoreTaskRoutes() {jdbc.update("delete from ai_task_routes");jdbc.update("update ai_system_pool set enabled=false");jdbc.update("update ai_feature_rollouts set enabled=false");providerGate.set(null);}
    void enabled() {
        migration.rollout(admin,Feature.MENTOR,new RolloutUpdate(true,0));
        migration.capability(admin,new Capability(AiProvider.OPENAI,"qa-model",AiTaskType.CHAT,DataClass.CHAT,true,"https://example.invalid/qa-contract"));
    }
    void personal() {
        enabled();save(a,GOOD);
        adminService.policy(admin,Feature.MENTOR,new PolicyUpdate(Policy.PERSONAL_PREFERRED,true,20,12000,2048,0));
        connections.preference(a,new PreferenceUpdate(Feature.MENTOR,Source.PERSONAL,AiProvider.OPENAI,CONSENT_VERSION));
        migration.consent(a,new DataConsent(Feature.MENTOR,AiProvider.OPENAI,List.of(DataClass.CHAT),DATA_CONSENT_VERSION));
    }
    @Test void migrationARealMentorSystemPreservesResponseAndUsage() throws Exception {
        enabled();UUID id=UUID.randomUUID();
        mvc.perform(post(MENTOR).with(actor(a,"student")).header("X-AI-Request-ID",id).contentType("application/json").content(CHAT))
                .andExpect(status().isOk()).andExpect(jsonPath("$.enReply").value("Curious means eager to learn."));
        assertThat(calls).hasSize(1).allMatch(k->k.contains("fake-system-canary"));
        assertThat(jdbc.queryForObject("select count(*) from ai_usage_requests where owner_id=? and business_request_id=? and status='COMPLETED'",Integer.class,a,id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select reserved_tokens from ai_usage_requests where business_request_id=?",Long.class,id)).isEqualTo(14);
    }
    @Test void migrationAPersonalIsOwnerBoundAndDoesNotUseOtherAccountKey() throws Exception {
        personal();save(b,"another-personal-credential");
        mvc.perform(post(MENTOR).with(actor(a,"student")).contentType("application/json").content(CHAT)).andExpect(status().isOk())
                .andExpect(jsonPath("$.aiAccess.source").value("PERSONAL")).andExpect(jsonPath("$.aiAccess.model").value("qa-model"));
        assertThat(calls).containsExactly("Bearer "+GOOD);
        assertThat(usage.usage(a).groups().getFirst().source()).isEqualTo("PERSONAL");
        assertThat(usage.usage(b).groups()).isEmpty();
    }
    @Test void migrationAOrdinaryChatConsentDoesNotAuthorizeLearningData() throws Exception {
        personal();migration.revoke(a,Feature.MENTOR,AiProvider.OPENAI);
        mvc.perform(post(MENTOR).with(actor(a,"student")).contentType("application/json").content(CHAT))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("DATA_CONSENT_REQUIRED"));
        assertThat(calls).isEmpty();
    }
    @Test void migrationAExpiryReviewAndCredentialRotationInvalidateDataConsent() throws Exception {
        personal();jdbc.update("update ai_learning_data_consents set consent_at=now()-interval '31 days',expires_at=now()-interval '1 day' where owner_id=?",a);
        mvc.perform(post(MENTOR).with(actor(a,"student")).contentType("application/json").content(CHAT)).andExpect(status().isForbidden());
        migration.consent(a,new DataConsent(Feature.MENTOR,AiProvider.OPENAI,List.of(DataClass.CHAT),DATA_CONSENT_VERSION));
        var c=connections.get(a).connections().getFirst();connections.rotate(a,c.id());
        mvc.perform(post(MENTOR).with(actor(a,"student")).contentType("application/json").content(CHAT)).andExpect(status().isForbidden());
        assertThat(calls).isEmpty();
    }
    @Test void migrationARollbackCannotSpendSystemInsteadOfPersonal() throws Exception {
        personal();migration.rollout(admin,Feature.MENTOR,new RolloutUpdate(false,1));
        mvc.perform(post(MENTOR).with(actor(a,"student")).contentType("application/json").content(CHAT))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("MIGRATION_DISABLED"));
        assertThat(calls).isEmpty();assertThat(connections.get(a).preferences()).hasSize(1);
    }
    @Test void migrationAUnknownModelCapabilityPreventsInference() throws Exception {
        personal();jdbc.update("delete from ai_model_data_capabilities");
        mvc.perform(post(MENTOR).with(actor(a,"student")).contentType("application/json").content(CHAT))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("MODEL_NOT_SUPPORTED"));
        assertThat(calls).isEmpty();
    }
    @Test void migrationAProvider429HasRetryAfterAndNoCredentialFallback() throws Exception {
        personal();inferenceStatuses.add(429);
        mvc.perform(post(MENTOR).with(actor(a,"student")).contentType("application/json").content(CHAT))
                .andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After","3600"));
        assertThat(calls).containsExactly("Bearer "+GOOD);
        assertThat(usage.usage(a).groups().getFirst().attempts()).isEqualTo(1);
        mvc.perform(post(MENTOR).with(actor(a,"student")).contentType("application/json").content(CHAT)).andExpect(status().isTooManyRequests());
        assertThat(calls).hasSize(1);
    }
    @Test void migrationAEachRetryReservesAndRecordsAnInference() throws Exception {
        personal();jdbc.update("insert into ai_operating_policy values (1,5,15,1,0,0,true,true,true,true)");
        inferenceStatuses.add(503);inferenceStatuses.add(200);
        mvc.perform(post(MENTOR).with(actor(a,"student")).contentType("application/json").content(CHAT)).andExpect(status().isOk());
        assertThat(calls).hasSize(2).allMatch(k->k.equals("Bearer "+GOOD));
        assertThat(jdbc.queryForObject("select count(distinct business_request_id) from ai_usage_requests where owner_id=?",Integer.class,a)).isEqualTo(1);
        assertThat(usage.usage(a).requestsToday()).isEqualTo(2);
        assertThat(jdbc.queryForList("select inference_sequence from ai_usage_requests where owner_id=? order by inference_sequence",Integer.class,a)).containsExactly(1,2);
    }
    @Test void migrationARetryCannotBypassQuota() throws Exception {
        personal();jdbc.update("insert into ai_operating_policy values (1,5,15,1,0,0,true,true,true,true)");
        jdbc.update("update ai_access_configuration set daily_requests=1");inferenceStatuses.add(503);
        mvc.perform(post(MENTOR).with(actor(a,"student")).contentType("application/json").content(CHAT)).andExpect(status().isTooManyRequests());
        assertThat(calls).hasSize(1);assertThat(usage.usage(a).activeRequests()).isZero();
    }
    @Test void migrationAInvalidStructuredOutputIsNotSmartFallbackSuccess() throws Exception {
        personal();inferenceText.set("not valid JSON");
        mvc.perform(post(MENTOR).with(actor(a,"student")).contentType("application/json").content(CHAT)).andExpect(status().isServiceUnavailable());
        assertThat(jdbc.queryForObject("select outcome from ai_usage_attempts where request_id in (select id from ai_usage_requests where owner_id=?)",String.class,a)).isEqualTo("INVALID_RESPONSE");
        assertThat(calls).hasSize(1);
    }
    @Test void migrationADuplicateBusinessRequestDoesNotInferTwice() throws Exception {
        personal();UUID id=UUID.randomUUID();
        mvc.perform(post(MENTOR).with(actor(a,"student")).header("X-AI-Request-ID",id).contentType("application/json").content(CHAT)).andExpect(status().isOk());
        mvc.perform(post(MENTOR).with(actor(a,"student")).header("X-AI-Request-ID",id).contentType("application/json").content(CHAT)).andExpect(status().isConflict());
        assertThat(calls).hasSize(1);
    }
    @Test void migrationAOfficialPolicyCannotBeOverriddenAndUnimplementedRolloutFails() {
        for(var f:Feature.values())if(f.official())assertThatThrownBy(()->adminService.policy(admin,f,new PolicyUpdate(Policy.PERSONAL_PREFERRED,true,20,12000,2048,0))).isInstanceOf(AiAccessException.class);
        assertThatThrownBy(()->migration.rollout(admin,Feature.MATERIAL_GENERATION,new RolloutUpdate(true,0))).isInstanceOf(AiAccessException.class);
        assertThat(calls).isEmpty();
    }
    @Test void migrationASensitiveInputFailsBeforeNetwork() throws Exception {
        personal();
        mvc.perform(post(MENTOR).with(actor(a,"student")).contentType("application/json").content(CHAT.replace("Explain the word curious","Contact me at private@example.invalid")))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("SENSITIVE_DATA_DETECTED"));
        assertThat(calls).isEmpty();
    }
    @Test void migrationAStaffCannotSpendStudentPersonalCredential() throws Exception {
        personal();
        mvc.perform(post(MENTOR).with(actor(a,"admin")).contentType("application/json").content(CHAT)).andExpect(status().isOk())
                .andExpect(jsonPath("$.aiAccess.source").value("SYSTEM"));
        assertThat(calls).hasSize(1).allMatch(k->k.contains("fake-system-canary"));
        mvc.perform(put(ADMIN+"/migration/MENTOR").with(actor(a,"student")).contentType("application/json").content("{\"enabled\":false,\"revision\":1}"))
                .andExpect(status().isForbidden());
    }
    void vocabularyPersonal() {
        migration.rollout(admin,Feature.DICTIONARY_SELF,new RolloutUpdate(true,0));save(a,GOOD);
        jdbc.update("insert into ai_task_routes(task,position,provider,model) values ('DICTIONARY',0,'OPENAI','qa-model')");
        adminService.policy(admin,Feature.DICTIONARY_SELF,new PolicyUpdate(Policy.PERSONAL_PREFERRED,true,20,12000,2048,0));
        migration.capability(admin,new Capability(AiProvider.OPENAI,"qa-model",AiTaskType.DICTIONARY,DataClass.LEARNING_TEXT,true,"https://example.invalid/qa-contract"));
        connections.preference(a,new PreferenceUpdate(Feature.DICTIONARY_SELF,Source.PERSONAL,AiProvider.OPENAI,CONSENT_VERSION));
        migration.consent(a,new DataConsent(Feature.DICTIONARY_SELF,AiProvider.OPENAI,List.of(DataClass.LEARNING_TEXT),DATA_CONSENT_VERSION));
        inferenceText.set("{\"mainTranslation\":\"tò mò\",\"phonetic\":\"/test/\",\"partOfSpeech\":\"adjective\",\"synonyms\":[\"inquisitive\"],\"examples\":[{\"english\":\"I am curious.\",\"vietnamese\":\"Tôi tò mò.\"}]}");
    }
    @Test void migrationBPrivateVocabUsesOwnerPreferenceAndKeepsContract() throws Exception {
        vocabularyPersonal();
        mvc.perform(post("/api/v1/student/speaking/vocab-lookup").with(actor(a,"student")).contentType("application/json")
                .content("{\"query\":\"curious\",\"direction\":\"EN_VI\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mainTranslation").value("tò mò"))
                .andExpect(jsonPath("$.aiAccess.source").value("PERSONAL"));
        assertThat(calls).containsExactly("Bearer "+GOOD);
        assertThat(usage.usage(a).groups().getFirst().feature()).isEqualTo("DICTIONARY_SELF");
        assertThat(jdbc.queryForObject("select count(*) from dictionary_entries where headword='curious' and source='AI_FALLBACK'",Integer.class)).isZero();
    }
    @Test void migrationBChatConsentDoesNotCoverVocabularyData() throws Exception {
        vocabularyPersonal();migration.revoke(a,Feature.DICTIONARY_SELF,AiProvider.OPENAI);
        migration.consent(a,new DataConsent(Feature.DICTIONARY_SELF,AiProvider.OPENAI,List.of(DataClass.CHAT),DATA_CONSENT_VERSION));
        mvc.perform(post("/api/v1/student/speaking/vocab-lookup").with(actor(a,"student")).contentType("application/json")
                .content("{\"query\":\"curious\",\"direction\":\"EN_VI\"}")).andExpect(status().isForbidden());
        assertThat(calls).isEmpty();
    }
    @Test void migrationBProviderFailureDoesNotReturnInventedTranslation() throws Exception {
        vocabularyPersonal();inferenceText.set("broken JSON");
        mvc.perform(post("/api/v1/student/speaking/vocab-lookup").with(actor(a,"student")).contentType("application/json")
                .content("{\"query\":\"curious\",\"direction\":\"EN_VI\"}")).andExpect(status().isServiceUnavailable());
        assertThat(calls).hasSize(1);assertThat(usage.usage(a).groups().getFirst().attempts()).isEqualTo(1);
    }
    static final String ESSAY="Public transport is useful. Many people travel to work every day and reliable buses help them arrive safely. Cities should invest in good transport because it improves access to jobs and education for all residents.";
    void writingPersonal() {
        migration.rollout(admin,Feature.WRITING_SELF,new RolloutUpdate(true,0));save(a,GOOD);
        jdbc.update("insert into ai_task_routes(task,position,provider,model) values ('WRITING',0,'OPENAI','qa-model')");
        adminService.policy(admin,Feature.WRITING_SELF,new PolicyUpdate(Policy.PERSONAL_PREFERRED,true,20,12000,4000,0));
        migration.capability(admin,new Capability(AiProvider.OPENAI,"qa-model",AiTaskType.WRITING,DataClass.ESSAY,true,"https://example.invalid/qa-writing-contract"));
        connections.preference(a,new PreferenceUpdate(Feature.WRITING_SELF,Source.PERSONAL,AiProvider.OPENAI,CONSENT_VERSION));
        migration.consent(a,new DataConsent(Feature.WRITING_SELF,AiProvider.OPENAI,List.of(DataClass.ESSAY),DATA_CONSENT_VERSION));
        var criteria=new LinkedHashMap<String,Object>();
        for(var key:List.of("task_response","coherence_cohesion","lexical_resource","grammatical_range_accuracy"))
            criteria.put(key,Map.of("band",6.5,"feedback","Synthetic evidence-based feedback","evidence",List.of("Public transport is useful.")));
        try {inferenceText.set(json.writeValueAsString(Map.of("criteria",criteria,"strengths",List.of("Clear position"),"improvements",List.of("Develop examples"),"detectedErrors",List.of(),"confidence",0.8)));}
        catch(Exception e){throw new IllegalStateException(e);}
    }
    UUID queueWriting() {
        var draft=testBank.create(new com.theieltsspells.testing.application.dto.TestBankRequest("Migration writing","Synthetic self-practice",com.theieltsspells.shared.persistence.enums.SkillType.WRITING,
                "SINGLE_SKILL",40,"v1",List.of("WRITING"),Map.of("format","ACADEMIC","tasks",List.of(Map.of("id","task-2","taskNo",2,
                "promptHtml","<p>Should cities provide free public transport? Discuss.</p>","minWords",250,"suggestedTimeMinutes",40,"responseMode","FREEFORM"))),null),admin);
        var published=testBank.changeStatus(draft.id(),"PUBLISHED",draft.draftRevision(),admin,true);
        var attempt=writingDelivery.startOrResumeSelfPractice(published.publishedVersion().id(),a);
        writingDelivery.saveResponses(attempt.attemptId(),new com.theieltsspells.testing.application.dto.SaveWritingResponsesRequest(List.of(
                new com.theieltsspells.testing.application.dto.SaveWritingResponseItem("task-2",ESSAY,1))),a);
        writingDelivery.submit(attempt.attemptId(),a);
        jdbc.update("insert into student_access_plans(student_id,plan,weekly_limit) values (?,'PRO',7) on conflict(student_id) do update set plan='PRO'",a);
        writingEvaluations.requestAi(attempt.attemptId(),a);
        return jdbc.queryForObject("select e.id from writing_evaluations e join test_attempt_responses r on r.id=e.test_attempt_response_id where r.attempt_id=?",UUID.class,attempt.attemptId());
    }
    void runWriting() {
        new com.theieltsspells.writingevaluation.application.WritingEvaluationWorker(jdbc,json,writingEvaluator,transactionManager,notifications,assessmentJobs).processNext();
    }
    @Test void migrationCRealWritingWorkerUsesPersonalAndKeepsScoresPublicationAndIdempotency() {
        writingPersonal();UUID id=queueWriting();runWriting();runWriting();
        var result=writingEvaluations.get(id);
        assertThat(result.status()).isEqualTo("AI_COMPLETED");assertThat(result.overallBandAi()).isEqualByComparingTo("6.5");assertThat(result.criteria()).hasSize(4);
        assertThat(result.teacherStatus()).isNotEqualTo("PUBLISHED");
        assertThat(jdbc.queryForObject("select ai_access->>'source' from writing_evaluations where id=?",String.class,id)).isEqualTo("PERSONAL");
        assertThat(calls).containsExactly("Bearer "+GOOD);assertThat(usage.usage(a).groups().getFirst().feature()).isEqualTo("WRITING_SELF");
    }
    @Test void migrationCConsentRevokedAfterQueuePreventsProviderAndFakeGrade() {
        writingPersonal();UUID id=queueWriting();migration.revoke(a,Feature.WRITING_SELF,AiProvider.OPENAI);runWriting();
        assertThat(writingEvaluations.get(id).status()).isEqualTo("FAILED");assertThat(writingEvaluations.get(id).overallBandAi()).isNull();assertThat(calls).isEmpty();
    }
    @Test void migrationCKeyDisabledAfterQueueCannotSilentlyUseSystem() {
        writingPersonal();UUID id=queueWriting();var c=connections.get(a).connections().getFirst();connections.toggle(a,c.id(),new ToggleConnection(false,c.revision()));runWriting();
        assertThat(writingEvaluations.get(id).status()).isEqualTo("FAILED");assertThat(calls).isEmpty();
    }
    @Test void migrationCServerOriginChangeAfterQueueBlocksPersonalInference() {
        writingPersonal();UUID id=queueWriting();UUID attempt=writingEvaluations.get(id).attemptId();
        jdbc.update("update test_attempts set metadata=metadata||'{\"adaptiveEvidenceSource\":\"PLACEMENT\"}'::jsonb where id=?",attempt);runWriting();
        assertThat(writingEvaluations.get(id).status()).isEqualTo("FAILED");assertThat(calls).isEmpty();
    }
    @Test void migrationCInvalidRubricNeverPersistsInventedBand() {
        writingPersonal();UUID id=queueWriting();inferenceText.set("{\"criteria\":{},\"overall\":9}");runWriting();
        assertThat(writingEvaluations.get(id).status()).isEqualTo("FAILED");assertThat(writingEvaluations.get(id).overallBandAi()).isNull();
        assertThat(jdbc.queryForObject("select outcome from ai_usage_attempts where request_id in (select id from ai_usage_requests where owner_id=?)",String.class,a)).isEqualTo("INVALID_RESPONSE");
    }
    @Test void migrationCWorkerScopeCannotBeReusedForAnotherOwner() {
        writingPersonal();UUID id=queueWriting();var scope=jdbc.queryForMap("select * from ai_assessment_jobs where evaluation_id=?",id);
        var stolen=new AiAssessmentJobs.Execution(id,(UUID)scope.get("attempt_id"),b,AiBusinessAccess.BusinessFeature.WRITING_SELF,(UUID)scope.get("business_request_id"),AiAssessmentJobs.Kind.WRITING,false);
        assertThatThrownBy(()->assessmentJobs.requireCurrent(stolen,false)).isInstanceOf(com.theieltsspells.shared.application.ResourceNotFoundException.class);
        assertThat(calls).isEmpty();
    }
    void speakingPersonal(boolean audioApproved) {
        migration.rollout(admin,Feature.SPEAKING_SELF,new RolloutUpdate(true,0));
        connections.save(a,AiProvider.GEMINI,new SaveConnection("fake-personal-gemini-canary",0));
        jdbc.update("insert into ai_task_routes(task,position,provider,model) values ('SPEAKING',0,'GEMINI','qa-model')");
        adminService.policy(admin,Feature.SPEAKING_SELF,new PolicyUpdate(Policy.PERSONAL_PREFERRED,true,20,12000,3200,0));
        migration.capability(admin,new Capability(AiProvider.GEMINI,"qa-model",AiTaskType.SPEAKING,DataClass.TRANSCRIPT,true,"https://example.invalid/qa-audio-contract"));
        if(audioApproved)migration.capability(admin,new Capability(AiProvider.GEMINI,"qa-model",AiTaskType.SPEAKING,DataClass.AUDIO,true,"https://example.invalid/qa-audio-contract"));
        connections.preference(a,new PreferenceUpdate(Feature.SPEAKING_SELF,Source.PERSONAL,AiProvider.GEMINI,CONSENT_VERSION));
        migration.consent(a,new DataConsent(Feature.SPEAKING_SELF,AiProvider.GEMINI,List.of(DataClass.TRANSCRIPT,DataClass.AUDIO),DATA_CONSENT_VERSION));
        inferenceText.set("{\"criteria\":{\"fluency_coherence\":{\"band\":6.5,\"feedback\":\"Synthetic feedback\"},\"lexical_resource\":{\"band\":6.5,\"feedback\":\"Synthetic feedback\"},\"grammatical_range_accuracy\":{\"band\":6.5,\"feedback\":\"Synthetic feedback\"},\"pronunciation\":{\"band\":6.5,\"feedback\":\"Synthetic audio feedback\"}},\"speech_metrics\":{\"pause_count\":2,\"pronunciation_issues\":[]},\"answer_upgrades\":[],\"strengths\":[],\"improvements\":[]}");
    }
    UUID queueSpeaking() {
        UUID test=UUID.randomUUID(),version=UUID.randomUUID(),attempt=UUID.randomUUID();
        jdbc.update("insert into tests(id,title,duration_minutes,status,created_by) values (?,'Migration audio',15,'DRAFT',?)",test,admin);
        jdbc.update("insert into test_versions(id,test_id,version_number,version_label,title,duration_minutes,primary_skill,test_type,tags,builder_content,published_by) values (?,?,1,'v1','Migration audio',15,'SPEAKING','SINGLE_SKILL','[]'::jsonb,'{\"parts\":[]}'::jsonb,?)",version,test,admin);
        jdbc.update("insert into test_attempts(id,student_id,attempt_no,status,submitted_at,test_version_id,attempt_origin) values (?,?,1,'SUBMITTED',now(),?,'SELF_PRACTICE')",attempt,a,version);
        jdbc.update("insert into speaking_exam_sessions(attempt_id,student_id,state,state_version,prompt_version,rubric_version,speech_model_version,feature_extractor_version,variant,completed_at) values (?,?,'EVALUATION_QUEUED',6,'qa','ielts-speaking-public-v1','qa','qa','PART_1',now())",attempt,a);
        String audio="data:audio/wav;base64,"+Base64.getEncoder().encodeToString(new byte[256]);
        try {jdbc.update("insert into test_attempt_responses(attempt_id,question_key,question_type,answer,normalized_answer,max_score,client_revision) values (?,'part1_q1','SPEAKING_QUESTION',cast(? as jsonb),'[]'::jsonb,9,1)",attempt,
                json.writeValueAsString(Map.of("audioUrl",audio,"transcript","I enjoy reading books because I can learn new things every day.")));}
        catch(Exception e){throw new IllegalStateException(e);}
        jdbc.update("insert into student_access_plans(student_id,plan,weekly_limit) values (?,'PRO',7) on conflict(student_id) do update set plan='PRO'",a);
        speakingEvaluations.requestAi(attempt,a);
        return jdbc.queryForObject("select id from speaking_evaluations where attempt_id=?",UUID.class,attempt);
    }
    @Test void migrationCSpeakingWorkerUsesApprovedAudioAndPreservesPartialVariant() {
        speakingPersonal(true);UUID id=queueSpeaking();speakingWorker.processNext();
        assertThat(jdbc.queryForObject("select status from speaking_evaluations where id=?",String.class,id)).isEqualTo("AI_COMPLETED");
        assertThat(jdbc.queryForObject("select overall_band from speaking_evaluations where id=?",java.math.BigDecimal.class,id)).isNull();
        assertThat(jdbc.queryForObject("select ai_access->>'source' from speaking_evaluations where id=?",String.class,id)).isEqualTo("PERSONAL");
        assertThat(calls).containsExactly("fake-personal-gemini-canary");
        assertThat(usage.usage(a).groups().getFirst().inputTokens()).isNull();
    }
    @Test void migrationCAudioIsNeverSentWithoutDataCapabilityApproval() {
        speakingPersonal(false);UUID id=queueSpeaking();speakingWorker.processNext();
        assertThat(jdbc.queryForObject("select status from speaking_evaluations where id=?",String.class,id)).isEqualTo("FAILED");
        assertThat(calls).isEmpty();
    }
    @Test void migrationCWritingImageIsRejectedByAnUnsupportedAdapterBeforeNetwork() {
        writingPersonal();
        var request=new AiGenerationRequest("Synthetic Writing prompt",ESSAY,4000,0.1,"application/json",true,Duration.ofSeconds(3),
                List.of(AiImageInput.fromBytes("image/png",new byte[]{1,2,3,4})));
        assertThatThrownBy(()->resolver.executeBusiness(a,Feature.WRITING_SELF,UUID.randomUUID(),AiTaskType.WRITING,null,request,r->r,Set.of(DataClass.ESSAY)))
                .isInstanceOfSatisfying(AiAccessException.class,e->assertThat(e.code()).isEqualTo("MODEL_NOT_SUPPORTED"));
        assertThat(calls).isEmpty();
    }
    @Test void migrationCImageClassIsDerivedFromPayloadAndRequiresSeparateConsent() {
        writingPersonal();connections.save(a,AiProvider.GEMINI,new SaveConnection("fake-personal-image-canary",0));
        jdbc.update("update ai_task_routes set provider='GEMINI' where task='WRITING'");
        for(var data:List.of(DataClass.ESSAY,DataClass.IMAGE))migration.capability(admin,new Capability(AiProvider.GEMINI,"qa-model",AiTaskType.WRITING,data,true,"https://example.invalid/qa-image-contract"));
        connections.preference(a,new PreferenceUpdate(Feature.WRITING_SELF,Source.PERSONAL,AiProvider.GEMINI,CONSENT_VERSION));
        migration.consent(a,new DataConsent(Feature.WRITING_SELF,AiProvider.GEMINI,List.of(DataClass.ESSAY),DATA_CONSENT_VERSION));
        var request=new AiGenerationRequest("Synthetic Writing prompt",ESSAY,4000,0.1,"application/json",true,Duration.ofSeconds(3),
                List.of(AiImageInput.fromBytes("image/png",new byte[]{1,2,3,4})));
        assertThatThrownBy(()->resolver.executeBusiness(a,Feature.WRITING_SELF,UUID.randomUUID(),AiTaskType.WRITING,null,request,r->r,Set.of(DataClass.ESSAY)))
                .isInstanceOfSatisfying(AiAccessException.class,e->assertThat(e.code()).isEqualTo("DATA_CONSENT_REQUIRED"));
        assertThat(calls).isEmpty();
    }
    void quickPersonal(boolean audioApproved) {
        migration.rollout(admin,Feature.QUICK_SPEAKING,new RolloutUpdate(true,0));
        connections.save(a,AiProvider.GEMINI,new SaveConnection("fake-personal-gemini-canary",0));
        jdbc.update("insert into ai_task_routes(task,position,provider,model) values ('QUIZ',0,'GEMINI','qa-model')");
        adminService.policy(admin,Feature.QUICK_SPEAKING,new PolicyUpdate(Policy.PERSONAL_PREFERRED,true,20,12000,2048,0));
        migration.capability(admin,new Capability(AiProvider.GEMINI,"qa-model",AiTaskType.QUIZ,DataClass.TRANSCRIPT,true,"https://example.invalid/qa-quick-contract"));
        if(audioApproved)migration.capability(admin,new Capability(AiProvider.GEMINI,"qa-model",AiTaskType.QUIZ,DataClass.AUDIO,true,"https://example.invalid/qa-quick-contract"));
        connections.preference(a,new PreferenceUpdate(Feature.QUICK_SPEAKING,Source.PERSONAL,AiProvider.GEMINI,CONSENT_VERSION));
        migration.consent(a,new DataConsent(Feature.QUICK_SPEAKING,AiProvider.GEMINI,audioApproved?List.of(DataClass.TRANSCRIPT,DataClass.AUDIO):List.of(DataClass.TRANSCRIPT),DATA_CONSENT_VERSION));
        inferenceText.set("{\"noSpeechDetected\":false,\"pronunciationScore\":6.5,\"fluencyScore\":6.5,\"overallScore\":6.5,\"transcript\":\"I enjoy reading books every day.\",\"mispronouncedWords\":[],\"fillerWordsCount\":0,\"shortFeedbackVi\":\"Nhận xét giả lập\",\"upgradedSampleBand75\":\"I read regularly.\"}");
    }
    String quickInput(boolean audio) throws Exception {
        var body=new LinkedHashMap<String,Object>();body.put("questionPrompt","What do you enjoy?");body.put("speechText","I enjoy reading books every day.");body.put("durationSeconds",15);
        if(audio){body.put("audioBase64",Base64.getEncoder().encodeToString(new byte[256]));body.put("audioMimeType","audio/wav");}
        return json.writeValueAsString(body);
    }
    @Test void migrationDQuickAudioUsesApprovedPersonalCredentialAndUnchangedBands() throws Exception {
        quickPersonal(true);
        mvc.perform(post("/api/v1/student/quick-speaking/evaluate").with(actor(a,"student")).contentType("application/json").content(quickInput(true)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.overallScore").value(6.5)).andExpect(jsonPath("$.aiAccess.source").value("PERSONAL"));
        assertThat(calls).containsExactly("fake-personal-gemini-canary");
    }
    @Test void migrationDQuickTranscriptConsentDoesNotPermitAudio() throws Exception {
        quickPersonal(false);
        mvc.perform(post("/api/v1/student/quick-speaking/evaluate").with(actor(a,"student")).contentType("application/json").content(quickInput(true)))
                .andExpect(status().isUnprocessableEntity());
        assertThat(calls).isEmpty();
    }
    @Test void migrationDQuickTextRemainsAvailableWithTextOnlyConsent() throws Exception {
        quickPersonal(false);
        mvc.perform(post("/api/v1/student/quick-speaking/evaluate").with(actor(a,"student")).contentType("application/json").content(quickInput(false)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.aiAccess.source").value("PERSONAL"));
        assertThat(calls).hasSize(1);
    }
    AiBusinessAccess.Call examinerCall() {
        UUID id=queueSpeaking();UUID attempt=jdbc.queryForObject("select attempt_id from speaking_evaluations where id=?",UUID.class,id);
        jdbc.update("update test_attempts set status='IN_PROGRESS',submitted_at=null where id=?",attempt);
        UUID session=jdbc.queryForObject("select id from speaking_exam_sessions where attempt_id=?",UUID.class,attempt);
        return examinerSessions.aiCall(session,new com.theieltsspells.testing.application.dto.SubmitSpeakingExaminerTurnRequest(UUID.randomUUID(),UUID.randomUUID(),6,"fixture-audio", "",1000),a);
    }
    void examinerPersonal() {
        migration.rollout(admin,Feature.EXAMINER_SELF,new RolloutUpdate(true,0));save(a,GOOD);
        jdbc.update("insert into ai_task_routes(task,position,provider,model) values ('SPEAKING_FOLLOW_UP',0,'OPENAI','qa-model')");
        adminService.policy(admin,Feature.EXAMINER_SELF,new PolicyUpdate(Policy.PERSONAL_PREFERRED,true,20,12000,2048,0));
        migration.capability(admin,new Capability(AiProvider.OPENAI,"qa-model",AiTaskType.SPEAKING_FOLLOW_UP,DataClass.TRANSCRIPT,true,"https://example.invalid/qa-examiner-contract"));
        connections.preference(a,new PreferenceUpdate(Feature.EXAMINER_SELF,Source.PERSONAL,AiProvider.OPENAI,CONSENT_VERSION));
        migration.consent(a,new DataConsent(Feature.EXAMINER_SELF,AiProvider.OPENAI,List.of(DataClass.TRANSCRIPT),DATA_CONSENT_VERSION));
        inferenceText.set("{\"relevance\":\"ON_TOPIC\",\"shouldFollowUp\":true,\"questionText\":\"How has redevelopment affected local families using that park?\",\"rationale\":\"Candidate mentioned redevelopment\"}");
    }
    com.theieltsspells.testing.application.SpeakingAdaptiveFollowUpService.Context followUpContext() {
        return new com.theieltsspells.testing.application.SpeakingAdaptiveFollowUpService.Context("parks","Why do cities change?",
                "Commercial towers have replaced many old neighbourhood parks in recent years.","Describe a park.","A riverside park.",List.of(),List.of("Why do cities change?"),2);
    }
    @Test void migrationDExaminerUsesServerOwnedSessionAndPersonalTranscriptConsent() {
        examinerPersonal();var call=examinerCall();
        assertThat(call.feature()).isEqualTo(AiBusinessAccess.BusinessFeature.EXAMINER_SELF);
        assertThat(followUps.propose(followUpContext(),call)).isPresent();
        assertThat(calls).containsExactly("Bearer "+GOOD);
    }
    @Test void migrationDExaminerConsentDenialDoesNotSpendSystemOrFabricateFollowUp() {
        examinerPersonal();var call=examinerCall();migration.revoke(a,Feature.EXAMINER_SELF,AiProvider.OPENAI);
        assertThatThrownBy(()->followUps.propose(followUpContext(),call)).isInstanceOf(AiAccessException.class);
        assertThat(calls).isEmpty();
    }
    @Test void migrationEPlacementBindingIsAuthoritativeAndUsesSystemDespiteSelfPreference() throws Exception {
        writingPersonal();UUID id=queueWriting();UUID attempt=writingEvaluations.get(id).attemptId();
        UUID officialVersion=UUID.fromString("6f647982-e37e-4d5b-8199-00cbcc8467d4");
        jdbc.update("""
                insert into test_versions(id,test_id,version_number,version_label,title,duration_minutes,primary_skill,test_type,tags,builder_content,published_by)
                select ?,v.test_id,9999,'placement-qa','Placement AI fixture',40,'WRITING','SINGLE_SKILL','[]'::jsonb,v.builder_content,?
                from test_versions v join test_attempts a on a.test_version_id=v.id where a.id=? on conflict(id) do nothing
                """,officialVersion,admin,attempt);
        jdbc.update("update test_attempts set test_version_id=?,status='IN_PROGRESS',submitted_at=null where id=?",officialVersion,attempt);
        var placement=placements.start(a,new com.theieltsspells.studentportal.application.StudentPlacementService.Survey(null,null,null));
        placements.link(placement.id(),a,"writingT2",attempt);
        jdbc.update("update test_attempts set status='SUBMITTED',submitted_at=now() where id=?",attempt);
        jdbc.update("update student_placement_tests set writing_t2_attempt_id=null where id=?",placement.id());
        assertThat(assessmentJobs.describe(attempt,a,AiAssessmentJobs.Kind.WRITING)).isEqualTo(AiBusinessAccess.BusinessFeature.OFFICIAL_PLACEMENT);
        // A new server-authored queue context reflects the official binding; the client cannot choose feature/source.
        new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(s->
                assessmentJobs.register(id,attempt,a,AiAssessmentJobs.Kind.WRITING,false));
        migration.rollout(admin,Feature.OFFICIAL_PLACEMENT,new RolloutUpdate(true,0));
        mvc.perform(get("/api/v1/student/writing/attempts/"+attempt+"/ai-access?source=PERSONAL&feature=WRITING_SELF").with(actor(a,"student")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.source").value("SYSTEM")).andExpect(jsonPath("$.official").value(true));
        mvc.perform(get("/api/v1/student/writing/attempts/"+attempt+"/ai-access").with(actor(b,"student"))).andExpect(status().isNotFound());
        runWriting();
        assertThat(writingEvaluations.get(id).status()).isEqualTo("AI_COMPLETED");
        assertThat(jdbc.queryForObject("select ai_access->>'source' from writing_evaluations where id=?",String.class,id)).isEqualTo("SYSTEM");
        assertThat(usage.usage(a).groups().getFirst().feature()).isEqualTo("OFFICIAL_PLACEMENT");
        assertThat(calls).hasSize(1).allMatch(k->k.contains("fake-system-canary"));
    }
    @Test void migrationETeacherRetryForcesSystemAndRetainsExistingGradeRules() {
        writingPersonal();UUID id=queueWriting();jdbc.update("update writing_evaluations set status='FAILED' where id=?",id);
        writingEvaluations.retry(id);migration.rollout(admin,Feature.ASSIGNMENT_EVALUATION,new RolloutUpdate(true,0));runWriting();
        assertThat(writingEvaluations.get(id).status()).isEqualTo("AI_COMPLETED");
        assertThat(usage.usage(a).groups().getFirst().feature()).isEqualTo("ASSIGNMENT_EVALUATION");
        assertThat(calls).hasSize(1).allMatch(k->k.contains("fake-system-canary"));
    }
    UUID staff() {
        UUID id=UUID.randomUUID();jdbc.update("insert into auth.users(id) values (?)",id);
        jdbc.update("insert into profiles(id,full_name) values (?,'Synthetic staff without student profile')",id);return id;
    }
    @Test void migrationEAdminProbeTracksRealStaffWithoutStudentProfileAndCannotUsePersonal() throws Exception {
        UUID owner=staff();migration.rollout(admin,Feature.OPERATIONS,new RolloutUpdate(true,0));inferenceText.set("OK");
        mvc.perform(post("/api/v1/admin/settings/ai/test").with(actor(owner,"admin")).contentType("application/json").content("{\"provider\":\"OPENAI\",\"model\":\"qa-model\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        assertThat(calls).hasSize(1).allMatch(k->k.contains("fake-system-canary"));
        assertThat(usage.usage(owner).groups().getFirst().feature()).isEqualTo("OPERATIONS");
        assertThat(usage.usage(owner).groups().getFirst().source()).isEqualTo("SYSTEM");
        assertThat(jdbc.queryForObject("select count(*) from student_profiles where user_id=?",Integer.class,owner)).isZero();
    }
    @Test void migrationEAdminPreviewUsesSameResolverWithoutChangingSavedRoutes() throws Exception {
        UUID owner=staff();migration.rollout(admin,Feature.OPERATIONS,new RolloutUpdate(true,0));inferenceText.set("{\"ok\":true}");
        var view=aiSettings.get();var providers=new LinkedHashMap<AiProvider,AiSettingsService.ProviderUpdate>();
        view.providers().forEach((p,v)->providers.put(p,new AiSettingsService.ProviderUpdate(v.enabled(),AiSettingsService.KeyAction.KEEP,null,v.registered(),v.models())));
        var update=new AiSettingsService.Update(view.revision(),providers,view.tasks(),view.taskEnabled(),view.policy());
        mvc.perform(post("/api/v1/admin/settings/ai/trial").with(actor(owner,"admin")).contentType("application/json")
                .content(json.writeValueAsString(new AiSettingsService.Trial(AiTaskType.CHAT,update))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        assertThat(calls).hasSize(1);assertThat(usage.usage(owner).requestsToday()).isEqualTo(1);assertThat(aiSettings.get().revision()).isEqualTo(view.revision());
    }
    @Test void migrationEManagementImportIsSystemOnlyAndDoesNotPublishOrWriteTests() throws Exception {
        UUID owner=staff();migration.rollout(admin,Feature.MANAGEMENT_IMPORT,new RolloutUpdate(true,0));
        jdbc.update("insert into ai_task_routes(task,position,provider,model) values ('IMPORT',0,'OPENAI','qa-model')");
        migration.capability(admin,new Capability(AiProvider.OPENAI,"qa-model",AiTaskType.IMPORT,DataClass.LEARNING_TEXT,true,"https://example.invalid/qa-import-contract"));
        inferenceText.set("{\"title\":\"Synthetic draft\",\"tasks\":[{\"taskNo\":2,\"promptHtml\":\"<p>Discuss public transport.</p>\",\"minWords\":250}]}");
        long before=jdbc.queryForObject("select count(*) from tests",Long.class);
        mvc.perform(post("/api/v1/admin/test-bank/ai-parse").with(actor(owner,"admin")).contentType("application/json")
                .content("{\"rawText\":\"Discuss public transport in cities.\",\"skill\":\"WRITING\",\"testFormat\":\"ACADEMIC\",\"provider\":\"AUTO\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.builderContent.tasks[0].taskNo").value(2));
        assertThat(calls).hasSize(1).allMatch(k->k.contains("fake-system-canary"));
        assertThat(usage.usage(owner).groups().getFirst().feature()).isEqualTo("MANAGEMENT_IMPORT");
        assertThat(jdbc.queryForObject("select count(*) from tests",Long.class)).isEqualTo(before);
    }
    @Test void migrationESystemPoolProtectsOfficialAllocationAcrossOwners() {
        enabled();migration.systemPool(admin,new SystemPool(true,2,100000,2,1,10000,0));
        var request=new AiGenerationRequest("Synthetic","Test",64,0.1,null,true,Duration.ofSeconds(3));
        resolver.executeBusiness(a,Feature.MENTOR,UUID.randomUUID(),AiTaskType.CHAT,null,request,r->r,Set.of(DataClass.CHAT));
        assertThatThrownBy(()->resolver.executeBusiness(b,Feature.MENTOR,UUID.randomUUID(),AiTaskType.CHAT,null,request,r->r,Set.of(DataClass.CHAT)))
                .isInstanceOfSatisfying(AiAccessException.class,e->assertThat(e.code()).isEqualTo("SYSTEM_POOL_EXCEEDED"));
        migration.rollout(admin,Feature.OFFICIAL_PLACEMENT,new RolloutUpdate(true,0));
        resolver.executeBusiness(b,Feature.OFFICIAL_PLACEMENT,UUID.randomUUID(),AiTaskType.CHAT,null,request,r->r,Set.of(DataClass.CHAT));
        assertThat(calls).hasSize(2);assertThat(usage.usage(b).groups().getFirst().feature()).isEqualTo("OFFICIAL_PLACEMENT");
    }
    @Test void migrationESystemConcurrencyIsSharedAcrossOwnersAndReleasedAfterCompletion() throws Exception {
        enabled();migration.systemPool(admin,new SystemPool(true,100,1000000,1,0,0,0));
        var entered=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);providerGate.set(new ProviderGate(entered,release));
        var request=new AiGenerationRequest("Synthetic","Test",64,0.1,null,true,Duration.ofSeconds(8));
        var first=java.util.concurrent.CompletableFuture.supplyAsync(()->resolver.executeBusiness(a,Feature.MENTOR,UUID.randomUUID(),AiTaskType.CHAT,null,request,r->r,Set.of(DataClass.CHAT)));
        try {
            assertThat(entered.await(5,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(()->resolver.executeBusiness(b,Feature.MENTOR,UUID.randomUUID(),AiTaskType.CHAT,null,request,r->r,Set.of(DataClass.CHAT)))
                    .isInstanceOfSatisfying(AiAccessException.class,e->assertThat(e.code()).isEqualTo("SYSTEM_POOL_EXCEEDED"));
        } finally {release.countDown();providerGate.set(null);}
        first.get(5,java.util.concurrent.TimeUnit.SECONDS);
        resolver.executeBusiness(b,Feature.MENTOR,UUID.randomUUID(),AiTaskType.CHAT,null,request,r->r,Set.of(DataClass.CHAT));
        assertThat(calls).hasSize(2);assertThat(usage.usage(a).activeRequests()).isZero();assertThat(usage.usage(b).activeRequests()).isZero();
    }
    @Test void migrationESystemLearningIgnoresAgeButStillRejectsInactiveAccounts() throws Exception {
        enabled();jdbc.update("update student_profiles set date_of_birth=null where user_id=?",a);
        mvc.perform(post(MENTOR).with(actor(a,"student")).contentType("application/json").content(CHAT)).andExpect(status().isOk());
        mvc.perform(get(BASE+"/status/MENTOR").with(actor(a,"student"))).andExpect(status().isOk()).andExpect(jsonPath("$.ready").value(true));
        jdbc.update("update student_profiles set date_of_birth=current_date-interval '16 years' where user_id=?",a);
        mvc.perform(post(MENTOR).with(actor(a,"student")).contentType("application/json").content(CHAT)).andExpect(status().isOk());
        assertThat(calls).hasSize(2);
        jdbc.update("update profiles set is_active=false where id=?",a);
        mvc.perform(post(MENTOR).with(actor(a,"student")).contentType("application/json").content(CHAT)).andExpect(status().isForbidden());
        assertThat(calls).hasSize(2);
    }
}
