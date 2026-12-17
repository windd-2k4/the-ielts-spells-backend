package com.theieltsspells.aimentor.application.access;

import com.theieltsspells.aimentor.infrastructure.access.AiAccessRepository;
import com.theieltsspells.shared.ai.AiRouteAttempt;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.UUID;
import static com.theieltsspells.aimentor.application.access.AiAccessTypes.*;

@Service
public class AiUsageService {
    private static final String TODAY=" created_at >= (date_trunc('day',now() at time zone 'UTC') at time zone 'UTC') ";
    private final AiAccessRepository repository;
    public AiUsageService(AiAccessRepository repository) { this.repository=repository; }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public UUID reserve(UUID owner,FeaturePolicy policy,UUID clientId,Source source,long tokens) {
        if(source==Source.SYSTEM)reserveSystemPool(policy.feature(),tokens);
        repository.lockUsageOwner(owner);
        repository.update("update ai_usage_requests set status='EXPIRED',error_code='REQUEST_TIMEOUT',completed_at=now() where owner_id=? and status='RESERVED' and expires_at<=now()",owner);
        if(repository.count("select count(*) from ai_usage_requests where owner_id=? and feature=? and client_request_id=?",owner,policy.feature().name(),clientId)>0)
            throw new AiAccessException(HttpStatus.CONFLICT,"DUPLICATE_REQUEST","Yêu cầu này đã được ghi nhận. Không gọi AI lần nữa.");
        var c=repository.configuration(true);
        long requests=repository.count("select count(*) from ai_usage_requests where owner_id=? and "+TODAY,owner);
        long featureRequests=repository.count("select count(*) from ai_usage_requests where owner_id=? and feature=? and "+TODAY,owner,policy.feature().name());
        long used=repository.count("select coalesce(sum(reserved_tokens),0) from ai_usage_requests where owner_id=? and "+TODAY,owner);
        long active=repository.count("select count(*) from ai_usage_requests where owner_id=? and status='RESERVED' and expires_at>now()",owner);
        long remainingOfficialRequests=0,remainingOfficialTokens=0;
        if(!policy.feature().official()) {
            long officialRequests=repository.count("select count(*) from ai_usage_requests where owner_id=? and feature in (select feature from ai_feature_access_policies where official) and "+TODAY,owner);
            long officialTokens=repository.count("select coalesce(sum(reserved_tokens),0) from ai_usage_requests where owner_id=? and feature in (select feature from ai_feature_access_policies where official) and "+TODAY,owner);
            remainingOfficialRequests=Math.max(0,c.officialReservedRequests()-officialRequests);
            remainingOfficialTokens=Math.max(0,c.officialReservedTokens()-officialTokens);
        }
        if(requests>=c.dailyRequests()-remainingOfficialRequests || featureRequests>=policy.dailyRequests() || tokens>c.dailyTokens()-remainingOfficialTokens-used || active>=c.concurrentRequests())
            throw new AiAccessException(HttpStatus.TOO_MANY_REQUESTS,source==Source.PERSONAL?"PERSONAL_QUOTA_EXCEEDED":"SYSTEM_QUOTA_EXCEEDED",
                    "Đã chạm giới hạn sử dụng AI của Smart IELTS. Vui lòng thử lại sau.");
        var id=UUID.randomUUID();
        repository.update("insert into ai_usage_requests(id,owner_id,feature,client_request_id,source,status,reserved_tokens,expires_at) values (?,?,?,?,?,'RESERVED',?,now()+interval '2 minutes')",
                id,owner,policy.feature().name(),clientId,source.name(),tokens);
        return id;
    }
    private void reserveSystemPool(Feature feature,long tokens) {
        // Shared lock precedes owner lock everywhere; it is released before provider I/O.
        repository.rows("select id from ai_system_pool where id=1 for update");
        var pool=repository.rows("select * from ai_system_pool where id=1").getFirst();
        if(!Boolean.TRUE.equals(pool.get("enabled")))return;
        repository.update("update ai_usage_requests set status='EXPIRED',error_code='REQUEST_TIMEOUT',completed_at=now() where source='SYSTEM' and status='RESERVED' and expires_at<=now()");
        long requests=repository.count("select count(*) from ai_usage_requests where source='SYSTEM' and "+TODAY);
        long used=repository.count("select coalesce(sum(reserved_tokens),0) from ai_usage_requests where source='SYSTEM' and "+TODAY);
        long active=repository.count("select count(*) from ai_usage_requests where source='SYSTEM' and status='RESERVED' and expires_at>now()");
        boolean assessment=feature==Feature.ASSIGNMENT_EVALUATION||feature==Feature.OFFICIAL_PLACEMENT;
        long reservedRequests=0,reservedTokens=0;
        if(!assessment) {
            long assessmentRequests=repository.count("select count(*) from ai_usage_requests where source='SYSTEM' and feature in ('ASSIGNMENT_EVALUATION','OFFICIAL_PLACEMENT') and "+TODAY);
            long assessmentTokens=repository.count("select coalesce(sum(reserved_tokens),0) from ai_usage_requests where source='SYSTEM' and feature in ('ASSIGNMENT_EVALUATION','OFFICIAL_PLACEMENT') and "+TODAY);
            reservedRequests=Math.max(0,((Number)pool.get("assessment_reserved_requests")).longValue()-assessmentRequests);
            reservedTokens=Math.max(0,((Number)pool.get("assessment_reserved_tokens")).longValue()-assessmentTokens);
        }
        if(requests>=((Number)pool.get("daily_requests")).longValue()-reservedRequests
                ||tokens>((Number)pool.get("daily_tokens")).longValue()-reservedTokens-used
                ||active>=((Number)pool.get("concurrent_requests")).longValue())
            throw new AiAccessException(HttpStatus.TOO_MANY_REQUESTS,"SYSTEM_POOL_EXCEEDED","Nguồn AI hệ thống đã chạm hạn mức nội bộ. Vui lòng thử lại sau.");
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void claimBusiness(UUID owner,Feature feature,UUID businessId) {
        repository.lockUsageOwner(owner);
        if(repository.update("insert into ai_business_executions(owner_id,feature,business_request_id) values (?,?,?) on conflict do nothing",owner,feature.name(),businessId)!=1)
            throw new AiAccessException(HttpStatus.CONFLICT,"DUPLICATE_REQUEST","Yêu cầu này đã được ghi nhận. Không gọi AI lần nữa.");
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public UUID reserveInference(UUID owner,FeaturePolicy policy,UUID businessId,int sequence,Source source,long tokens,int retryIndex,long timeoutSeconds) {
        var id=reserve(owner,policy,UUID.randomUUID(),source,tokens);
        repository.update("update ai_usage_requests set business_request_id=?,inference_sequence=?,retry_index=?,expires_at=now()+make_interval(secs=>?) where id=?",
                businessId,sequence,retryIndex,Math.clamp(timeoutSeconds,1,3600)+5,id);
        return id;
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void finishInference(UUID owner,UUID id,Source source,UUID credential,long version,AiRouteAttempt attempt,boolean valid) {
        String outcome=attempt.failure()!=null?AiCredentialResolver.code(attempt.failure()):valid?"COMPLETED":"INVALID_RESPONSE";
        recordAttempt(id,source,credential,version,attempt,outcome);
        complete(owner,id,credential,version,"COMPLETED".equals(outcome)?null:outcome,source);
        var result=attempt.result();
        if(result!=null&&result.inputTokens()!=null&&result.outputTokens()!=null)
            repository.update("update ai_usage_requests set reserved_tokens=? where id=?",Math.max(0,result.inputTokens())+Math.max(0,result.outputTokens()),id);
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void attempt(UUID id,Source source,UUID credential,long version,AiRouteAttempt attempt) {
        recordAttempt(id,source,credential,version,attempt,attempt.failure()==null?"COMPLETED":AiCredentialResolver.code(attempt.failure()));
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void streamAttempt(UUID id,Source source,UUID credential,long version,AiRouteAttempt attempt,String outcome) {
        recordAttempt(id,source,credential,version,attempt,outcome==null?"COMPLETED":outcome);
    }
    private void recordAttempt(UUID id,Source source,UUID credential,long version,AiRouteAttempt attempt,String outcome) {
        var result=attempt.result();
        repository.update("""
                insert into ai_usage_attempts(request_id,provider,model,source,credential_id,input_tokens,output_tokens,outcome,latency_ms)
                values (?,?,?,?,?,?,?,?,?)
                """,id,attempt.provider().name(),attempt.model(),source.name(),credential,
                result==null?null:result.inputTokens(),result==null?null:result.outputTokens(),
                outcome,attempt.latencyMs());
        if(credential!=null) {
            String code="COMPLETED".equals(outcome)?null:outcome;
            repository.update("update ai_personal_connections set checked_at=now(),last_used_at=now(),state=?,last_error=? where id=? and credential_version=? and enabled",
                    code==null?"CONNECTED":"INVALID_CREDENTIAL".equals(code)?"INVALID_CREDENTIAL":"ERROR",code,credential,version);
        }
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void complete(UUID owner,UUID requestId,UUID credential,long version,String error) {
        complete(owner,requestId,credential,version,error,null);
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void complete(UUID owner,UUID requestId,UUID credential,long version,String error,Source source) {
        repository.update("update ai_usage_requests set status=?,source=coalesce(?,source),error_code=?,completed_at=now() where id=? and owner_id=? and status='RESERVED'",
                error==null?"COMPLETED":"FAILED",source==null?null:source.name(),error,requestId,owner);
        if(credential!=null) repository.update("""
                update ai_personal_connections set checked_at=now(),last_used_at=now(),state=?,last_error=?
                where id=? and owner_id=? and credential_version=? and enabled
                """,error==null?"CONNECTED":"INVALID_CREDENTIAL".equals(error)?"INVALID_CREDENTIAL":"ERROR",error,credential,owner,version);
    }
    @Transactional(readOnly=true)
    public Usage usage(UUID owner) {
        var c=repository.configuration(true);
        return new Usage(repository.count("select count(*) from ai_usage_requests where owner_id=? and "+TODAY,owner),
                repository.count("select coalesce(sum(reserved_tokens),0) from ai_usage_requests where owner_id=? and "+TODAY,owner),
                repository.count("select count(*) from ai_usage_requests where owner_id=? and status='RESERVED' and expires_at>now()",owner),
                c.dailyRequests(),c.dailyTokens(),c.concurrentRequests(),"UTC",repository.usageGroups(owner,1));
    }
}
