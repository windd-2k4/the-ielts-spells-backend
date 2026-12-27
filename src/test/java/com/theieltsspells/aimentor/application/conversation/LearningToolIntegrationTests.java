package com.theieltsspells.aimentor.application.conversation;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpExchange;
import com.theieltsspells.aimentor.application.access.*;
import com.theieltsspells.aimentor.application.tools.*;
import com.theieltsspells.progress.TutorVocabularyActions;
import com.theieltsspells.progress.application.StudentVocabularyApplicationService;
import com.theieltsspells.progress.application.VocabularyStudyService;
import com.theieltsspells.progress.application.dto.SaveVocabularyCardRequest;
import com.theieltsspells.shared.ai.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static com.theieltsspells.aimentor.application.conversation.ConversationTypes.*;
import static com.theieltsspells.aimentor.application.access.AiAccessTypes.*;

@TestPropertySource(properties={"AI_TUTOR_TOOLS_ENABLED=true", "AI_TUTOR_NATIVE_TOOL_MODELS=OPENAI:qa-model,GEMINI:qa-model,NVIDIA:qa-model,ANTHROPIC:qa-model"})
class LearningToolIntegrationTests extends AdaptiveTutorIntegrationTests {
    @Autowired LearningToolActionService toolActions;
    @Autowired LearningToolRegistry registry;
    @Autowired LearningToolInvoker toolInvoker;
    @Autowired com.theieltsspells.testing.application.StudentReadingDeliveryService readingDelivery;
    @Autowired com.theieltsspells.testing.application.PracticeBankAccessService practiceBankAccessService;
    @Autowired com.theieltsspells.testing.PlacementAttemptAccess placement;
    @Autowired StudentVocabularyApplicationService notebook;
    @Autowired VocabularyStudyService study;
    @MockitoSpyBean TutorVocabularyActions vocabularyOwner;
    volatile UUID practiceVersion,mistakeAttempt;
    volatile String nativeWord;
    volatile Runnable beforeNativeComplete;

    @BeforeEach void installNativeProvider(org.junit.jupiter.api.TestInfo info) {
        practiceVersion=null;mistakeAttempt=null;nativeWord="resilient";beforeNativeComplete=null;
        boolean nativeCase=info.getTestMethod().map(method->method.getDeclaringClass()==LearningToolIntegrationTests.class
                ||method.getName().equals("serveLearningTools")).orElse(false);
        // Keep the native-chain fixture's original 20s budget; base streaming cases require 2s.
        org.springframework.test.util.ReflectionTestUtils.setField(engine,"timeoutSeconds",nativeCase?20:2);
        if(nativeCase)jdbc.update("update ai_access_provider_approvals set learning_context_enabled=true");
        // Inherited streaming tests must keep their original transport and timeout contract.
        provider.removeContext("/");provider.createContext("/",nativeCase?this::nativeResponse:ordinaryStreamingResponse);
    }
    void nativeResponse(HttpExchange e) throws java.io.IOException {
        try {
            var body=json.readTree(e.getRequestBody().readAllBytes());bodies.add(body);
            credentials.add(Objects.toString(e.getRequestHeaders().getFirst("Authorization"),Objects.toString(e.getRequestHeaders().getFirst("x-goog-api-key"),"")));
            String all=body.path("messages").toString()+body.path("contents");
            String content=body.path("messages").findValuesAsText("content").stream().reduce("",(x,y)->x+"\n"+y);
            if(content.isBlank())content=body.path("contents").toString();
            if(all.contains("QA_PROVIDER_401")){e.sendResponseHeaders(401,-1);return;}
            if(all.contains("QA_PROVIDER_429")){e.getResponseHeaders().set("Retry-After","3");e.sendResponseHeaders(429,-1);return;}
            if(all.contains("QA_PROVIDER_TIMEOUT")){Thread.sleep(22000);return;}
            e.getResponseHeaders().set("Content-Type","text/event-stream");e.sendResponseHeaders(200,0);
            boolean gemini=e.getRequestURI().getPath().contains("streamGenerateContent"),anthropic=e.getRequestURI().getPath().endsWith("/messages");
            if(all.contains("QA_TOOL_SLOW"))Thread.sleep(2000);
            String name=null;Map<String,Object> args=Map.of();
            if(body.has("tools")&&!all.contains("QA_PLAIN_JSON")) {
                if(all.contains("QA_BAD_TOOL"))name="confirm_action";
                else if(all.contains("QA_BAD_ARGUMENTS")){name="save_vocabulary";args=Map.of("word","forged","meaning","x","ownerId",b);}
                else if(all.contains("QA_CROSS_SOURCE")){name="get_question_evidence";args=Map.of("attemptId",mistakeAttempt,"questionKey","q1");}
                else if(all.contains("QA_CHAIN")||all.contains("QA_LOOP")) {
                    if(!content.contains("\"tool\":\"get_adaptive_profile\"")||all.contains("QA_LOOP"))name="get_adaptive_profile";
                    else if(!content.contains("\"tool\":\"search_practice_questions\"")){name="search_practice_questions";args=Map.of("versionId",practiceVersion);}
                    else {name="create_practice_session";args=Map.of("versionId",practiceVersion,"count",20);}
                } else if(all.contains("QA_READ_DUE")){if(!content.contains("\"tool\":\"get_due_flashcards\""))name="get_due_flashcards";}
                else if(all.contains("QA_READ_GOAL")){if(!content.contains("\"tool\":\"get_study_goal\""))name="get_study_goal";}
                else if(all.contains("QA_SEARCH_WORD")){if(!content.contains("\"tool\":\"search_vocabulary\"")){name="search_vocabulary";args=Map.of("query","resilient");}}
                else if(all.contains("QA_REVIEW")){name="create_mistake_review";args=Map.of("attemptId",mistakeAttempt,"questionKey","q1","count",20);}
                else if(all.contains("QA_PRACTICE")){name="create_practice_session";args=Map.of("versionId",practiceVersion,"count",20);}
                else if(all.contains("QA_FLASHCARD")){name="create_flashcard";args=wordArguments();}
                else if(all.contains("QA_SAVE")||all.contains("QA_TOOL_SLOW")){name="save_vocabulary";args=wordArguments();}
            }
            var callback=beforeNativeComplete;beforeNativeComplete=null;if(callback!=null)callback.run();
            if(name!=null) {
                if(gemini)write(e,json.writeValueAsString(Map.of("candidates",List.of(Map.of("content",Map.of("parts",List.of(Map.of("functionCall",Map.of("name",name,"args",args)))),"finishReason","STOP")),"usageMetadata",Map.of("promptTokenCount",12,"candidatesTokenCount",28))));
                else if(anthropic) {
                    write(e,json.writeValueAsString(Map.of("type","message_start","message",Map.of("usage",Map.of("input_tokens",12)))));
                    write(e,json.writeValueAsString(Map.of("type","content_block_start","index",0,"content_block",Map.of("type","tool_use","id","native_one","name",name,"input",Map.of()))));
                    write(e,json.writeValueAsString(Map.of("type","content_block_delta","index",0,"delta",Map.of("type","input_json_delta","partial_json",json.writeValueAsString(args)))));
                    write(e,json.writeValueAsString(Map.of("type","message_delta","delta",Map.of("stop_reason","tool_use"),"usage",Map.of("output_tokens",28))));write(e,"{\"type\":\"message_stop\"}");
                } else {
                    write(e,json.writeValueAsString(Map.of("choices",List.of(Map.of("delta",Map.of("tool_calls",List.of(Map.of("index",0,"id","native_one","type","function","function",Map.of("name",name,"arguments",json.writeValueAsString(args))))))))));
                    write(e,"{\"choices\":[{\"finish_reason\":\"tool_calls\"}],\"usage\":{\"prompt_tokens\":12,\"completion_tokens\":28}}");write(e,"[DONE]");
                }
            } else {
                String text=all.contains("QA_PLAIN_JSON")?"```json\n{\"tool\":\"save_vocabulary\",\"arguments\":{\"word\":\"fake\",\"meaning\":\"fake\"}}\n```":"Đã đọc dữ liệu được phép. Đây là diễn giải AI, không phải kết quả thực hiện thao tác ghi.";
                if(gemini)write(e,json.writeValueAsString(Map.of("candidates",List.of(Map.of("content",Map.of("parts",List.of(Map.of("text",text))),"finishReason","STOP")),"usageMetadata",Map.of("promptTokenCount",12,"candidatesTokenCount",28))));
                else if(anthropic){write(e,json.writeValueAsString(Map.of("type","content_block_delta","delta",Map.of("type","text_delta","text",text))));write(e,"{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"},\"usage\":{\"output_tokens\":28}}");write(e,"{\"type\":\"message_stop\"}");}
                else {write(e,json.writeValueAsString(Map.of("choices",List.of(Map.of("delta",Map.of("content",text))))));write(e,"{\"choices\":[{\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":12,\"completion_tokens\":28}}");write(e,"[DONE]");}
            }
        }catch(Exception closed){transportClosed.incrementAndGet();}finally{e.close();}
    }
    Map<String,Object> wordArguments() {return Map.of("word",nativeWord,"meaning","able to recover after difficulty","example","The learner remained resilient.","partOfSpeech","adjective");}
    Generation toolMessage(UUID conversation,String input) {return engine.send(a,conversation,new Send(UUID.randomUUID(),input,system("qa-model"),LearningContextService.CONSENT,"OPENAI",true));}
    Generation waitTools(UUID id) throws Exception {long deadline=System.nanoTime()+Duration.ofSeconds(25).toNanos();do {var g=service.get(a,id);if(g.status().terminal())return g;Thread.sleep(40);}while(System.nanoTime()<deadline);throw new AssertionError("Native generation did not finish");}
    record Proposed(UUID conversation,UUID generation,LearningAction action) { }
    Proposed propose(String message) throws Exception {
        var c=service.create(a,null);var g=toolMessage(c.id(),message);var done=waitTools(g.id());assertThat(done.status()).as("native generation error %s",done.errorCode()).isEqualTo(Status.COMPLETED);
        var action=toolActions.list(a,g.id()).stream().filter(x->x.classification().equals("WRITE")).findFirst().orElseThrow();return new Proposed(c.id(),g.id(),action);
    }
    int cards() {return jdbc.queryForObject("select count(*) from student_vocabulary where student_id=?",Integer.class,a);}
    int attempts() {return jdbc.queryForObject("select count(*) from test_attempts where student_id=?",Integer.class,a);}
    LearningAction confirm(LearningAction action) {return toolActions.confirm(a,action.id(),new LearningAction.Confirm(UUID.randomUUID(),action.revision()));}

    @Test void toolVocabularyPreviewCancelAndConfirmedOwnerWriteAreRealAndNeverInvokeAnExtraProvider() throws Exception {
        var cancelled=propose("QA_SAVE explain and save resilient");assertThat(cards()).isZero();assertThat(cancelled.action().preview().get("word")).isEqualTo("resilient");
        assertThat(bodies.getLast().path("messages").get(0).path("content").asText()).contains(TutorTopicPolicy.INSTRUCTIONS);
        assertThat(toolActions.cancel(a,cancelled.action().id(),cancelled.action().revision()).status()).isEqualTo("CANCELLED");assertThat(cards()).isZero();
        var proposal=propose("QA_SAVE save after preview");int calls=bodies.size();var result=confirm(proposal.action());
        assertThat(result.status()).isEqualTo("SUCCEEDED");assertThat(result.resourceKind()).isEqualTo("VOCABULARY_CARD");assertThat(cards()).isEqualTo(1);assertThat(bodies).hasSize(calls);
        assertThat(notebook.notebook(a).cards()).singleElement().satisfies(c->{assertThat(c.id()).isEqualTo(result.resourceId());assertThat(c.meaning()).isEqualTo("able to recover after difficulty");});
    }
    @Test void toolFlashcardEntersTheActualNewCardQueueWithoutAnyFsrsRatingOrScheduleWrite() throws Exception {
        var p=propose("QA_FLASHCARD create a flashcard");var saved=confirm(p.action());assertThat(saved.status()).isEqualTo("SUCCEEDED");
        assertThat(study.study(a,null).cards()).anyMatch(c->c.card().id().equals(saved.resourceId())&&c.reviewCount()==0);
        assertThat(jdbc.queryForObject("select count(*) from student_vocabulary_memory m join student_vocabulary v on v.id=m.card_id where v.student_id=?",Integer.class,a)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from student_vocabulary_reviews where student_id=?",Integer.class,a)).isZero();
    }
    @Test void toolExistingWordIsKeptWithoutOverwritingTeacherOrLearnerContent() throws Exception {
        var existing=notebook.addCard(a,new SaveVocabularyCardRequest(null,"resilient","Original meaning","Original example","adjective","Original note","Learner"));
        var p=propose("QA_SAVE save the word again");assertThat(p.action().preview().get("existing")).isEqualTo(true);var result=confirm(p.action());
        assertThat(result.status()).isEqualTo("SUCCEEDED");assertThat(result.resourceId()).isEqualTo(existing.id());assertThat(result.result().get("created")).isEqualTo(false);
        assertThat(notebook.notebook(a).cards()).singleElement().satisfies(c->{assertThat(c.meaning()).isEqualTo("Original meaning");assertThat(c.exampleSentence()).isEqualTo("Original example");assertThat(c.note()).isEqualTo("Original note");});
    }
    @Test void toolPracticePreviewShowsWholeGroupCountAndCommitsARealSelectedAttemptWithoutFakeRecommendation() throws Exception {
        var f=learned();practiceVersion=f.reading().version();String mastery=ownedState(),recommendations=ownedRecommendations();int before=attempts();
        var p=propose("QA_PRACTICE request 20 Reading questions");assertThat(attempts()).isEqualTo(before);assertThat(p.action().preview().get("requestedQuestions")).isEqualTo(20);assertThat(p.action().preview().get("actualQuestions")).isEqualTo(2);
        var result=confirm(p.action());assertThat(result.status()).as(result.errorCode()).isEqualTo("SUCCEEDED");assertThat(attempts()).isEqualTo(before+1);
        assertThat(jdbc.queryForObject("select count(*) from test_attempt_question_selections where attempt_id=?",Integer.class,result.resourceId())).isEqualTo(2);
        assertThat(jdbc.queryForObject("select adaptive_recommendation_id from test_attempts where id=?",UUID.class,result.resourceId())).isNull();
        assertThat(jdbc.queryForObject("select metadata->>'tutorProposalId' from test_attempts where id=?",String.class,result.resourceId())).isEqualTo(p.action().id().toString());
        assertThat(ownedState()).isEqualTo(mastery);assertThat(ownedRecommendations()).isEqualTo(recommendations);
    }
    @Test void toolMistakeReviewUsesReleasedOwnedIncorrectQuestionAndLeavesOldAttemptUntouched() throws Exception {
        var f=learned();mistakeAttempt=f.reading().attempt();String state=ownedState();
        String old=jdbc.queryForObject("select to_jsonb(a)::text from test_attempts a where id=?",String.class,mistakeAttempt);
        var p=propose("QA_REVIEW create a review for my incorrect question");var result=confirm(p.action());assertThat(result.status()).as(result.errorCode()).isEqualTo("SUCCEEDED");
        assertThat(result.result().get("kind")).isEqualTo("MISTAKE_REVIEW");assertThat(result.resourceId()).isNotEqualTo(mistakeAttempt);
        assertThat(jdbc.queryForObject("select to_jsonb(a)::text from test_attempts a where id=?",String.class,mistakeAttempt)).isEqualTo(old);assertThat(ownedState()).isEqualTo(state);
    }
    @Test void toolDoubleAndConcurrentConfirmationsCreateOneResourceAndRetriesReturnTheDurableReceipt() throws Exception {
        var p=propose("QA_SAVE save once under concurrent confirmations");
        try(var pool=Executors.newFixedThreadPool(5)) {
            var calls=new ArrayList<Future<LearningAction>>();for(int i=0;i<5;i++)calls.add(pool.submit(()->confirm(p.action())));
            for(var call:calls)assertThat(call.get(20,TimeUnit.SECONDS).status()).isIn("EXECUTING","SUCCEEDED");
        }
        var receipt=toolActions.get(a,p.action().id());assertThat(receipt.status()).isEqualTo("SUCCEEDED");assertThat(cards()).isEqualTo(1);
        assertThat(confirm(p.action()).resourceId()).isEqualTo(receipt.resourceId());assertThat(cards()).isEqualTo(1);
    }
    @Test void toolOwnerWriteAndSuccessReceiptRollbackTogetherThenRequireANewPreviewForRetry() throws Exception {
        var p=propose("QA_SAVE controlled transaction failure");
        doAnswer(call->{call.callRealMethod();throw new IllegalStateException("Controlled QA failure after owner insert");}).when(vocabularyOwner).save(eq(a),any(),nullable(UUID.class));
        var failed=confirm(p.action());assertThat(failed.status()).isEqualTo("FAILED");assertThat(cards()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from student_vocabulary_topics where student_id=?",Integer.class,a)).isZero();
        reset(vocabularyOwner);var revised=toolActions.edit(a,failed.id(),new LearningAction.Edit(failed.revision(),json.valueToTree(wordArguments())));assertThat(confirm(revised).status()).isEqualTo("SUCCEEDED");assertThat(cards()).isEqualTo(1);
    }
    @Test void toolRevisedProposalInvalidatesTheOldConfirmationAndUsesNewCanonicalArguments() throws Exception {
        var p=propose("QA_SAVE edit a preview before confirmation");var args=json.valueToTree(wordArguments());((com.fasterxml.jackson.databind.node.ObjectNode)args).put("word","adaptable");
        var revised=toolActions.edit(a,p.action().id(),new LearningAction.Edit(p.action().revision(),args));assertThat(revised.id()).isNotEqualTo(p.action().id());
        assertThatThrownBy(()->confirm(p.action())).isInstanceOf(RuntimeException.class);assertThat(cards()).isZero();
        assertThat(confirm(revised).status()).isEqualTo("SUCCEEDED");assertThat(notebook.notebook(a).cards().getFirst().term()).isEqualTo("adaptable");
    }
    @Test void toolExpiredCancelledAndUnknownExecutingOutcomesNeverExecuteAutomatically() throws Exception {
        var p=propose("QA_SAVE expiry");jdbc.update("update ai_tool_actions set expires_at=now()-interval '1 minute' where id=?",p.action().id());
        assertThat(toolActions.get(a,p.action().id()).status()).isEqualTo("EXPIRED");assertThatThrownBy(()->confirm(p.action())).isInstanceOf(RuntimeException.class);assertThat(cards()).isZero();
        var uncertain=propose("QA_SAVE simulate a process crash after claim");
        jdbc.update("update ai_tool_actions set status='EXECUTING',confirmed_at=now(),execution_token=?,lease_until=now()-interval '1 minute' where id=?",UUID.randomUUID(),uncertain.action().id());
        var state=toolActions.get(a,uncertain.action().id());assertThat(state.status()).isEqualTo("REQUIRES_RECONCILIATION");assertThatThrownBy(()->confirm(state)).isInstanceOf(RuntimeException.class);assertThat(cards()).isZero();
    }
    @Test void toolCrossUserProposalAndTeacherAuthorityCannotConfirmOrReadPrivateArguments() throws Exception {
        var p=propose("QA_SAVE owner isolated");
        mvc.perform(get(BASE+"/tool-actions/"+p.action().id()).with(actor(b,"student"))).andExpect(status().isNotFound());
        mvc.perform(post(BASE+"/tool-actions/"+p.action().id()+"/confirm").with(actor(b,"student")).contentType("application/json").content(json.writeValueAsString(new LearningAction.Confirm(UUID.randomUUID(),0)))).andExpect(status().isNotFound());
        mvc.perform(post(BASE+"/tool-actions/"+p.action().id()+"/confirm").with(actor(a,"teacher")).contentType("application/json").content(json.writeValueAsString(new LearningAction.Confirm(UUID.randomUUID(),0)))).andExpect(status().isForbidden());assertThat(cards()).isZero();
    }
    @Test void toolAllowlistAndArgumentSchemaRejectModelForgedConfirmationOwnerAndPriority() throws Exception {
        for(String text:List.of("QA_BAD_TOOL","QA_BAD_ARGUMENTS")) {var c=service.create(a,null);var done=waitTools(toolMessage(c.id(),text).id());assertThat(done.status()).isNotEqualTo(Status.COMPLETED);assertThat(done.errorCode()).isIn("TOOL_NOT_ALLOWED","TOOL_ARGUMENTS_INVALID");}
        assertThat(cards()).isZero();
    }
    @Test void toolOrdinaryMarkdownJsonNeverDispatchesAndRegenerateDoesNotCreateNewActions() throws Exception {
        var c=service.create(a,null);var plain=waitTools(toolMessage(c.id(),"QA_PLAIN_JSON").id());assertThat(plain.status()).isEqualTo(Status.COMPLETED);assertThat(toolActions.list(a,plain.id())).isEmpty();assertThat(cards()).isZero();
        var p=propose("QA_SAVE then regenerate only the explanation");int before=jdbc.queryForObject("select count(*) from ai_tool_actions where owner_id=?",Integer.class,a);
        var next=engine.regenerate(a,p.generation(),new Regenerate(UUID.randomUUID(),system("qa-model"),LearningContextService.CONSENT,"OPENAI"));assertThat(waitTools(next.id()).status()).isEqualTo(Status.COMPLETED);assertThat(next.toolsEnabled()).isFalse();
        assertThat(jdbc.queryForObject("select count(*) from ai_tool_actions where owner_id=?",Integer.class,a)).isEqualTo(before);assertThat(cards()).isZero();assertThat(bodies.getLast().has("tools")).isFalse();
    }
    @Test void toolReadCallsUseActualOwnerDataAndOnlyInferenceConsumesProviderUsage() throws Exception {
        notebook.addCard(a,new SaveVocabularyCardRequest(null,"resilient","stored meaning",null,null,null,"Learner"));
        var c=service.create(a,null);var g=waitTools(toolMessage(c.id(),"QA_READ_DUE show my due queue").id());assertThat(g.status()).as(g.errorCode()).isEqualTo(Status.COMPLETED);
        var read=toolActions.list(a,g.id());assertThat(read).singleElement().satisfies(x->{assertThat(x.classification()).isEqualTo("READ");assertThat(x.status()).isEqualTo("SUCCEEDED");assertThat(x.result().toString()).contains("resilient");});
        assertThat(bodies).hasSize(2);assertThat(jdbc.queryForObject("select count(*) from ai_tool_inferences where generation_id=?",Integer.class,g.id())).isEqualTo(2);assertThat(g.inputTokens()).isEqualTo(24);assertThat(g.outputTokens()).isEqualTo(56);
        assertThat(jdbc.queryForObject("select count(*) from student_vocabulary_memory m join student_vocabulary v on v.id=m.card_id where v.student_id=?",Integer.class,a)).isZero();
    }
    @Test void toolNativeMultiStepChainPinsCredentialSourceAndIsBoundedWithoutAutonomousWrites() throws Exception {
        var f=learned();practiceVersion=f.reading().version();var c=service.create(a,null);var g=waitTools(toolMessage(c.id(),"QA_CHAIN analyze and propose a practice").id());
        assertThat(g.status()).as("error=%s rounds=%s action output bytes=%s",g.errorCode(),bodies.size(),jdbc.queryForList("select tool_name,octet_length(result::text) bytes from ai_tool_actions where generation_id=?",g.id())).isEqualTo(Status.COMPLETED);assertThat(bodies).hasSize(3);
        assertThat(toolActions.list(a,g.id())).hasSize(3).filteredOn(x->x.classification().equals("WRITE")).singleElement().satisfies(x->assertThat(x.status()).isEqualTo("AWAITING_CONFIRMATION"));
        assertThat(jdbc.queryForObject("select count(distinct source) from ai_usage_attempts where request_id in(select usage_request_id from ai_tool_inferences where generation_id=?)",Integer.class,g.id())).isEqualTo(1);
        var other=service.create(a,null);var limited=waitTools(toolMessage(other.id(),"QA_LOOP keep requesting the same read").id());assertThat(limited.errorCode()).isEqualTo("TOOL_LOOP_LIMIT");assertThat(jdbc.queryForObject("select count(*) from ai_tool_inferences where generation_id=?",Integer.class,limited.id())).isEqualTo(3);
    }
    @Test void toolSourceWithdrawalAndActiveExamBlockConfirmationAndReplayBeforeAnyWrite() throws Exception {
        var f=learned();practiceVersion=f.reading().version();var p=propose("QA_PRACTICE source publication is checked again");int before=attempts();
        jdbc.update("update tests set status='DRAFT' where current_published_version_id=?",practiceVersion);assertThatThrownBy(()->confirm(p.action())).isInstanceOf(RuntimeException.class);assertThat(attempts()).isEqualTo(before);
        jdbc.update("update tests set status='PUBLISHED' where current_published_version_id=?",practiceVersion);var next=propose("QA_PRACTICE active root test");jdbc.update("update test_attempts set status='IN_PROGRESS' where id=?",f.reading().attempt());
        assertThatThrownBy(()->confirm(next.action())).isInstanceOf(RuntimeException.class);assertThat(attempts()).isEqualTo(before);
    }
    @Test void toolConsentApprovalUnsupportedModelQuotaAndProviderFailuresKeepHybridPolicy() throws Exception {
        var c=service.create(a,null);
        assertThatThrownBy(()->engine.send(a,c.id(),new Send(UUID.randomUUID(),"QA_SAVE",system("qa-model"),null,null,true))).isInstanceOf(AiAccessException.class);
        jdbc.update("update ai_access_provider_approvals set learning_context_enabled=false");var denied=waitTools(toolMessage(c.id(),"QA_SAVE").id());assertThat(denied.status()).isNotEqualTo(Status.COMPLETED);assertThat(bodies).isEmpty();
        jdbc.update("update ai_access_provider_approvals set learning_context_enabled=true");
        for(String marker:List.of("QA_PROVIDER_401","QA_PROVIDER_429")){var chat=service.create(a,null);var fail=waitTools(toolMessage(chat.id(),marker).id());assertThat(fail.errorCode()).isIn("INVALID_CREDENTIAL","PROVIDER_RATE_LIMITED");}
        jdbc.update("update ai_access_configuration set daily_requests=1");var quota=service.create(a,null);assertThat(waitTools(toolMessage(quota.id(),"QA_SAVE").id()).errorCode()).isEqualTo("SYSTEM_QUOTA_EXCEEDED");assertThat(cards()).isZero();
    }
    @Test void toolStreamingStopDoesNotCreateAnUnconfirmedDomainWrite() throws Exception {
        var c=service.create(a,null);var g=toolMessage(c.id(),"QA_TOOL_SLOW");long deadline=System.nanoTime()+Duration.ofSeconds(5).toNanos();while(bodies.isEmpty()&&System.nanoTime()<deadline)Thread.sleep(20);
        assertThat(engine.cancel(a,g.id()).status()).isEqualTo(Status.CANCELLED);Thread.sleep(200);assertThat(cards()).isZero();assertThat(toolActions.list(a,g.id())).noneMatch(x->x.status().equals("SUCCEEDED")&&x.classification().equals("WRITE"));
    }
    @Test void toolPersonalCredentialSourceIsUsedAndConfirmationDoesNotCallTheProviderAgain() throws Exception {
        connections.save(a,AiProvider.OPENAI,new SaveConnection("personal-native-canary",0));connections.preference(a,new PreferenceUpdate(Feature.TUTOR,Source.PERSONAL,AiProvider.OPENAI,CONSENT_VERSION));
        jdbc.update("update ai_feature_access_policies set policy='PERSONAL_PREFERRED' where feature='TUTOR'");var c=service.create(a,null);
        var g=engine.send(a,c.id(),new Send(UUID.randomUUID(),"QA_SAVE personal",new TutorAiSelection(Source.PERSONAL,AiProvider.OPENAI,"qa-model"),LearningContextService.CONSENT,"OPENAI",true));
        assertThat(waitTools(g.id()).source()).isEqualTo("PERSONAL");assertThat(credentials).singleElement().asString().contains("personal-native-canary");
        var action=toolActions.list(a,g.id()).getFirst();int calls=bodies.size();assertThat(confirm(action).status()).isEqualTo("SUCCEEDED");assertThat(bodies).hasSize(calls);
        assertThat(jdbc.queryForObject("select coalesce(jsonb_agg(to_jsonb(a)),'[]')::text from ai_tool_action_audit a where action_id=?",String.class,action.id())).doesNotContain("personal-native-canary");
    }
    @Test void toolAllRegisteredReadsUseActualOwnerFacadesAndDoNotChangeLearningState() throws Exception {
        var f=learned();notebook.addCard(a,new SaveVocabularyCardRequest(null,"resilient","Original meaning",null,null,null,"Learner"));
        int before=attempts();String states=ownedState(),recommendations=ownedRecommendations();
        for(var definition:registry.inventory())if(definition.classification().equals("READ")) {
            Map<String,Object> arguments=switch(definition.id()) {
                case "get_question_evidence"->Map.of("attemptId",f.reading().attempt(),"questionKey","q1");
                case "get_knowledge_component"->Map.of("componentCode",f.code());
                case "search_practice_questions"->Map.of("versionId",f.reading().version());
                default->Map.of();
            };
            var result=toolInvoker.read(a,definition.id(),registry.validate(definition.id(),json.valueToTree(arguments)));
            assertThat(result.output()).as(definition.id()).isNotEmpty();assertThat(json.writeValueAsBytes(result.output()).length).as(definition.id()).isLessThanOrEqualTo(definition.maxOutputBytes());
            for(var source:result.sources())toolInvoker.check(a,source);
        }
        assertThat(attempts()).isEqualTo(before);assertThat(cards()).isEqualTo(1);assertThat(ownedState()).isEqualTo(states);assertThat(ownedRecommendations()).isEqualTo(recommendations);assertThat(bodies).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from student_vocabulary_reviews where student_id=?",Integer.class,a)).isZero();
    }
    @Test void toolChangedAndDeletedReadSourcesMaskHistoryAndNeverReplayPrivateOldData() throws Exception {
        var card=notebook.addCard(a,new SaveVocabularyCardRequest(null,"resilient","private-original-meaning",null,null,null,"Learner"));
        var c=service.create(a,null);var g=waitTools(toolMessage(c.id(),"QA_SEARCH_WORD Find my word.").id());assertThat(g.status()).isEqualTo(Status.COMPLETED);
        var action=toolActions.list(a,g.id()).getFirst();notebook.addCard(a,new SaveVocabularyCardRequest(null,"resilient","updated-meaning",null,null,null,"Learner"));
        assertThat(toolActions.get(a,action.id()).freshness()).isEqualTo("STALE");assertThat(toolActions.get(a,action.id()).result()).isEmpty();
        assertThat(service.get(a,g.id()).learningContext().freshness()).isEqualTo("STALE");assertThatThrownBy(()->service.requireReplay(a,g.id())).isInstanceOf(LearningContextService.SnapshotChanged.class);
        var fresh=waitTools(engine.regenerate(a,g.id(),new Regenerate(UUID.randomUUID(),system("qa-model"),LearningContextService.CONSENT,"OPENAI")).id());assertThat(fresh.status()).isEqualTo(Status.COMPLETED);assertThat(fresh.toolsEnabled()).isFalse();assertThat(bodies.getLast().toString()).doesNotContain("private-original-meaning");
        notebook.deleteCard(a,card.id());assertThat(toolActions.get(a,action.id()).freshness()).isEqualTo("DENIED");assertThat(service.get(a,g.id()).learningContext().freshness()).isEqualTo("DENIED");
        assertThatThrownBy(()->engine.regenerate(a,g.id(),new Regenerate(UUID.randomUUID(),system("qa-model"),LearningContextService.CONSENT,"OPENAI"))).isInstanceOf(RuntimeException.class);
    }
    @Test void toolCredentialRotationStopsContinuationAndPreventsConfirmWithoutFallback() throws Exception {
        var connection=connections.save(a,AiProvider.OPENAI,new SaveConnection("personal-before-rotation",0));connections.preference(a,new PreferenceUpdate(Feature.TUTOR,Source.PERSONAL,AiProvider.OPENAI,CONSENT_VERSION));jdbc.update("update ai_feature_access_policies set policy='PERSONAL_PREFERRED' where feature='TUTOR'");
        var c=service.create(a,null);var selected=new TutorAiSelection(Source.PERSONAL,AiProvider.OPENAI,"qa-model");
        // Even renewed consent for the replacement key must not change the pin of an in-flight chain.
        beforeNativeComplete=()->{connections.save(a,AiProvider.OPENAI,new SaveConnection("personal-after-rotation",connection.revision()));connections.preference(a,new PreferenceUpdate(Feature.TUTOR,Source.PERSONAL,AiProvider.OPENAI,CONSENT_VERSION));};
        var failed=waitTools(engine.send(a,c.id(),new Send(UUID.randomUUID(),"QA_READ_DUE",selected,LearningContextService.CONSENT,"OPENAI",true)).id());
        assertThat(failed.errorCode()).isEqualTo("CREDENTIAL_CHANGED");assertThat(bodies).hasSize(1);assertThat(credentials.getFirst()).contains("personal-before-rotation");assertThat(cards()).isZero();
        var other=service.create(a,null);var proposal=waitTools(engine.send(a,other.id(),new Send(UUID.randomUUID(),"QA_SAVE",selected,LearningContextService.CONSENT,"OPENAI",true)).id());assertThat(proposal.status()).isEqualTo(Status.COMPLETED);
        var action=toolActions.list(a,proposal.id()).getFirst();var revision=connections.get(a).connections().stream().filter(x->x.provider()==AiProvider.OPENAI).findFirst().orElseThrow().revision();
        connections.save(a,AiProvider.OPENAI,new SaveConnection("personal-rotated-again",revision));int calls=bodies.size();assertThat(toolActions.get(a,action.id()).canConfirm()).isFalse();assertThatThrownBy(()->confirm(action)).isInstanceOf(RuntimeException.class);assertThat(cards()).isZero();assertThat(bodies).hasSize(calls);
    }
    @Test void toolUnsupportedNativeModelLeavesOrdinaryChatAvailableAndDoesNotReserveInference() throws Exception {
        var c=service.create(a,null);var g=waitTools(engine.send(a,c.id(),new Send(UUID.randomUUID(),"QA_SAVE",system("qa-slow"),LearningContextService.CONSENT,"OPENAI",true)).id());
        assertThat(g.errorCode()).isEqualTo("TOOL_MODEL_NOT_SUPPORTED");assertThat(bodies).isEmpty();assertThat(jdbc.queryForObject("select count(*) from ai_usage_requests where owner_id=?",Integer.class,a)).isZero();
        var regular=service.create(a,null);assertThat(waitTools(send(regular.id(),"Explain a word.","qa-slow").id()).status()).isEqualTo(Status.COMPLETED);assertThat(cards()).isZero();
    }
    @Test void toolAnalysisRawAttemptReferencesBecomeDeniedWhenTheirPublicationIsWithdrawn() throws Exception {
        var f=learned();var read=toolInvoker.read(a,"get_recent_attempts",json.createObjectNode());
        assertThat(read.output().toString()).contains(f.reading().attempt().toString());
        for(var source:read.sources())toolInvoker.check(a,source);
        jdbc.update("update tests set status='DRAFT' where id=?",f.reading().test());
        assertThatThrownBy(()->toolInvoker.check(a,read.sources().getFirst())).isInstanceOf(com.theieltsspells.shared.application.ResourceNotFoundException.class);
        assertThatThrownBy(()->toolInvoker.refresh(a,read.sources())).isInstanceOf(com.theieltsspells.shared.application.ResourceNotFoundException.class);
    }
    @Test void toolCreatedMicroPracticeUsesActualHumanSubmissionPipelineAndCannotBePlacementOrFullResume() throws Exception {
        var f=learned();practiceVersion=f.reading().version();var p=propose("QA_PRACTICE I want a practice");var result=confirm(p.action());assertThat(result.status()).isEqualTo("SUCCEEDED");
        var accessCode=practiceBankAccessService.create(
                new com.theieltsspells.testing.application.dto.PracticeBankAccessDtos.CreateCodeRequest(
                        "Tutor integration", "INTERNAL", null, 1), a);
        practiceBankAccessService.redeem(accessCode.code(), a);
        UUID id=result.resourceId();assertThatThrownBy(()->placement.requireOwned(id,a,practiceVersion,"READING")).isInstanceOf(com.theieltsspells.shared.application.ResourceNotFoundException.class);
        readingDelivery.resumeAttempt(id,a,"PRACTICE");readingDelivery.saveResponses(id,new com.theieltsspells.testing.application.dto.SaveReadingResponsesRequest(List.of(
                new com.theieltsspells.testing.application.dto.SaveReadingResponseItem("q1",json.valueToTree(Map.of("value","TRUE")),1),new com.theieltsspells.testing.application.dto.SaveReadingResponseItem("q2",json.valueToTree(Map.of("value","FALSE")),1))),a);
        var graded=readingDelivery.submit(id,a);assertThat(graded.questions()).hasSize(2);assertThat(graded.resultVisible()).isTrue();
        assertThat(readingDelivery.submit(id,a).questions()).hasSize(2);
        var full=readingDelivery.startOrResumeSelfPractice(practiceVersion,a);assertThat(full.attemptId()).isNotEqualTo(id);
        assertThat(jdbc.queryForObject("select metadata->>'tutorProposalId' from test_attempts where id=?",String.class,full.attemptId())).isNull();
    }
    @Test void toolDeletedConversationLeavesCreatedVocabularyAndDurableReceiptIntact() throws Exception {
        var p=propose("QA_SAVE save then remove chat");var result=confirm(p.action());service.delete(a,p.conversation());
        assertThat(cards()).isEqualTo(1);assertThat(toolActions.get(a,p.action().id()).resourceId()).isEqualTo(result.resourceId());
        assertThat(jdbc.queryForObject("select generation_id from ai_tool_actions where id=?",UUID.class,p.action().id())).isNull();
    }
}
