package com.theieltsspells.aimentor.infrastructure.access;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.aimentor.application.access.AiAccessTypes.*;
import com.theieltsspells.shared.ai.AiProvider;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.*;

@Repository
public class AiAccessRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public AiAccessRepository(JdbcTemplate jdbc,ObjectMapper json) { this.jdbc=jdbc;this.json=json; }
    public record StoredConnection(UUID id, UUID owner, AiProvider provider, String ciphertext, String keyId,
            long credentialVersion, Connection metadata) {
        @Override public String toString() { return "StoredConnection[redacted]"; }
    }
    public Configuration configuration(boolean ready) {
        return jdbc.queryForObject("select * from ai_access_configuration where id=1",(r,i)->new Configuration(
                r.getBoolean("enabled"),r.getInt("daily_requests"),r.getLong("daily_tokens"),r.getInt("concurrent_requests"),
                r.getLong("revision"),ready,com.theieltsspells.aimentor.application.access.AiAccessTypes.CONSENT_VERSION,r.getInt("official_reserved_requests"),r.getLong("official_reserved_tokens")));
    }
    public List<ProviderApproval> providers() {
        return jdbc.query("select * from ai_access_provider_approvals order by provider",(r,i)->new ProviderApproval(
                AiProvider.valueOf(r.getString("provider")),r.getBoolean("enabled"),r.getInt("minimum_age"),models(r.getString("models")),
                r.getString("terms_url"),r.getString("data_policy"),instant(r,"reviewed_at"),r.getLong("revision"),r.getBoolean("learning_context_enabled")));
    }
    public ProviderApproval provider(AiProvider provider) {
        return providers().stream().filter(p->p.provider().equals(provider)).findFirst().orElseThrow(AiAccessRepository::notFound);
    }
    public List<FeaturePolicy> policies() {
        return jdbc.query("select * from ai_feature_access_policies order by feature",(r,i)->{
            var f=Feature.valueOf(r.getString("feature"));
            return new FeaturePolicy(f,Policy.valueOf(r.getString("policy")),r.getBoolean("enabled"),r.getBoolean("official"),
                    r.getInt("daily_requests"),r.getInt("max_input_chars"),r.getInt("max_output_tokens"),r.getLong("revision"),f.integrated());
        });
    }
    public FeaturePolicy policy(Feature feature) {
        return policies().stream().filter(p->p.feature()==feature).findFirst().orElseThrow(AiAccessRepository::notFound);
    }
    public List<Connection> connections(UUID owner) {
        return jdbc.query("select * from ai_personal_connections where owner_id=? order by provider",(r,i)->connection(r),owner);
    }
    public StoredConnection stored(UUID owner, UUID id) {
        return jdbc.query("select * from ai_personal_connections where owner_id=? and id=?",(r,i)->new StoredConnection(
                id,owner,AiProvider.valueOf(r.getString("provider")),r.getString("ciphertext"),r.getString("encryption_key_id"),
                r.getLong("credential_version"),connection(r)),owner,id).stream().findFirst().orElseThrow(AiAccessRepository::notFound);
    }
    public List<Preference> preferences(UUID owner) {
        return jdbc.query("select * from ai_user_preferences where owner_id=? order by feature",(r,i)->new Preference(
                Feature.valueOf(r.getString("feature")),Source.valueOf(r.getString("source")),
                r.getString("provider")==null?null:AiProvider.valueOf(r.getString("provider")),r.getString("consent_version"),instant(r,"consent_at")),owner);
    }
    public boolean isActiveStudent(UUID owner) {
        return count("select count(*) from student_profiles s join profiles p on p.id=s.user_id where s.user_id=? and p.is_active",owner)>0;
    }
    public void lockOwner(UUID owner) {
        if(count("select count(*) from student_profiles s join profiles p on p.id=s.user_id where s.user_id=? and p.is_active",owner)==0)
            throw com.theieltsspells.aimentor.application.access.AiAccessException.denied();
        jdbc.update("insert into ai_usage_owner_locks(owner_id) values (?) on conflict do nothing",owner);
        jdbc.queryForObject("select owner_id from ai_usage_owner_locks where owner_id=? for update",UUID.class,owner);
    }
    public int update(String sql,Object... args) { return jdbc.update(sql,args); }
    public void lockUsageOwner(UUID owner) {
        if(count("select count(*) from profiles where id=? and is_active",owner)==0)
            throw com.theieltsspells.aimentor.application.access.AiAccessException.denied();
        jdbc.update("insert into ai_usage_owner_locks(owner_id) values (?) on conflict do nothing",owner);
        jdbc.queryForObject("select owner_id from ai_usage_owner_locks where owner_id=? for update",UUID.class,owner);
    }
    public long count(String sql,Object... args) { return Objects.requireNonNull(jdbc.queryForObject(sql,Long.class,args)); }
    public List<Map<String,Object>> rows(String sql,Object... args) { return jdbc.queryForList(sql,args); }
    public void audit(UUID actor,String action,String id) {
        jdbc.update("insert into ai_access_audit(actor_id,action,object_id) values (?,?,?)",actor,action,id);
    }
    public List<UsageGroup> usageGroups(UUID owner, int days) {
        return jdbc.query("""
                select r.feature,a.provider,a.model,a.source,count(*) attempts,sum(a.input_tokens) inputs,sum(a.output_tokens) outputs,
                  count(*) filter (where a.input_tokens is null or a.output_tokens is null) unknown
                from ai_usage_attempts a join ai_usage_requests r on r.id=a.request_id
                where (?::uuid is null or r.owner_id=?::uuid) and a.created_at>=now()-make_interval(days=>?)
                group by r.feature,a.provider,a.model,a.source order by attempts desc
                """,(r,i)->new UsageGroup(r.getString("feature"),r.getString("provider"),r.getString("model"),r.getString("source"),
                r.getLong("attempts"),r.getObject("inputs")==null?null:((Number)r.getObject("inputs")).longValue(),r.getObject("outputs")==null?null:((Number)r.getObject("outputs")).longValue(),r.getLong("unknown")),owner,owner,days);
    }
    public String encode(Object value) {
        try { return json.writeValueAsString(value); } catch(Exception ignored) { throw new IllegalStateException("Invalid AI metadata"); }
    }
    private List<String> models(String value) {
        try { return json.readValue(value,new TypeReference<>() { }); } catch(Exception ignored) { throw new IllegalStateException("Invalid model metadata"); }
    }
    private Connection connection(ResultSet r) throws SQLException {
        return new Connection(r.getObject("id",UUID.class),AiProvider.valueOf(r.getString("provider")),r.getString("masked_key"),
                r.getBoolean("enabled"),r.getString("state"),instant(r,"checked_at"),instant(r,"last_used_at"),r.getString("last_error"),r.getLong("revision"));
    }
    private static Instant instant(ResultSet r,String field) throws SQLException {
        var v=r.getTimestamp(field);return v==null?null:v.toInstant();
    }
    public static ResourceNotFoundException notFound() { return new ResourceNotFoundException("Không tìm thấy kết nối AI."); }
}
