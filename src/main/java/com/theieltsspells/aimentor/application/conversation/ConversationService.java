package com.theieltsspells.aimentor.application.conversation;

import com.theieltsspells.aimentor.application.access.AiAccessException;
import com.theieltsspells.aimentor.infrastructure.conversation.ConversationRepository;
import com.theieltsspells.shared.application.ConflictException;
import com.theieltsspells.shared.web.PageResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import static com.theieltsspells.aimentor.application.conversation.ConversationTypes.*;

@Service
public class ConversationService {
    private final ConversationRepository repository;
    private final LearningContextService contexts;
    private final com.theieltsspells.aimentor.application.tools.LearningToolActionService tools;
    public ConversationService(ConversationRepository repository,LearningContextService contexts,com.theieltsspells.aimentor.application.tools.LearningToolActionService tools) {this.repository=repository;this.contexts=contexts;this.tools=tools;}
    @Transactional
    public Conversation create(UUID owner,String title) {
        if(repository.rows("select s.user_id from student_profiles s join profiles p on p.id=s.user_id where s.user_id=? and p.is_active",owner).isEmpty())throw AiAccessException.denied();
        repository.rows("select user_id from student_profiles where user_id=? for update",owner);
        long count=((Number)repository.rows("select count(*) total from ai_conversations where owner_id=?",owner).getFirst().get("total")).longValue();
        if(count>=500)throw new AiAccessException(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS,"SYSTEM_QUOTA_EXCEEDED","Bạn đã đạt giới hạn 500 hội thoại. Hãy xóa hội thoại không còn cần thiết.");
        var id=UUID.randomUUID();repository.update("insert into ai_conversations(id,owner_id,title) values (?,?,?)",id,owner,title==null||title.isBlank()?"Cuộc trò chuyện mới":title.strip());
        return repository.owned(owner,id,false);
    }
    @Transactional(readOnly=true)
    public PageResponse<Conversation> list(UUID owner,String query,boolean archived,int page,int size) {
        var content=repository.list(owner,query,archived,page,size);long total=repository.count(owner,query,archived);int pages=(int)((total+size-1)/size);
        return new PageResponse<>(content,page,size,total,pages,page==0,page+1>=pages);
    }
    @Transactional
    public Conversation change(UUID owner,UUID id,Update input) {
        repository.owned(owner,id,true);
        if(input.archived()&&!repository.rows("select id from ai_generations where conversation_id=? and status in ('PENDING','STREAMING')",id).isEmpty())throw new ConflictException("Hãy dừng phản hồi trước khi lưu trữ.");
        if(repository.update("update ai_conversations set title=?,archived=?,revision=revision+1,updated_at=now() where id=? and owner_id=? and revision=?",
                input.title().strip(),input.archived(),id,owner,input.revision())!=1)throw new ConflictException("Hội thoại đã thay đổi. Vui lòng tải lại.");
        return repository.owned(owner,id,false);
    }
    @Transactional
    public void delete(UUID owner,UUID id) {
        repository.owned(owner,id,true);
        if(!repository.rows("select id from ai_generations where conversation_id=? and status in ('PENDING','STREAMING')",id).isEmpty())throw new ConflictException("Hãy dừng phản hồi trước khi xóa.");
        repository.update("delete from ai_conversations where id=? and owner_id=?",id,owner);
    }
    @Transactional
    public History history(UUID owner,UUID id,long before) {
        interruptStale(owner);
        var c=repository.owned(owner,id,false);var messages=repository.messages(owner,id,before,60);
        boolean earlier=!messages.isEmpty()&&!repository.rows("select id from ai_messages where conversation_id=? and position<? limit 1",id,messages.getFirst().position()).isEmpty();
        var safe=messages.stream().map(m->{
            var g=m.generation()==null?null:decorate(owner,m.generation());
            boolean allowed=g==null||g.learningContext()==null||g.learningContext().allowed();
            boolean stale=g!=null&&g.learningContext()!=null&&"STALE".equals(g.learningContext().freshness());
            if(g==null)for(var row:repository.rows("select id from ai_generations where user_message_id=?",m.id())) {
                var view=learningView(owner,repository.generation(owner,(UUID)row.get("id"),false));if(view!=null&&!view.allowed()){allowed=false;stale=stale||"STALE".equals(view.freshness());}
            }
            return new Message(m.id(),m.role(),allowed?m.content():stale?"Dữ liệu Adaptive đã cập nhật; nội dung cũ được ẩn. Regenerate để dùng dữ liệu mới.":"Nội dung ngữ cảnh không còn được phép xem.",m.feedback(),m.position(),m.createdAt(),g);
        }).toList();
        com.theieltsspells.shared.application.TutorLearningContext.Context current=null;
        try {current=contexts.resolve(owner,contexts.current(owner,id));}catch(com.theieltsspells.shared.application.ResourceNotFoundException revoked) {
            current=new com.theieltsspells.shared.application.TutorLearningContext.Context(1,contexts.current(owner,id),"Ngữ cảnh không còn được phép xem","DENIED","UNAVAILABLE",0,"",Map.of(),List.of(),List.of("Gỡ ngữ cảnh hoặc chọn tài nguyên đang được phép xem."));
        }
        return new History(c,safe,earlier,current);
    }
    @Transactional
    public Generation send(UUID owner,UUID conversation,Send input) {
        interruptStale(owner);var c=repository.owned(owner,conversation,true);
        String hash=hash(conversation+"|send|"+input.text()+"|"+input.selection()+"|"+contexts.encode(contexts.current(owner,conversation))+"|"+input.learningConsentVersion()+"|"+input.learningConsentProvider()+"|"+input.toolsEnabled());
        var duplicate=duplicate(owner,input.clientRequestId(),hash);if(duplicate!=null)return duplicate;
        requireWritable(c);var user=UUID.randomUUID();
        repository.update("insert into ai_messages(id,conversation_id,role,content) values (?,?,'user',?)",user,conversation,input.text());
        if(c.title().equals("Cuộc trò chuyện mới"))repository.update("update ai_conversations set title=? where id=?",input.text().strip().substring(0,Math.min(60,input.text().strip().length())),conversation);
        if(input.toolsEnabled()&&(!LearningContextService.CONSENT.equals(input.learningConsentVersion())||input.learningConsentProvider()==null))throw new AiAccessException(org.springframework.http.HttpStatus.FORBIDDEN,"CONTEXT_CONSENT_REQUIRED","Xác nhận gửi dữ liệu học tập tới nhà cung cấp trước khi dùng công cụ.");
        var g=insertGeneration(owner,conversation,user,input.clientRequestId(),hash,null,input.toolsEnabled(),input.learningConsentVersion(),input.learningConsentProvider());
        contexts.pin(owner,g.id(),contexts.current(owner,conversation),input.learningConsentVersion(),input.learningConsentProvider());return g;
    }
    @Transactional
    public Generation regenerate(UUID owner,UUID previous,Regenerate input) {
        interruptStale(owner);var prior=repository.generation(owner,previous,false);var c=repository.owned(owner,prior.conversationId(),true);
        String hash=hash(prior.conversationId()+"|regenerate|"+previous+"|"+input.selection()+"|"+input.learningConsentVersion()+"|"+input.learningConsentProvider());
        var duplicate=duplicate(owner,input.clientRequestId(),hash);if(duplicate!=null)return duplicate;
        requireWritable(c);if(!prior.status().terminal())throw new ConflictException("Phản hồi vẫn đang tạo.");
        if(contexts.isAdaptive(contexts.reference(previous))&&!Objects.equals(contexts.reference(previous),contexts.current(owner,c.id())))throw new ConflictException("Chọn lại ngữ cảnh Adaptive của phản hồi trước khi tạo lại.");
        contexts.requireRegenerable(owner,previous);
        if(prior.toolsEnabled())tools.requireRegenerable(owner,previous);
        var g=insertGeneration(owner,c.id(),prior.userMessageId(),input.clientRequestId(),hash,previous,false,null,null);
        contexts.pin(owner,g.id(),contexts.reference(previous),input.learningConsentVersion(),input.learningConsentProvider());contexts.regenerationNotice(previous,g.id());return g;
    }
    private Generation insertGeneration(UUID owner,UUID conversation,UUID user,UUID request,String hash,UUID parent,boolean toolMode,String consent,String consentProvider) {
        var id=UUID.randomUUID();repository.update("insert into ai_messages(id,conversation_id,role) values (?,?,'assistant')",id,conversation);
        repository.update("insert into ai_generations(id,conversation_id,owner_id,user_message_id,client_request_id,request_hash,parent_generation_id,status,tool_calling_enabled,tool_consent_version,tool_consent_provider) values (?,?,?,?,?,?,?,'PENDING',?,?,?)",id,conversation,owner,user,request,hash,parent,toolMode,toolMode?consent:null,toolMode?consentProvider:null);
        repository.update("update ai_conversations set updated_at=now(),revision=revision+1 where id=?",conversation);
        return repository.generation(owner,id,false);
    }
    private Generation duplicate(UUID owner,UUID client,String hash) {
        var existing=repository.rows("select id,request_hash from ai_generations where owner_id=? and client_request_id=?",owner,client);
        if(existing.isEmpty())return null;
        if(!hash.equals(existing.getFirst().get("request_hash")))throw new ConflictException("Mã yêu cầu đã được dùng với nội dung khác.");
        return repository.generation(owner,(UUID)existing.getFirst().get("id"),false);
    }
    private void requireWritable(Conversation c) {
        if(c.archived())throw new ConflictException("Hội thoại đang lưu trữ. Hãy khôi phục trước khi gửi.");
        long count=((Number)repository.rows("select count(*) total from ai_messages where conversation_id=?",c.id()).getFirst().get("total")).longValue();
        if(count>=1000)throw new AiAccessException(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS,"SYSTEM_QUOTA_EXCEEDED","Hội thoại đã đạt giới hạn tin nhắn. Hãy tạo hội thoại mới.");
        if(!repository.rows("select id from ai_generations where conversation_id=? and status in ('PENDING','STREAMING')",c.id()).isEmpty())throw new ConflictException("Hãy chờ hoặc dừng phản hồi đang tạo.");
    }
    @Transactional
    public Generation get(UUID owner,UUID id) {interruptStale(owner);return decorate(owner,repository.generation(owner,id,false));}
    /** Poll status/sequence without rebuilding learning-context cards. Event reads still recheck live access. */
    @Transactional
    public Generation progress(UUID owner,UUID id) {interruptStale(owner);return repository.generation(owner,id,false);}
    private LearningContextService.Pinned learningView(UUID owner,Generation g) {var core=contexts.view(owner,g.id());return g.toolsEnabled()?tools.visibility(owner,g.id(),core):core;}
    private Generation decorate(UUID owner,Generation g) {return new Generation(g.id(),g.conversationId(),g.userMessageId(),g.status(),g.source(),g.provider(),g.model(),g.usageRequestId(),g.inputTokens(),g.outputTokens(),g.contextTruncated(),g.errorCode(),g.eventSequence(),g.createdAt(),g.finishedAt(),learningView(owner,g),g.toolsEnabled());}
    @Transactional
    public boolean claim(UUID owner,UUID id) {
        var g=repository.generation(owner,id,true);if(g.status()!=Status.PENDING)return false;
        return repository.update("update ai_generations set status='STREAMING' where id=? and status='PENDING'",id)==1;
    }
    @Transactional
    public void started(UUID owner,UUID id,UUID usage,String source,String provider,String model,boolean truncated) {
        var g=repository.generation(owner,id,true);if(g.status().terminal())throw new java.util.concurrent.CancellationException();
        repository.update("update ai_generations set source=?,provider=?,model=?,usage_request_id=?,context_truncated=? where id=?",source,provider,model,usage,truncated,id);
        repository.event(id,"started",Map.of("source",source,"provider",provider,"model",model,"contextTruncated",truncated));
    }
    @Transactional
    public void delta(UUID owner,UUID id,String delta) {
        var g=repository.generation(owner,id,true);if(g.status().terminal())throw new java.util.concurrent.CancellationException();
        if(g.eventSequence()>4096)throw new com.theieltsspells.shared.ai.AiProviderException(com.theieltsspells.shared.ai.AiProviderException.Kind.INVALID_RESPONSE,"AI stream event limit exceeded");
        repository.update("update ai_messages set content=content||? where id=?",delta,id);repository.event(id,"delta",Map.of("text",delta));
    }
    @Transactional
    public void measured(UUID owner,UUID id,Long input,Long output) {
        var g=repository.generation(owner,id,true);if(g.status().terminal())return;
        if((input!=null||output!=null)&&Objects.equals(g.inputTokens(),input)&&Objects.equals(g.outputTokens(),output))return;
        repository.update("update ai_generations set input_tokens=?,output_tokens=? where id=?",input,output,id);
        var data=new HashMap<String,Object>();data.put("inputTokens",input);data.put("outputTokens",output);repository.event(id,"usage",data);
    }
    @Transactional
    public Generation finish(UUID owner,UUID id,Status status,String code) {
        var g=repository.generation(owner,id,true);if(g.status().terminal())return g;
        repository.update("update ai_generations set status=?,error_code=?,finished_at=now() where id=?",status.name(),code,id);
        repository.event(id,status.name().toLowerCase(Locale.ROOT),code==null?Map.of("status",status.name()):Map.of("status",status.name(),"code",code));
        repository.update("update ai_conversations set updated_at=now() where id=?",g.conversationId());
        return repository.generation(owner,id,false);
    }
    @Transactional
    public void feedback(UUID owner,UUID message,Feedback input) {
        var g=repository.generation(owner,message,false);
        if(g.status()!=Status.COMPLETED)throw new ConflictException("Chỉ đánh giá phản hồi đã hoàn thành.");
        repository.update("update ai_messages set feedback=? where id=?",input.value(),message);
    }
    @Transactional(readOnly=true)
    public List<Event> events(UUID owner,UUID id,long after) {var g=repository.generation(owner,id,false);contexts.checkLive(owner,id);if(g.toolsEnabled())tools.checkLive(owner,id);return repository.events(id,after);}
    @Transactional(readOnly=true)
    public void requireReplay(UUID owner,UUID id) {var g=repository.generation(owner,id,false);contexts.checkLive(owner,id);if(g.toolsEnabled())tools.checkLive(owner,id);}
    @Transactional
    public void interruptStale(UUID owner) {
        var stale=repository.rows("select id from ai_generations where owner_id=? and status in ('PENDING','STREAMING') and created_at<now()-interval '90 seconds' for update",owner);
        for(var row:stale) {
            UUID id=(UUID)row.get("id");
            repository.update("update ai_generations set status='INTERRUPTED',error_code='REQUEST_TIMEOUT',finished_at=now() where id=?",id);
            repository.event(id,"interrupted",Map.of("status","INTERRUPTED","code","REQUEST_TIMEOUT"));
            repository.update("update ai_usage_requests set status='EXPIRED',error_code='REQUEST_TIMEOUT',completed_at=now() where id=(select usage_request_id from ai_generations where id=?) and status='RESERVED'",id);
        }
    }
    private String hash(String value) {try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException("Cannot hash request");}}
}
