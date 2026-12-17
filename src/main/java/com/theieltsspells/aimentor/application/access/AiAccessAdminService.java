package com.theieltsspells.aimentor.application.access;

import com.theieltsspells.aimentor.infrastructure.access.AiAccessRepository;
import com.theieltsspells.shared.ai.AiProvider;
import com.theieltsspells.shared.application.ConflictException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import static com.theieltsspells.aimentor.application.access.AiAccessTypes.*;

@Service
public class AiAccessAdminService {
    private final AiAccessRepository repository;
    private final PersonalAiCipher cipher;
    public AiAccessAdminService(AiAccessRepository repository,PersonalAiCipher cipher) { this.repository=repository;this.cipher=cipher; }
    @Transactional(readOnly=true)
    public AdminAccess get() { return new AdminAccess(repository.configuration(cipher.available()),repository.providers(),repository.policies()); }
    @Transactional
    public AdminAccess configure(UUID actor,ConfigurationUpdate input) {
        if(input.officialReservedRequests()>=input.dailyRequests() || input.officialReservedTokens()>=input.dailyTokens()) throw AiAccessException.denied();
        if(input.enabled()&&!cipher.available()) throw AiAccessException.denied();
        changed(repository.update("update ai_access_configuration set enabled=?,daily_requests=?,daily_tokens=?,concurrent_requests=?,official_reserved_requests=?,official_reserved_tokens=?,revision=revision+1 where id=1 and revision=?",
                input.enabled(),input.dailyRequests(),input.dailyTokens(),input.concurrentRequests(),input.officialReservedRequests(),input.officialReservedTokens(),input.revision()));
        repository.audit(actor,"CONFIGURE_ACCESS","global");return get();
    }
    @Transactional
    public AdminAccess approve(UUID actor,AiProvider provider,ApprovalUpdate input) {
        repository.provider(provider);
        if(!input.termsUrl().isBlank() && !https(input.termsUrl())) throw AiAccessException.denied();
        if((input.enabled() || input.learningContextEnabled()) && (input.models().isEmpty() || input.dataPolicy().isBlank() || !https(input.termsUrl()))) throw AiAccessException.denied();
        if(input.learningContextEnabled()&&!input.enabled())throw AiAccessException.denied();
        changed(repository.update("""
                update ai_access_provider_approvals set enabled=?,minimum_age=?,models=cast(? as jsonb),terms_url=?,data_policy=?,learning_context_enabled=?,
                reviewed_at=now(),reviewed_by=?,revision=revision+1 where provider=? and revision=?
                """,input.enabled(),input.minimumAge(),repository.encode(input.models().stream().distinct().toList()),input.termsUrl(),input.dataPolicy(),input.learningContextEnabled(),actor,provider.name(),input.revision()));
        repository.audit(actor,"REVIEW_PROVIDER",provider.name());return get();
    }
    @Transactional
    public AdminAccess policy(UUID actor,Feature feature,PolicyUpdate input) {
        if((feature.official() || (!feature.configurable() && feature!=Feature.CONNECTION_TEST)) && input.policy()!=Policy.SYSTEM_ONLY) throw AiAccessException.denied();
        if(feature==Feature.CONNECTION_TEST && input.policy()!=Policy.PERSONAL_ONLY) throw AiAccessException.denied();
        changed(repository.update("""
                update ai_feature_access_policies set policy=?,enabled=?,daily_requests=?,max_input_chars=?,max_output_tokens=?,revision=revision+1
                where feature=? and revision=?
                """,input.policy().name(),input.enabled(),input.dailyRequests(),input.maxInputChars(),input.maxOutputTokens(),feature.name(),input.revision()));
        repository.audit(actor,"UPDATE_POLICY",feature.name());return get();
    }
    @Transactional(readOnly=true)
    public List<Map<String,Object>> statistics() {
        return repository.rows("select provider,state,count(*) connections,max(checked_at) last_checked_at,max(last_used_at) last_used_at from ai_personal_connections group by provider,state order by provider,state");
    }
    @Transactional(readOnly=true)
    public List<UsageGroup> usage(int days) { return repository.usageGroups(null,days); }
    @Transactional(readOnly=true)
    public List<Map<String,Object>> audit() {
        return repository.rows("select id,actor_id,action,object_id,created_at from ai_access_audit order by id desc limit 100");
    }
    private boolean https(String value) {
        try {var uri=URI.create(value);return "https".equals(uri.getScheme()) && uri.getHost()!=null && uri.getRawUserInfo()==null;}
        catch(Exception ignored) {return false;}
    }
    private void changed(int rows) { if(rows!=1) throw new ConflictException("Cấu hình đã thay đổi. Vui lòng tải lại."); }
}
