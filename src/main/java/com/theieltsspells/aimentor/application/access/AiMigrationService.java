package com.theieltsspells.aimentor.application.access;

import com.theieltsspells.aimentor.infrastructure.access.AiAccessRepository;
import com.theieltsspells.shared.ai.*;
import com.theieltsspells.shared.application.ConflictException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.net.URI;
import java.util.*;
import static com.theieltsspells.aimentor.application.access.AiAccessTypes.*;
import static com.theieltsspells.aimentor.application.access.AiMigrationTypes.*;

@Service
public class AiMigrationService {
    private final AiAccessRepository repository;
    private final AiConnectionsService connections;
    public AiMigrationService(AiAccessRepository repository,AiConnectionsService connections) {
        this.repository=repository;this.connections=connections;
    }
    public List<Rollout> rollouts() {
        return repository.rows("select feature,enabled,revision from ai_feature_rollouts order by feature").stream()
                .map(r->{var f=Feature.valueOf((String)r.get("feature"));return new Rollout(f,(Boolean)r.get("enabled"),((Number)r.get("revision")).longValue(),implemented(f));}).toList();
    }
    public boolean enabled(Feature feature) {
        return repository.count("select count(*) from ai_feature_rollouts where feature=? and enabled",feature.name())==1;
    }
    public SystemPool systemPool() {
        var r=repository.rows("select * from ai_system_pool where id=1").getFirst();
        return new SystemPool((Boolean)r.get("enabled"),((Number)r.get("daily_requests")).intValue(),((Number)r.get("daily_tokens")).longValue(),
                ((Number)r.get("concurrent_requests")).intValue(),((Number)r.get("assessment_reserved_requests")).intValue(),
                ((Number)r.get("assessment_reserved_tokens")).longValue(),((Number)r.get("revision")).longValue());
    }
    @Transactional
    public SystemPool systemPool(UUID actor,SystemPool input) {
        if(input.assessmentReservedRequests()>=input.dailyRequests()||input.assessmentReservedTokens()>=input.dailyTokens())throw AiAccessException.denied();
        if(repository.update("""
                update ai_system_pool set enabled=?,daily_requests=?,daily_tokens=?,concurrent_requests=?,assessment_reserved_requests=?,
                assessment_reserved_tokens=?,revision=revision+1 where id=1 and revision=?
                """,input.enabled(),input.dailyRequests(),input.dailyTokens(),input.concurrentRequests(),input.assessmentReservedRequests(),input.assessmentReservedTokens(),input.revision())!=1)
            throw new ConflictException("Cấu hình đã thay đổi. Vui lòng tải lại.");
        repository.audit(actor,"UPDATE_SYSTEM_POOL","global");return systemPool();
    }
    public List<Map<String,Object>> systemPoolUsage() {
        return repository.rows("""
                select feature,count(*) requests,coalesce(sum(reserved_tokens),0) tokens,
                count(*) filter(where status='RESERVED' and expires_at>now()) active
                from ai_usage_requests where source='SYSTEM'
                and created_at>=(date_trunc('day',now() at time zone 'UTC') at time zone 'UTC') group by feature order by feature
                """);
    }
    /** Only implemented callers may be enabled; listing a feature is not proof of migration. */
    public boolean implemented(Feature feature) { return feature.integrated()&&feature!=Feature.TUTOR&&feature!=Feature.MISTAKE_EXPLANATION&&feature!=Feature.CONNECTION_TEST; }
    @Transactional
    public List<Rollout> rollout(UUID actor,Feature feature,RolloutUpdate input) {
        if(input.enabled()&&!implemented(feature))throw AiAccessException.denied();
        if(repository.update("update ai_feature_rollouts set enabled=?,revision=revision+1 where feature=? and revision=?",input.enabled(),feature.name(),input.revision())!=1)
            throw new ConflictException("Cấu hình đã thay đổi. Vui lòng tải lại.");
        repository.audit(actor,"UPDATE_MIGRATION_ROLLOUT",feature.name());return rollouts();
    }
    @Transactional
    public void capability(UUID actor,Capability input) {
        if(input.provider().custom()||!secureUrl(input.evidenceUrl()))throw AiAccessException.denied();
        repository.provider(input.provider());
        repository.update("""
                insert into ai_model_data_capabilities(provider,model,task,data_class,enabled,evidence_url)
                values (?,?,?,?,?,?) on conflict(provider,model,task,data_class) do update
                set enabled=excluded.enabled,evidence_url=excluded.evidence_url,reviewed_at=now()
                """,input.provider().name(),input.model(),input.task().name(),input.dataClass().name(),input.enabled(),input.evidenceUrl());
        // A changed data review requires fresh consent, including when an approval is withdrawn.
        repository.update("delete from ai_learning_data_consents where provider=? and data_class=?",input.provider().name(),input.dataClass().name());
        repository.audit(actor,"REVIEW_DATA_CAPABILITY",input.provider()+":"+input.model()+":"+input.task()+":"+input.dataClass());
    }
    public List<Map<String,Object>> capabilities() {
        return repository.rows("select provider,model,task,data_class,enabled,evidence_url,reviewed_at from ai_model_data_capabilities order by provider,model,task,data_class");
    }
    public List<Map<String,Object>> inferenceStatistics() {
        return repository.rows("""
                select r.feature,a.source,a.provider,a.model,a.outcome,count(*) inferences,
                count(distinct (r.owner_id,r.business_request_id)) filter (where r.business_request_id is not null) business_requests,
                count(*) filter (where a.input_tokens is null or a.output_tokens is null) unknown_usage,
                count(*) filter (where r.retry_index>0) retries,
                count(*) filter (where r.retry_index is null) unknown_retry_metadata,
                max(a.latency_ms) maximum_latency_ms
                from ai_usage_attempts a join ai_usage_requests r on r.id=a.request_id
                where a.created_at>=now()-interval '7 days'
                group by r.feature,a.source,a.provider,a.model,a.outcome order by r.feature,inferences desc
                """);
    }
    @Transactional
    public void consent(UUID owner,DataConsent input) {
        if(!DATA_CONSENT_VERSION.equals(input.consentVersion())||input.feature().official()||!implemented(input.feature())||!enabled(input.feature()))throw AiAccessException.denied();
        connections.requireEligible(owner,input.provider());repository.lockOwner(owner);
        var approval=repository.provider(input.provider());
        if(!approval.learningContextEnabled())throw AiAccessException.denied();
        var connection=repository.connections(owner).stream().filter(c->c.provider()==input.provider()&&c.enabled()).findFirst().orElseThrow(AiAccessException::denied);
        var stored=repository.stored(owner,connection.id());
        for(var data:input.dataClasses().stream().distinct().toList())repository.update("""
                insert into ai_learning_data_consents(owner_id,feature,provider,data_class,consent_version,approval_revision,credential_version,consent_at,expires_at)
                values (?,?,?,?,'learning-ai-v2',?,?,now(),now()+interval '30 days') on conflict(owner_id,feature,provider,data_class)
                do update set approval_revision=excluded.approval_revision,credential_version=excluded.credential_version,
                consent_at=excluded.consent_at,expires_at=excluded.expires_at
                """,owner,input.feature().name(),input.provider().name(),data.name(),approval.revision(),stored.credentialVersion());
        repository.audit(owner,"CONSENT_LEARNING_DATA",input.feature()+":"+input.provider());
    }
    public List<Map<String,Object>> consents(UUID owner) {
        return repository.rows("""
                select c.feature,c.provider,c.data_class,c.consent_version,c.consent_at,c.expires_at
                from ai_learning_data_consents c join ai_personal_connections k on k.owner_id=c.owner_id and k.provider=c.provider
                join ai_access_provider_approvals p on p.provider=c.provider
                where c.owner_id=? and k.enabled and p.enabled and p.learning_context_enabled
                and c.credential_version=k.credential_version and c.approval_revision=p.revision and c.expires_at>now()
                order by c.feature,c.provider,c.data_class
                """,owner);
    }
    @Transactional
    public void revoke(UUID owner,Feature feature,AiProvider provider) {
        repository.lockOwner(owner);
        repository.update("delete from ai_learning_data_consents where owner_id=? and feature=? and provider=?",owner,feature.name(),provider.name());
        repository.audit(owner,"REVOKE_LEARNING_DATA",feature+":"+provider);
    }
    public void requireData(UUID owner,Feature feature,AiProvider provider,String model,AiTaskType task,
            Set<DataClass> classes,Source source,long version) {
        if(provider.custom())throw new AiAccessException(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY,"MODEL_NOT_SUPPORTED","Nhà cung cấp tùy chỉnh chưa được duyệt cho dữ liệu học tập.");
        var approval=repository.provider(provider);
        if(!approval.enabled()||approval.reviewedAt()==null||!approval.learningContextEnabled()||!approval.models().contains(model))throw AiAccessException.denied();
        for(var data:classes) {
            if(repository.count("select count(*) from ai_model_data_capabilities where provider=? and model=? and task=? and data_class=? and enabled",
                    provider.name(),model,task.name(),data.name())!=1)
                throw new AiAccessException(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY,"MODEL_NOT_SUPPORTED","Model chưa được phê duyệt cho loại dữ liệu này.");
            if(source==Source.PERSONAL&&repository.count("""
                    select count(*) from ai_learning_data_consents where owner_id=? and feature=? and provider=? and data_class=?
                    and consent_version='learning-ai-v2' and approval_revision=? and credential_version=? and expires_at>now()
                    """,owner,feature.name(),provider.name(),data.name(),approval.revision(),version)!=1)
                throw new AiAccessException(org.springframework.http.HttpStatus.FORBIDDEN,"DATA_CONSENT_REQUIRED","Cần đồng ý gửi loại dữ liệu học tập này đến nhà cung cấp đã chọn.");
        }
    }
    private boolean secureUrl(String value) {
        try {var u=URI.create(value);return "https".equals(u.getScheme())&&u.getHost()!=null&&u.getUserInfo()==null;}catch(Exception ignored){return false;}
    }
}
