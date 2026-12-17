package com.theieltsspells.aimentor.application.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.theieltsspells.aimentor.application.access.*;
import com.theieltsspells.aimentor.application.access.AiAccessTypes.Feature;
import com.theieltsspells.aimentor.application.conversation.LearningContextService;
import com.theieltsspells.aimentor.infrastructure.conversation.ConversationRepository;
import com.theieltsspells.aimentor.infrastructure.conversation.LearningActionRepository;
import com.theieltsspells.shared.ai.*;
import com.theieltsspells.shared.application.ConflictException;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;

/** Confirmation is a student HTTP operation; the model can only create proposals. */
@Service
@RequiredArgsConstructor
public class LearningToolActionService {
    private final LearningToolRegistry registry;
    private final LearningToolInvoker invoker;
    private final LearningActionRepository actions;
    private final ConversationRepository conversations;
    private final LearningContextService contexts;
    private final AiCredentialResolver resolver;
    private final PlatformTransactionManager transactions;
    private static final Set<String> TERMINAL=Set.of("SUCCEEDED","FAILED","CANCELLED","EXPIRED","REQUIRES_RECONCILIATION");

    public void consent(UUID owner,UUID generation) {
        var row=generation(owner,generation);requireOwner(owner);
        if(!registry.enabled()||!Boolean.TRUE.equals(row.get("tool_calling_enabled"))||!LearningContextService.CONSENT.equals(row.get("tool_consent_version"))||row.get("tool_consent_provider")==null)
            throw new AiAccessException(HttpStatus.FORBIDDEN,"CONTEXT_CONSENT_REQUIRED","Xác nhận gửi dữ liệu học tập tới nhà cung cấp trước khi dùng công cụ.");
        contexts.checkLive(owner,generation);
    }
    public void provider(UUID owner,UUID generation,AiProvider provider) {
        var row=generation(owner,generation);consent(owner,generation);
        if(!provider.name().equals(row.get("tool_consent_provider"))||!Boolean.TRUE.equals(actions.rows("select exists(select 1 from ai_access_provider_approvals where provider=? and enabled and learning_context_enabled) allowed",provider.name()).getFirst().get("allowed")))
            throw new AiAccessException(HttpStatus.FORBIDDEN,"LEARNING_DATA_NOT_APPROVED","Nhà cung cấp chưa được đồng ý xử lý dữ liệu học tập.");
    }
    public LearningAction dispatch(UUID owner,UUID generation,String callKey,AiToolCall call,AiCredentialResolver.TutorPin pin) {
        long started=System.nanoTime();
        var definition=registry.require(call.name());var args=registry.validate(call.name(),call.arguments());
        provider(owner,generation,pin.provider());checkLive(owner,generation);
        return tx(definition.classification().equals("READ"),definition.timeoutMs(),()->{
            actions.rows("select id from ai_generations where id=? and owner_id=? for update",generation,owner);
            var g=generation(owner,generation);
            if(!"STREAMING".equals(g.get("status")))throw new java.util.concurrent.CancellationException();
            var existing=actions.rows("select id from ai_tool_actions where generation_id=? and call_key=?",generation,callKey);
            if(!existing.isEmpty())return view(owner,actions.owned(owner,(UUID)existing.getFirst().get("id"),false));
            List<LearningToolInvoker.Source> sources=new ArrayList<>();
            var ref=contexts.reference(generation);if(ref!=null)sources.add(invoker.contextSource(owner,ref));
            Map<String,Object> preview;Map<String,Object> prepared=null;Map<String,Object> result=null;String resourceRevision=null;
            boolean write=definition.classification().equals("WRITE");
            if(write) {
                for(var prior:actions.generation(owner,generation))if(prior.get("classification").equals("READ"))sources.addAll(actions.sources(prior));
                var target=invoker.prepare(owner,call.name(),args);sources.addAll(target.sources());preview=target.preview();prepared=target.privateData();resourceRevision=target.resourceRevision();
            } else {
                var read=invoker.read(owner,call.name(),args);sources.addAll(read.sources());
                result=Map.of("tool",call.name(),"data",read.output(),"source","AUTHORIZED_OWNER_SERVICE","limitation","Dữ liệu nguồn có giới hạn; không phải thông báo hoàn tất thao tác ghi.");
                if(bytes(result)>definition.maxOutputBytes())throw LearningToolRegistry.error("CONTEXT_TOO_LARGE","Kết quả công cụ quá dài. Hãy chọn phạm vi nhỏ hơn.");
                preview=Map.of("source","AUTHORIZED_OWNER_SERVICE");
            }
            sources=deduplicate(sources);if(sources.size()>8)throw limit();
            if(bytes(preview)>8192||bytes(sources)>14000)throw LearningToolRegistry.error("CONTEXT_TOO_LARGE","Nguồn thao tác vượt giới hạn; hãy thu nhỏ phạm vi.");
            // Only the AI tables are written for Read tools. Domain facades remain read-only.
            actions.rows("select user_id from student_profiles where user_id=? for update",owner);
            long daily=((Number)actions.rows("select count(*) total from ai_tool_actions where owner_id=? and created_at>=now()-interval '24 hours'",owner).getFirst().get("total")).longValue();
            if(daily>=200||actions.generation(owner,generation).size()>=6)throw limit();
            String digest=hash(args);
            if(write) {
                var duplicate=actions.rows("select id from ai_tool_actions where generation_id=? and tool_name=? and arguments_digest=? and status in ('AWAITING_CONFIRMATION','EXECUTING','SUCCEEDED')",generation,call.name(),digest);
                if(!duplicate.isEmpty())return view(owner,actions.owned(owner,(UUID)duplicate.getFirst().get("id"),false));
                if(((Number)actions.rows("select count(*) total from ai_tool_actions where generation_id=? and classification='WRITE'",generation).getFirst().get("total")).intValue()>=2)throw limit();
            }
            UUID id=UUID.randomUUID();
            actions.update("""
                    insert into ai_tool_actions(id,owner_id,conversation_id,generation_id,call_key,tool_name,schema_version,
                      classification,arguments,arguments_digest,source_snapshots,prepared,preview,resource_revision,status,
                      source,provider,model,feature,credential_id,credential_version,result,expires_at,finished_at)
                    values (?,?,?,?,?,?,1,?,cast(? as jsonb),?,cast(? as jsonb),cast(? as jsonb),cast(? as jsonb),?,?,
                      ?,?,?,?,?,?,cast(? as jsonb),now()+interval '10 minutes',case when ? then now() else null end)
                    """,id,owner,g.get("conversation_id"),generation,callKey,call.name(),definition.classification(),actions.encode(args),digest,
                    actions.encode(sources),prepared==null?null:actions.encode(prepared),actions.encode(preview),resourceRevision,write?"AWAITING_CONFIRMATION":"SUCCEEDED",
                    pin.source().name(),pin.provider().name(),pin.model(),contexts.feature(ref).name(),pin.credentialId(),pin.credentialVersion(),result==null?null:actions.encode(result),!write);
            actions.audit(id,write?"PROPOSED":"READ_SUCCEEDED",null,(System.nanoTime()-started)/1_000_000);
            return view(owner,actions.owned(owner,id,false));
        });
    }
    public List<LearningAction> list(UUID owner,UUID generation) {
        conversations.generation(owner,generation,false);requireOwner(owner);
        return actions.generation(owner,generation).stream().map(row->get(owner,(UUID)row.get("id"))).toList();
    }
    public LearningAction get(UUID owner,UUID id) {
        requireOwner(owner);
        return tx(false,5000,()->{
            var row=actions.owned(owner,id,false);String state=(String)row.get("status");
            boolean expired=state.equals("AWAITING_CONFIRMATION")&&!time(row,"expires_at").isAfter(Instant.now());
            boolean unknown=state.equals("EXECUTING")&&time(row,"lease_until")!=null&&time(row,"lease_until").isBefore(Instant.now());
            if((expired||unknown)&&!actions.rows("select id from ai_tool_actions where id=? and owner_id=? for update skip locked",id,owner).isEmpty())
                transition(id,state,expired?"EXPIRED":"REQUIRES_RECONCILIATION",expired?"PROPOSAL_EXPIRED":"EXECUTION_OUTCOME_UNKNOWN",null);
            return view(owner,actions.owned(owner,id,false));
        });
    }
    public LearningAction confirm(UUID owner,UUID id,LearningAction.Confirm input) {
        requireOwner(owner);
        UUID token=UUID.randomUUID();
        boolean claimed=tx(false,10000,()->{
            var row=actions.owned(owner,id,true);String state=(String)row.get("status");
            if(state.equals("SUCCEEDED")||state.equals("EXECUTING"))return false;
            pending(row,input.revision());requireExecutable(owner,row);checkSources(owner,actions.sources(row));
            if(!time(row,"expires_at").isAfter(Instant.now()))throw error("PROPOSAL_EXPIRED","Đề xuất đã hết hạn. Hãy tạo bản xem trước mới.");
            var definition=registry.require((String)row.get("tool_name"));
            var args=registry.validate(definition.id(),actions.node(row,"arguments_json"));
            var current=invoker.prepare(owner,definition.id(),args);
            if(!Objects.equals(row.get("resource_revision"),current.resourceRevision()))throw new LearningContextService.SnapshotChanged();
            if(!actions.rows("select id from ai_tool_actions where owner_id=? and confirmation_request_id=? and id<>?",owner,input.requestId(),id).isEmpty())throw error("CONFIRMATION_REUSED","Mã xác nhận đã dùng cho thao tác khác.");
            actions.update("update ai_tool_actions set status='EXECUTING',revision=revision+1,confirmation_request_id=?,confirmed_at=now(),execution_token=?,lease_until=now()+interval '30 seconds' where id=?",input.requestId(),token,id);
            actions.audit(id,"CONFIRMED",null,null);return true;
        });
        if(!claimed)return get(owner,id);
        long started=System.nanoTime();
        try {
            tx(false,10000,()->{
                var row=actions.owned(owner,id,true);
                if(!row.get("status").equals("EXECUTING")||!token.equals(row.get("execution_token")))throw error("EXECUTION_STATE_CHANGED","Trạng thái thao tác đã thay đổi; hãy tải lại.");
                requireExecutable(owner,row);checkSources(owner,actions.sources(row));
                var args=registry.validate((String)row.get("tool_name"),actions.node(row,"arguments_json"));
                var current=invoker.prepare(owner,(String)row.get("tool_name"),args);
                if(!Objects.equals(current.resourceRevision(),row.get("resource_revision")))throw new LearningContextService.SnapshotChanged();
                var result=invoker.execute(owner,id,(String)row.get("tool_name"),args,actions.node(row,"prepared_json"));
                if(bytes(result.data())>8192)throw error("TOOL_OUTPUT_TOO_LARGE","Kết quả thao tác vượt giới hạn an toàn.");
                actions.update("update ai_tool_actions set status='SUCCEEDED',revision=revision+1,result=cast(? as jsonb),resource_kind=?,resource_id=?,finished_at=now(),lease_until=null where id=? and status='EXECUTING' and execution_token=?",actions.encode(result.data()),result.kind(),result.id(),id,token);
                actions.audit(id,"SUCCEEDED",null,(System.nanoTime()-started)/1_000_000);return null;
            });
        } catch(RuntimeException failed) {
            String code=failed instanceof com.theieltsspells.shared.application.CodedApiException coded?coded.code():failed instanceof ResourceNotFoundException?"RESOURCE_UNAVAILABLE":failed instanceof ConflictException?"PROPOSAL_STALE":"TOOL_EXECUTION_FAILED";
            tx(false,5000,()->{
                var row=actions.owned(owner,id,true);
                if(row.get("status").equals("EXECUTING")&&token.equals(row.get("execution_token")))transition(id,"EXECUTING","FAILED",code,(System.nanoTime()-started)/1_000_000);
                return null;
            });
        }
        return get(owner,id);
    }
    public LearningAction cancel(UUID owner,UUID id,long revision) {
        requireOwner(owner);return tx(false,5000,()->{
            var row=actions.owned(owner,id,true);
            if(row.get("status").equals("CANCELLED"))return view(owner,row);
            pending(row,revision);transition(id,"AWAITING_CONFIRMATION","CANCELLED","LEARNER_CANCELLED",null);
            return view(owner,actions.owned(owner,id,false));
        });
    }
    public LearningAction edit(UUID owner,UUID id,LearningAction.Edit input) {
        requireOwner(owner);return tx(false,10000,()->{
            var old=actions.owned(owner,id,true);
            if(old.get("classification").equals("READ")||old.get("status").equals("EXECUTING")||old.get("status").equals("SUCCEEDED")||old.get("status").equals("REQUIRES_RECONCILIATION")||((Number)old.get("revision")).longValue()!=input.revision())throw error("PROPOSAL_CHANGED","Không thể sửa đề xuất này. Hãy tải lại trạng thái.");
            requireExecutable(owner,old);var args=registry.validate((String)old.get("tool_name"),input.arguments());
            if(((Number)actions.rows("select count(*) total from ai_tool_actions where generation_id=?",old.get("generation_id")).getFirst().get("total")).intValue()>=8)throw limit();
            var sources=invoker.refresh(owner,actions.sources(old));var target=invoker.prepare(owner,(String)old.get("tool_name"),args);sources=deduplicate(merge(sources,target.sources()));
            if(sources.size()>8||bytes(sources)>14000||bytes(target.preview())>8192)throw error("CONTEXT_TOO_LARGE","Bản xem trước vượt giới hạn an toàn.");
            if(old.get("status").equals("AWAITING_CONFIRMATION"))transition(id,"AWAITING_CONFIRMATION","CANCELLED","REPLACED_BY_NEW_PREVIEW",null);
            UUID next=UUID.randomUUID();
            actions.update("""
                    insert into ai_tool_actions(id,owner_id,conversation_id,generation_id,call_key,tool_name,schema_version,classification,
                      arguments,arguments_digest,source_snapshots,prepared,preview,resource_revision,status,source,provider,model,feature,
                      credential_id,credential_version,expires_at,supersedes_id)
                    values (?,?,?,?,?,?,1,'WRITE',cast(? as jsonb),?,cast(? as jsonb),cast(? as jsonb),cast(? as jsonb),?,
                      'AWAITING_CONFIRMATION',?,?,?,?,?,?,now()+interval '10 minutes',?)
                    """,next,owner,old.get("conversation_id"),old.get("generation_id"),"edited-"+next,old.get("tool_name"),actions.encode(args),hash(args),actions.encode(sources),actions.encode(target.privateData()),actions.encode(target.preview()),target.resourceRevision(),old.get("source"),old.get("provider"),old.get("model"),old.get("feature"),old.get("credential_id"),old.get("credential_version"),id);
            actions.audit(next,"REVISED_PREVIEW",null,null);return view(owner,actions.owned(owner,next,false));
        });
    }
    public void checkLive(UUID owner,UUID generation) {requireOwner(owner);for(var row:actions.generation(owner,generation))if(row.get("classification").equals("READ"))checkSources(owner,actions.sources(row));}
    public void requireRegenerable(UUID owner,UUID generation) {
        for(var row:actions.generation(owner,generation))if(row.get("classification").equals("READ"))invoker.refresh(owner,actions.sources(row));
    }
    public LearningContextService.Pinned visibility(UUID owner,UUID generation,LearningContextService.Pinned core) {
        if(core!=null&&!core.allowed()&&core.freshness().equals("DENIED"))return core;
        try {checkLive(owner,generation);return core;}
        catch(LearningContextService.SnapshotChanged changed){return new LearningContextService.Pinned(null,List.of(new LearningContextService.Block("LIMITATION_NOTICE","SYSTEM","Nguồn công cụ đã cập nhật; nội dung cũ được ẩn. Hãy gửi yêu cầu mới từ dữ liệu hiện tại.",null)),false,"STALE");}
        catch(ResourceNotFoundException denied){return new LearningContextService.Pinned(null,List.of(new LearningContextService.Block("LIMITATION_NOTICE","SYSTEM","Nguồn công cụ không còn được phép xem; nội dung phản hồi được ẩn.",null)),false,"DENIED");}
    }
    public void cancelPending(UUID owner,UUID generation) {tx(false,5000,()->{for(var row:actions.generation(owner,generation))if(row.get("status").equals("AWAITING_CONFIRMATION"))transition((UUID)row.get("id"),"AWAITING_CONFIRMATION","CANCELLED","GENERATION_STOPPED",null);return null;});}
    public List<LearningToolInvoker.Source> sourceReferences(UUID owner,UUID generation) {var result=new ArrayList<LearningToolInvoker.Source>();for(var row:actions.generation(owner,generation))if(row.get("classification").equals("READ"))result.addAll(actions.sources(row));return deduplicate(result);}
    public List<Map<String,Object>> topics(UUID owner) {requireOwner(owner);return invoker.topics(owner);}
    public void inference(UUID owner,UUID generation,int round,AiCredentialResolver.TutorRun run) {
        generation(owner,generation);
        actions.update("insert into ai_tool_inferences(generation_id,round,usage_request_id,input_tokens,output_tokens) values (?,?,?,?,?)",generation,round,run.usageRequestId(),run.result().inputTokens(),run.result().outputTokens());
    }

    private LearningAction view(UUID owner,Map<String,Object> row) {
        String freshness="CURRENT";boolean visible=true;
        try {checkSources(owner,actions.sources(row));}
        catch(LearningContextService.SnapshotChanged changed){freshness="STALE";visible=false;}
        catch(ResourceNotFoundException denied){freshness="DENIED";visible=false;}
        String state=(String)row.get("status");boolean write=row.get("classification").equals("WRITE");
        Map<String,Object> result=actions.object(row,"result_json");
        if(!visible&&!write)result=Map.of();
        boolean canConfirm=visible&&write&&state.equals("AWAITING_CONFIRMATION")&&time(row,"expires_at").isAfter(Instant.now());
        if(canConfirm)try{
            requireExecutable(owner,row);
            var current=invoker.prepare(owner,(String)row.get("tool_name"),registry.validate((String)row.get("tool_name"),actions.node(row,"arguments_json")));
            if(!Objects.equals(current.resourceRevision(),row.get("resource_revision"))){freshness="STALE";visible=false;canConfirm=false;}
        }catch(ResourceNotFoundException denied){freshness="DENIED";visible=false;canConfirm=false;}catch(RuntimeException disallowed){canConfirm=false;}
        return new LearningAction((UUID)row.get("id"),(UUID)row.get("generation_id"),(String)row.get("tool_name"),((Number)row.get("schema_version")).intValue(),(String)row.get("classification"),state,((Number)row.get("revision")).longValue(),time(row,"expires_at"),visible?actions.object(row,"preview_json"):Map.of(),freshness.equals("DENIED")?null:actions.node(row,"arguments_json"),result,(String)row.get("resource_kind"),(UUID)row.get("resource_id"),(String)row.get("error_code"),freshness,canConfirm,time(row,"confirmed_at"),time(row,"finished_at"));
    }
    private void requireExecutable(UUID owner,Map<String,Object> row) {
        var tool=registry.require((String)row.get("tool_name"));if(!tool.classification().equals("WRITE"))throw error("TOOL_NOT_ALLOWED","Thao tác không cần xác nhận ghi.");
        if(row.get("generation_id")==null||row.get("conversation_id")==null)throw new ResourceNotFoundException("Hội thoại của đề xuất đã bị xóa.");
        var generation=generation(owner,(UUID)row.get("generation_id"));
        if(!"COMPLETED".equals(generation.get("status"))||Boolean.TRUE.equals(generation.get("archived")))throw error("GENERATION_NOT_READY","Chờ phản hồi hoàn tất và mở lại hội thoại trước khi xác nhận.");
        if(!Boolean.TRUE.equals(generation.get("tool_calling_enabled"))||!LearningContextService.CONSENT.equals(generation.get("tool_consent_version"))||!Objects.equals(generation.get("tool_consent_provider"),row.get("provider")))throw AiAccessException.denied();
        if(!registry.enabled()||!Boolean.TRUE.equals(actions.rows("select exists(select 1 from ai_access_provider_approvals where provider=? and enabled and learning_context_enabled) allowed",row.get("provider")).getFirst().get("allowed")))throw AiAccessException.denied();
        resolver.requireToolPin(owner,Feature.valueOf((String)row.get("feature")),pin(row));
    }
    private AiCredentialResolver.TutorPin pin(Map<String,Object> row) {return new AiCredentialResolver.TutorPin(AiAccessTypes.Source.valueOf((String)row.get("source")),AiProvider.valueOf((String)row.get("provider")),(String)row.get("model"),(UUID)row.get("credential_id"),((Number)row.get("credential_version")).longValue());}
    private Map<String,Object> generation(UUID owner,UUID generation) {var rows=actions.rows("select g.*,c.archived from ai_generations g join ai_conversations c on c.id=g.conversation_id where g.id=? and g.owner_id=? and c.owner_id=?",generation,owner,owner);if(rows.isEmpty())throw new ResourceNotFoundException("Không tìm thấy phản hồi của bạn.");return rows.getFirst();}
    private void requireOwner(UUID owner) {if(actions.rows("select s.user_id from student_profiles s join profiles p on p.id=s.user_id where s.user_id=? and p.is_active",owner).isEmpty())throw new ResourceNotFoundException("Tài khoản học viên không còn khả dụng.");}
    private void checkSources(UUID owner,List<LearningToolInvoker.Source> sources) {boolean changed=false;for(var source:sources)try{invoker.check(owner,source);}catch(LearningContextService.SnapshotChanged stale){changed=true;}if(changed)throw new LearningContextService.SnapshotChanged();}
    private void pending(Map<String,Object> row,long revision) {if(!row.get("classification").equals("WRITE")||!row.get("status").equals("AWAITING_CONFIRMATION")||((Number)row.get("revision")).longValue()!=revision)throw error("PROPOSAL_CHANGED","Đề xuất không còn chờ xác nhận hoặc đã thay đổi.");}
    private void transition(UUID id,String from,String to,String code,Long duration) {if(actions.update("update ai_tool_actions set status=?,revision=revision+1,error_code=?,finished_at=now(),lease_until=null where id=? and status=?",to,code,id,from)==1)actions.audit(id,to,code,duration);}
    private <T>T tx(boolean read,int millis,Supplier<T> work) {var template=new TransactionTemplate(transactions);template.setTimeout(Math.max(1,millis/1000));if(read)template.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);/* AI logging is intentional for reads. */return template.execute(status->work.get());}
    private List<LearningToolInvoker.Source> deduplicate(List<LearningToolInvoker.Source> sources) {var unique=new LinkedHashMap<String,LearningToolInvoker.Source>();sources.forEach(s->unique.put(actions.encode(s),s));return new ArrayList<>(unique.values());}
    private List<LearningToolInvoker.Source> merge(List<LearningToolInvoker.Source> a,List<LearningToolInvoker.Source> b) {var result=new ArrayList<>(a);result.addAll(b);return result;}
    private int bytes(Object value) {return actions.encode(value).getBytes(StandardCharsets.UTF_8).length;}
    private String hash(Object value) {try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(actions.encode(value).getBytes(StandardCharsets.UTF_8)));}catch(Exception invalid){throw new IllegalStateException("Cannot encode action arguments");}}
    private Instant time(Map<String,Object> row,String key) {Object value=row.get(key);return value==null?null:value instanceof Timestamp stamp?stamp.toInstant():((java.time.OffsetDateTime)value).toInstant();}
    private AiAccessException error(String code,String message) {return new AiAccessException(HttpStatus.CONFLICT,code,message);}
    private AiAccessException limit() {return new AiAccessException(HttpStatus.TOO_MANY_REQUESTS,"TOOL_LOOP_LIMIT","Đã đạt giới hạn thao tác học tập. Hãy gửi yêu cầu nhỏ hơn.");}
}
