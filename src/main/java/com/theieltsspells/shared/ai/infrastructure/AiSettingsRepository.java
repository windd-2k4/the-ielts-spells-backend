package com.theieltsspells.shared.ai.infrastructure;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;

@Repository
public class AiSettingsRepository {
    private final JdbcTemplate jdbc;
    public AiSettingsRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public long revision(boolean lock) {
        return jdbc.queryForObject("select revision from ai_settings_revision where id=1" + (lock ? " for update" : ""), Long.class);
    }
    public List<Map<String, Object>> providers() { return jdbc.queryForList("select s.*,s.models::text model_json,s.last_auth::text auth_json,s.last_inference::text inference_json,coalesce(p.full_name,'Admin') updated_by_name from ai_provider_settings s left join profiles p on p.id=s.updated_by"); }
    public String policy() { return jdbc.query("select (to_jsonb(p)-'id')::text from ai_operating_policy p",rs->rs.next()?rs.getString(1):null); }
    public List<Map<String, Object>> taskSettings() { return jdbc.queryForList("select task,enabled from ai_task_settings"); }
    public List<Map<String, Object>> routes() { return jdbc.queryForList("select task,provider,model from ai_task_routes order by task,position"); }
    public List<Map<String, Object>> snapshot() {
        // One statement gives a coherent revision, credentials and routes even inside a READ COMMITTED caller.
        return jdbc.queryForList("""
                select revision,'revision' kind,null::text provider,null::boolean enabled,null::text encrypted_key,
                       null::text task,null::text model,null::integer position from ai_settings_revision
                union all
                select revision,'provider',provider,enabled and registered,encrypted_key,null,base_url,null
                from ai_settings_revision cross join ai_provider_settings
                union all
                select revision,'route',provider,null,null,task,model,position
                from ai_settings_revision cross join ai_task_routes
                union all
                select revision,'task',null,enabled,null,task,null,null
                from ai_settings_revision cross join ai_task_settings
                union all
                select revision,'policy',null,null,null,null,(to_jsonb(p)-'id')::text,null
                from ai_settings_revision cross join ai_operating_policy p
                order by kind,task,position
                """);
    }
    public void provider(String provider, boolean enabled, String secret, boolean registered, String models) {
        if (provider.startsWith("CUSTOM_")) {
            jdbc.update("update ai_provider_settings set enabled=?,encrypted_key=?,registered=?,models=?::jsonb where provider=?",enabled,secret,registered,models,provider);
            return;
        }
        jdbc.update("insert into ai_provider_settings(provider,enabled,encrypted_key,registered,models) values(?,?,?,?,?::jsonb) on conflict(provider) do update set enabled=excluded.enabled,encrypted_key=excluded.encrypted_key,registered=excluded.registered,models=excluded.models", provider, enabled, secret, registered, models);
    }
    public void customProvider(String provider, String name, String baseUrl) {
        jdbc.update("update ai_provider_settings set display_name=?,base_url=? where provider=?",name,baseUrl,provider);
    }
    public boolean nameExists(String name, String except) {
        return jdbc.queryForObject("select exists(select 1 from ai_provider_settings where lower(display_name)=lower(?) and provider<>?)",Boolean.class,name,except);
    }
    public void createCustom(String provider,String name,String baseUrl,String secret,String models) {
        jdbc.update("insert into ai_provider_settings(provider,enabled,encrypted_key,registered,models,display_name,base_url) values(?,true,?,true,?::jsonb,?,?)",provider,secret,models,name,baseUrl);
    }
    public void task(String task, boolean enabled) {
        jdbc.update("insert into ai_task_settings(task,enabled) values(?,?) on conflict(task) do update set enabled=excluded.enabled",task,enabled);
    }
    public void policy(com.theieltsspells.shared.ai.AiOperatingPolicy p) {
        jdbc.update("""
                insert into ai_operating_policy values(1,?,?,?,?,?,?,?,?,?) on conflict(id) do update set
                request_timeout_seconds=excluded.request_timeout_seconds,total_budget_seconds=excluded.total_budget_seconds,
                max_retries=excluded.max_retries,initial_backoff_ms=excluded.initial_backoff_ms,max_backoff_ms=excluded.max_backoff_ms,
                fallback_transient=excluded.fallback_transient,fallback_unavailable=excluded.fallback_unavailable,
                fallback_auth=excluded.fallback_auth,fallback_invalid_response=excluded.fallback_invalid_response
                """,p.requestTimeoutSeconds(),p.totalBudgetSeconds(),p.maxRetries(),p.initialBackoffMs(),p.maxBackoffMs(),
                p.fallbackTransient(),p.fallbackUnavailable(),p.fallbackAuth(),p.fallbackInvalidResponse());
    }
    public void providerChanged(String provider, UUID actor, boolean keyChanged) {
        jdbc.update("update ai_provider_settings set updated_at=now(),updated_by=?,key_version=key_version+?,last_auth=case when ? then null else last_auth end,last_inference=case when ? then null else last_inference end where provider=?",
                actor,keyChanged?1:0,keyChanged,keyChanged,provider);
    }
    public long keyVersion(String provider) {
        return jdbc.query("select key_version from ai_provider_settings where provider=?",rs->rs.next()?rs.getLong(1):0L,provider);
    }
    public void probe(String provider, long version, boolean authentication, String value) {
        // Match key version so an in-flight test cannot certify a newly replaced key.
        if (!provider.startsWith("CUSTOM_")) jdbc.update("insert into ai_provider_settings(provider,enabled,registered) values(?,true,true) on conflict do nothing",provider);
        jdbc.update("update ai_provider_settings set "+(authentication?"last_auth":"last_inference")+"=?::jsonb where provider=? and key_version=?",value,provider,version);
    }
    public boolean takeProbe(UUID actor) {
        return jdbc.queryForObject("""
                insert into ai_admin_probe_limits(actor_id) values(?) on conflict(actor_id) do update set
                request_count=case when ai_admin_probe_limits.window_start < now()-interval '1 minute' then 1 else ai_admin_probe_limits.request_count+1 end,
                window_start=case when ai_admin_probe_limits.window_start < now()-interval '1 minute' then now() else ai_admin_probe_limits.window_start end
                returning request_count <= 5
                """,Boolean.class,actor);
    }
    public void clearRoutes() { jdbc.update("delete from ai_task_routes"); }
    public void route(String task, int position, String provider, String model) {
        jdbc.update("insert into ai_task_routes(task,position,provider,model) values(?,?,?,?)", task, position, provider, model);
    }
    public void audit(long revision, UUID actor, String changes) {
        audit(revision,actor,changes,"[]");
    }
    public void audit(long revision, UUID actor, String changes, String details) {
        jdbc.update("update ai_settings_revision set revision=? where id=1", revision);
        jdbc.update("insert into ai_settings_history(revision,actor_id,changes,details) values(?,?,?::jsonb,?::jsonb)", revision, actor, changes,details);
    }
    public List<Map<String,Object>> history(int page, int size) {
        return jdbc.queryForList("select h.id,h.revision,h.actor_id,coalesce(p.full_name,'Admin') actor_name,h.changes::text changes,h.details::text details,h.created_at from ai_settings_history h left join profiles p on p.id=h.actor_id order by h.id desc limit ? offset ?", size, page * size);
    }
    public long historyCount() { return jdbc.queryForObject("select count(*) from ai_settings_history", Long.class); }
    public record HistoryFilter(String query, java.time.Instant from,java.time.Instant to,UUID actor,String type,String action) { }
    private String filter(HistoryFilter f,List<Object> values) {
        StringBuilder sql=new StringBuilder(" from ai_settings_history h left join profiles p on p.id=h.actor_id where true");
        if(f.query()!=null && !f.query().isBlank()) {sql.append(" and (h.changes::text ilike ? or coalesce(p.full_name,'Admin') ilike ?)");values.add("%"+f.query()+"%");values.add("%"+f.query()+"%");}
        if(f.from()!=null) {sql.append(" and h.created_at>=?");values.add(java.sql.Timestamp.from(f.from()));}
        if(f.to()!=null) {sql.append(" and h.created_at<?");values.add(java.sql.Timestamp.from(f.to()));}
        if(f.actor()!=null) {sql.append(" and h.actor_id=?");values.add(f.actor());}
        if(f.type()!=null && !f.type().isBlank()) {sql.append(" and exists(select 1 from jsonb_array_elements(h.details) d where d->>'objectType'=?)");values.add(f.type());}
        if(f.action()!=null && !f.action().isBlank()) {sql.append(" and exists(select 1 from jsonb_array_elements(h.details) d where d->>'action'=?)");values.add(f.action());}
        return sql.toString();
    }
    public List<Map<String,Object>> history(int page,int size,HistoryFilter filter) {
        List<Object> values=new ArrayList<>();
        String query="select h.id,h.revision,h.actor_id,coalesce(p.full_name,'Admin') actor_name,h.changes::text changes,h.details::text details,h.created_at"+filter(filter,values)+" order by h.id desc limit ? offset ?";
        values.add(size);values.add(page*size);return jdbc.queryForList(query,values.toArray());
    }
    public long historyCount(HistoryFilter filter) {
        List<Object> values=new ArrayList<>();String query="select count(*)"+filter(filter,values);
        return jdbc.queryForObject(query,Long.class,values.toArray());
    }
    public List<Map<String,Object>> actors() {
        return jdbc.queryForList("select distinct h.actor_id id,coalesce(p.full_name,'Admin') name from ai_settings_history h left join profiles p on p.id=h.actor_id order by name");
    }
}
