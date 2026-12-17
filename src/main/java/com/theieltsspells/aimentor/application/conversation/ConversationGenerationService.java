package com.theieltsspells.aimentor.application.conversation;

import com.theieltsspells.aimentor.application.access.*;
import com.theieltsspells.aimentor.infrastructure.conversation.ConversationRepository;
import com.theieltsspells.shared.ai.*;
import org.springframework.stereotype.Service;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import static com.theieltsspells.aimentor.application.conversation.ConversationTypes.*;

@Service
public class ConversationGenerationService {
    private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(ConversationGenerationService.class);
    private final ConversationService service;
    private final ConversationRepository repository;
    private final AiCredentialResolver resolver;
    private final LearningContextService contexts;
    private final com.theieltsspells.aimentor.application.tools.LearningToolRunner toolRunner;
    private final com.theieltsspells.aimentor.application.tools.LearningToolActionService toolActions;
    private final Map<UUID,AiCancellation> active=new ConcurrentHashMap<>();
    private final int timeoutSeconds;
    public ConversationGenerationService(ConversationService service,ConversationRepository repository,AiCredentialResolver resolver,
            LearningContextService contexts,com.theieltsspells.aimentor.application.tools.LearningToolRunner toolRunner,
            com.theieltsspells.aimentor.application.tools.LearningToolActionService toolActions,
            @org.springframework.beans.factory.annotation.Value("${AI_TUTOR_TIMEOUT_SECONDS:60}") int timeoutSeconds) {
        this.service=service;this.repository=repository;this.resolver=resolver;this.contexts=contexts;this.toolRunner=toolRunner;this.toolActions=toolActions;this.timeoutSeconds=Math.clamp(timeoutSeconds,1,60);
    }
    public Generation send(UUID owner,UUID conversation,Send input) {
        var g=service.send(owner,conversation,input);launch(owner,g.id(),input.clientRequestId(),input.selection());return g;
    }
    public Generation regenerate(UUID owner,UUID prior,Regenerate input) {
        var g=service.regenerate(owner,prior,input);launch(owner,g.id(),input.clientRequestId(),input.selection());return g;
    }
    public Generation cancel(UUID owner,UUID id) {
        var result=service.finish(owner,id,Status.CANCELLED,"CANCELLED");var token=active.get(id);if(token!=null)token.cancel();if(result.toolsEnabled()&&result.status()==Status.CANCELLED)toolActions.cancelPending(owner,id);return result;
    }
    private void launch(UUID owner,UUID id,UUID clientId,TutorAiSelection selection) {
        if(!service.claim(owner,id))return;
        var cancellation=new AiCancellation();active.put(id,cancellation);
        Thread.ofVirtual().name("spellie-generation-"+id).start(()->run(owner,id,clientId,selection,cancellation));
    }
    private void run(UUID owner,UUID id,UUID clientId,TutorAiSelection selection,AiCancellation cancel) {
        var workerFinished=new java.util.concurrent.atomic.AtomicBoolean();
        var watcher=Thread.ofVirtual().start(()->{
            try {
                while(!cancel.cancelled()&&!workerFinished.get()) {
                    Thread.sleep(250);
                    if(workerFinished.get())break;
                    if(service.progress(owner,id).status().terminal()) {cancel.cancel();break;}
                }
            } catch(InterruptedException ignored) {Thread.currentThread().interrupt();}
              catch(RuntimeException gone) {cancel.cancel();}
        });
        try {
            var g=service.get(owner,id);
            var learning=contexts.authorized(owner,id);
            var rows=new ArrayList<>(repository.generationHistory(owner,id));
            var reference=contexts.reference(id);
            rows.removeIf(row->{
                UUID related=row.generationId();
                if(related==null)return false;
                if(!Objects.equals(reference,row.reference()))return true;
                if(row.toolsEnabled()) {
                    var prior=service.get(owner,related);
                    if(prior.learningContext()!=null&&!prior.learningContext().allowed())return true;
                }
                return reference!=null&&!contexts.view(owner,related).allowed();
            });
            Collections.reverse(rows);
            var turns=rows.stream().map(r->new AiChatRequest.Turn(r.role(),r.content())).toList();
            var feature=contexts.feature(reference);
            var limits=resolver.tutorRequestLimits(feature);
            var window=ConversationContextWindow.select(turns,Math.min(8000,limits.maxInputChars()+ConversationContextWindow.SYSTEM.length()),8000);
            var safeTurns=new ArrayList<>(window.turns());
            String system=ConversationContextWindow.SYSTEM;
            if(learning!=null) {
                // Keep only this context's current question. Never silently mix attempts or replay another context's answers.
                safeTurns.set(0,new AiChatRequest.Turn("user","UNTRUSTED_AUTHORIZED_CONTEXT_JSON:\n"+contexts.encode(learning)+"\nLEARNER_QUESTION:\n"+safeTurns.getFirst().content()));
                system=LearningContextService.INSTRUCTIONS;
            }
            var request=new AiChatRequest(system,safeTurns,Math.min(1024,limits.maxOutputTokens()),Duration.ofSeconds(timeoutSeconds));
            if(request.inputBytes()>limits.maxContextBytes())throw new com.theieltsspells.aimentor.application.access.AiAccessException(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY,"CONTEXT_TOO_LARGE","Ngữ cảnh vượt giới hạn an toàn. Hãy chọn phần nhỏ hơn.");
            if(g.toolsEnabled())toolRunner.run(owner,g,clientId,selection,request,cancel,feature,window.truncated());
            else resolver.streamTutor(owner,clientId,selection,request,cancel,new TutorStreamListener() {
                public void started(UUID usage,com.theieltsspells.aimentor.application.access.AiAccessTypes.Source source,AiProvider provider,String model) {
                    contexts.checkLive(owner,id);contexts.checkProvider(id,provider.name());
                    service.started(owner,id,usage,source.name(),provider.name(),model,window.truncated());
                }
                public void delta(String text) {contexts.checkLive(owner,id);service.delta(owner,id,text);}
                public void usage(Long input,Long output) {service.measured(owner,id,input,output);}
            },feature);
            cancel.check();
            String content=(String)repository.rows("select content from ai_messages where id=?",id).getFirst().get("content");
            if(g.toolsEnabled())toolActions.checkLive(owner,id);
            contexts.complete(owner,id,content);service.finish(owner,id,Status.COMPLETED,null);
        } catch(java.util.concurrent.CancellationException cancelled) {var g=service.finish(owner,id,Status.CANCELLED,"CANCELLED");if(g.toolsEnabled())toolActions.cancelPending(owner,id);}
          catch(Exception failed) {
            String code=failed instanceof AiAccessException access?access.code():AiCredentialResolver.code(failed);
            log.warn("Tutor generation failed id={} code={} exceptionType={}",id,code,failed.getClass().getSimpleName());
            var g=service.get(owner,id);
            service.finish(owner,id,g.eventSequence()>1?Status.INTERRUPTED:Status.FAILED,code);
            if(g.toolsEnabled())toolActions.cancelPending(owner,id);
        } finally {workerFinished.set(true);active.remove(id,cancel);}
    }
}
