package com.theieltsspells.shared.ai;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.shared.ai.infrastructure.AiSettingsRepository;
import com.theieltsspells.shared.application.BusinessRuleException;
import com.theieltsspells.shared.application.ConflictException;
import com.theieltsspells.shared.web.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;

@Service
public class AiSettingsService {
    public record Route(@NotNull AiProvider provider,
                        @NotBlank @Pattern(regexp="[A-Za-z0-9][A-Za-z0-9._/:-]{0,159}") String model) { }
    public enum KeyAction { KEEP, REPLACE, CLEAR }
    public record ProviderUpdate(boolean enabled, @NotNull KeyAction keyAction, @Size(max=4096) String apiKey,
                                 Boolean registered,
                                 @Size(max=100) List<@NotBlank @Pattern(regexp="[A-Za-z0-9][A-Za-z0-9._/:-]{0,159}") String> models) {
        @Override public String toString() { return "ProviderUpdate[redacted]"; }
    }
    public record Update(@PositiveOrZero long revision,
                         @NotNull Map<AiProvider, @NotNull @Valid ProviderUpdate> providers,
                         @NotNull Map<AiTaskType, @NotNull @Size(min=1,max=8) List<@NotNull @Valid Route>> tasks,
                         Map<AiTaskType,@NotNull Boolean> taskEnabled, @Valid AiOperatingPolicy policy) { }
    public record ProviderView(boolean enabled, boolean keyConfigured, String keySource, boolean registered,
                               String baseUrl, List<String> models, String name, boolean custom) { }
    public record View(long revision, boolean encryptionReady, Map<AiProvider,ProviderView> providers,
                       Map<AiTaskType,List<Route>> tasks, Map<AiTaskType,Boolean> taskEnabled,
                       AiOperatingPolicy policy, Map<AiProvider,ProviderDetails> providerDetails,
                       Map<AiProvider,Capabilities> capabilities, Map<AiTaskType,Requirements> requirements) { }
    public record Probe(@NotNull AiProvider provider,
                        @NotBlank @Pattern(regexp="[A-Za-z0-9][A-Za-z0-9._/:-]{0,159}") String model) { }
    public record ProbeResult(boolean success, String message, long latencyMs, Instant checkedAt, String model, List<String> models,String scope) {
        public ProbeResult(boolean success,String message,long latencyMs,Instant checkedAt,String model,List<String> models) {
            this(success,message,latencyMs,checkedAt,model,models,model==null?"AUTHENTICATION":"INFERENCE");
        }
    }
    public record ProviderDetails(Instant updatedAt, UUID updatedBy, String updatedByName, ProbeResult authentication, ProbeResult inference) { }
    public record Capabilities(boolean text, boolean image, boolean audio, String source) { }
    public record Requirements(List<String> required, List<String> optional, boolean structuredOutput, String note) { }
    public record Change(String objectType,String objectId,String action,Object before,Object after) { }
    public record History(long id, long revision, UUID actorId, String actorName, List<String> changes, Instant createdAt,List<Change> details) { }
    public record Credential(@PositiveOrZero long revision,@NotNull KeyAction keyAction,@Size(max=4096) String apiKey) {
        @Override public String toString() {return "Credential[redacted]";}
    }
    public record CustomProvider(@PositiveOrZero long revision, @NotBlank @Size(max=80) String name,
                                 @NotBlank @Size(max=500) String baseUrl, @NotNull KeyAction keyAction,
                                 @Size(max=4096) String apiKey,
                                 @NotNull @Size(min=1,max=100) List<@NotBlank @Pattern(regexp="[A-Za-z0-9][A-Za-z0-9._/:-]{0,159}") String> models) {
        @Override public String toString() { return "CustomProvider[redacted]"; }
    }
    public record Trial(@NotNull AiTaskType task,@NotNull @Valid Update configuration) { }
    public record Runtime(long revision, Map<AiProvider,String> keys, Map<AiProvider,Boolean> enabled, Map<AiTaskType,List<Route>> tasks,
                          Map<AiTaskType,Boolean> taskEnabled, AiOperatingPolicy policy, Map<AiProvider,String> endpoints) {
        public Runtime(long revision,Map<AiProvider,String> keys,Map<AiProvider,Boolean> enabled,Map<AiTaskType,List<Route>> tasks,
                       Map<AiTaskType,Boolean> taskEnabled,AiOperatingPolicy policy) {
            this(revision,keys,enabled,tasks,taskEnabled,policy,Map.of());
        }
        @Override public String toString() { return "AiRuntime[redacted]"; }
    }

    private final AiSettingsRepository repository;
    private final AiRoutingProperties defaults;
    private final AiSecretCipher cipher;
    private final ObjectMapper json;
    private final Map<AiProvider,AiModelClient> clients = new LinkedHashMap<>();

    public AiSettingsService(AiSettingsRepository repository, AiRoutingProperties defaults, AiSecretCipher cipher,
                             ObjectMapper json, List<AiModelClient> clients) {
        this.repository=repository; this.defaults=defaults; this.cipher=cipher; this.json=json;
        clients.forEach(c -> this.clients.put(c.provider(),c));
    }

    private AiRoutingProperties.Provider defaults(AiProvider provider) {
        return defaults.provider(provider);
    }

    private Map<AiTaskType,List<Route>> taskRoutes() {
        return taskRoutes(repository.routes());
    }

    private Map<AiTaskType,List<Route>> taskRoutes(List<Map<String,Object>> rows) {
        Map<AiTaskType,List<Route>> tasks = new EnumMap<>(AiTaskType.class);
        for (var task : AiTaskType.values()) {
            tasks.put(task, defaults.providersFor(task).stream().flatMap(p -> defaults.modelsFor(p,task).stream().map(m -> new Route(p,m))).toList());
        }
        Map<AiTaskType,List<Route>> stored = new EnumMap<>(AiTaskType.class);
        for (var row : rows) stored.computeIfAbsent(AiTaskType.valueOf((String)row.get("task")), k -> new ArrayList<>())
                .add(new Route(AiProvider.valueOf((String)row.get("provider")),(String)row.get("model")));
        tasks.putAll(stored);
        return tasks;
    }

    @Transactional(readOnly=true)
    public Runtime runtime() {
        var rows=repository.snapshot();
        long revision=((Number)rows.getFirst().get("revision")).longValue();
        Map<AiProvider,String> keys = new LinkedHashMap<>();
        Map<AiProvider,Boolean> enabled = new LinkedHashMap<>();
        Map<AiProvider,String> endpoints = new LinkedHashMap<>();
        for (var p : AiProvider.values()) { keys.put(p,defaults(p).getApiKey()); enabled.put(p,true); }
        for (var row : rows.stream().filter(r -> "provider".equals(r.get("kind"))).toList()) {
            var p=AiProvider.valueOf((String)row.get("provider")); enabled.put(p,(Boolean)row.get("enabled"));
            if(p.custom()) endpoints.put(p,(String)row.get("model"));
            String secret=(String)row.get("encrypted_key");
            if (secret != null) keys.put(p, secret.isEmpty() ? "" : cipher.decrypt(secret));
        }
        return new Runtime(revision,keys,enabled,taskRoutes(rows.stream().filter(r -> "route".equals(r.get("kind"))).toList()),
                taskEnabled(rows.stream().filter(r -> "task".equals(r.get("kind"))).toList()),
                readPolicy(rows.stream().filter(r->"policy".equals(r.get("kind"))).map(r->(String)r.get("model")).findFirst().orElse(null)),endpoints);
    }

    private AiOperatingPolicy readPolicy(String value) {
        if(value==null) return new AiOperatingPolicy(null,3600,Math.clamp(defaults.getRetry().getMaxRetriesPerModel(),0,3),
                (int)Math.clamp(defaults.getRetry().getInitialBackoffMillis(),0,30000),
                (int)Math.clamp(Math.max(defaults.getRetry().getInitialBackoffMillis(),defaults.getRetry().getMaxBackoffMillis()),0,60000),true,true,true,true);
        try {
            var p=json.readTree(value);
            return new AiOperatingPolicy(p.path("request_timeout_seconds").isNull()?null:p.path("request_timeout_seconds").intValue(),
                    p.path("total_budget_seconds").asInt(),p.path("max_retries").asInt(),p.path("initial_backoff_ms").asInt(),p.path("max_backoff_ms").asInt(),
                    p.path("fallback_transient").asBoolean(),p.path("fallback_unavailable").asBoolean(),p.path("fallback_auth").asBoolean(),p.path("fallback_invalid_response").asBoolean());
        } catch(Exception e) {throw new IllegalStateException("Cannot read operating policy");}
    }

    private Map<AiTaskType,Requirements> requirements() {
        Map<AiTaskType,Requirements> result=new EnumMap<>(AiTaskType.class);
        for(var task:AiTaskType.values()) result.put(task,new Requirements(List.of("TEXT"),List.of(),true,"Đầu ra JSON được kiểm tra bởi chức năng sử dụng."));
        result.put(AiTaskType.SPEAKING,new Requirements(List.of("TEXT","AUDIO"),List.of(),true,"Chấm phát âm từ file audio; transcript là dữ liệu hỗ trợ."));
        result.put(AiTaskType.WRITING,new Requirements(List.of("TEXT"),List.of("IMAGE"),true,"Writing Task 1 có thể kèm ảnh; cần ít nhất một tuyến hỗ trợ ảnh khi sử dụng ảnh."));
        return result;
    }

    private Map<AiProvider,Capabilities> capabilities(Set<AiProvider> providers) {
        Map<AiProvider,Capabilities> result=new LinkedHashMap<>();
        for(var p:providers) {var c=clients.get(p);result.put(p,new Capabilities(p.custom()||c!=null,c!=null&&c.supportsImages(),c!=null&&c.supportsAudio(),"ADAPTER"));}
        return result;
    }

    private boolean eligible(AiTaskType task,AiProvider p) {
        var client=clients.get(p);
        return p.custom() ? task!=AiTaskType.SPEAKING : client!=null && (task!=AiTaskType.SPEAKING || client.supportsAudio());
    }

    private Map<AiTaskType,Boolean> taskEnabled(List<Map<String,Object>> rows) {
        Map<AiTaskType,Boolean> enabled = new EnumMap<>(AiTaskType.class);
        for (var task : AiTaskType.values()) enabled.put(task,true);
        for (var row : rows) enabled.put(AiTaskType.valueOf((String)row.get("task")),(Boolean)row.get("enabled"));
        return enabled;
    }

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public View get() {
        Map<AiProvider,ProviderView> providers = new LinkedHashMap<>();
        Map<AiProvider,ProviderDetails> details = new LinkedHashMap<>();
        var routes=taskRoutes();
        for (var p : AiProvider.values()) {
            var models=new LinkedHashSet<String>();
            for (var task : AiTaskType.values()) models.addAll(defaults.modelsFor(p,task));
            routes.values().stream().flatMap(List::stream).filter(r -> r.provider().equals(p)).map(Route::model).forEach(models::add);
            boolean configured=!defaults(p).getApiKey().isBlank();
            providers.put(p,new ProviderView(true,configured,"ENVIRONMENT",configured,defaults(p).getBaseUrl(),List.copyOf(models),p.name(),false));
        }
        for (var row : repository.providers()) {
            var p=AiProvider.valueOf((String)row.get("provider")); String secret=(String)row.get("encrypted_key");
            providers.put(p,new ProviderView((Boolean)row.get("enabled"),secret==null ? !defaults(p).getApiKey().isBlank() : !secret.isEmpty(), secret==null ? "ENVIRONMENT" : "DATABASE",
                    (Boolean)row.get("registered"),p.custom()?(String)row.get("base_url"):defaults(p).getBaseUrl(),row.get("model_json")==null ? providers.get(p).models() : decode((String)row.get("model_json")),p.custom()?(String)row.get("display_name"):p.name(),p.custom()));
            details.put(p,new ProviderDetails(row.get("updated_at")==null?null:((java.sql.Timestamp)row.get("updated_at")).toInstant(),
                    (UUID)row.get("updated_by"),(String)row.get("updated_by_name"),readProbe((String)row.get("auth_json")),readProbe((String)row.get("inference_json"))));
        }
        return new View(repository.revision(false),cipher.available(),providers,routes,taskEnabled(repository.taskSettings()),readPolicy(repository.policy()),details,capabilities(providers.keySet()),requirements());
    }

    @Transactional
    public View save(Update input, UUID actor) {
        long revision=repository.revision(true);
        if (input.revision()!=revision) throw new ConflictException("Cấu hình đã được Admin khác thay đổi. Tải lại trước khi lưu.");
        var before=get();
        if (!input.providers().keySet().equals(before.providers().keySet()) || input.providers().containsValue(null)
                || !input.tasks().keySet().equals(EnumSet.allOf(AiTaskType.class)) || input.tasks().containsValue(null))
            throw new BusinessRuleException("Cần cung cấp đầy đủ nhà cung cấp và chức năng AI.");
        validate(input,before);
        if (input.taskEnabled()!=null && !input.taskEnabled().keySet().equals(EnumSet.allOf(AiTaskType.class)))
            throw new BusinessRuleException("Cần cung cấp trạng thái đầy đủ các chức năng AI.");
        Map<AiProvider,String> secrets=new LinkedHashMap<>();
        repository.providers().forEach(row -> secrets.put(AiProvider.valueOf((String)row.get("provider")),(String)row.get("encrypted_key")));
        List<String> changes=new ArrayList<>();
        List<Change> details=new ArrayList<>();
        for (var p : before.providers().keySet()) {
            var update=input.providers().get(p); String secret=secrets.get(p);
            if (update.keyAction()==KeyAction.REPLACE) {
                String key=update.apiKey()==null ? "" : update.apiKey().trim();
                if (key.length()<10 || key.chars().anyMatch(Character::isWhitespace)) throw new BusinessRuleException("API key không hợp lệ.");
                secret=cipher.encrypt(key); changes.add(p+": thay API key");
            } else if (update.keyAction()==KeyAction.CLEAR) { secret=""; changes.add(p+": xóa API key sử dụng"); }
            if (update.enabled()!=before.providers().get(p).enabled()) changes.add(p+(update.enabled()?": bật nhà cung cấp":": tắt nhà cung cấp"));
            boolean registered=update.registered()==null ? before.providers().get(p).registered() || update.keyAction()==KeyAction.REPLACE : update.registered();
            var models=update.models()==null ? before.providers().get(p).models() : update.models();
            if (new HashSet<>(models).size()!=models.size()) throw new BusinessRuleException("Danh sách model không được trùng lặp.");
            if (registered!=before.providers().get(p).registered()) changes.add(p+(registered?": thêm nhà cung cấp":": gỡ nhà cung cấp"));
            if (!models.equals(before.providers().get(p).models())) changes.add(p+": danh sách model → "+models);
            repository.provider(p.name(),update.enabled(),secret,registered,encode(models));
            var old=before.providers().get(p);
            var oldValues=Map.of("enabled",old.enabled(),"registered",old.registered(),"models",old.models());
            var newValues=Map.of("enabled",update.enabled(),"registered",registered,"models",models);
            boolean keyChanged=update.keyAction()!=KeyAction.KEEP;
            if(!oldValues.equals(newValues) || keyChanged) {
                details.add(new Change("PROVIDER",p.name(),keyChanged?"KEY_CHANGED":old.enabled()!=update.enabled()?(update.enabled()?"ENABLE":"DISABLE"):!old.registered()&&registered?"CREATE":"UPDATE",oldValues,newValues));
                repository.providerChanged(p.name(),actor,keyChanged);
            }
        }
        repository.clearRoutes();
        for (var task : AiTaskType.values()) {
            boolean enabled=input.taskEnabled()==null ? before.taskEnabled().get(task) : input.taskEnabled().get(task);
            repository.task(task.name(),enabled);
            if (enabled!=before.taskEnabled().get(task)) changes.add(task+(enabled?": bật chức năng":": tắt chức năng"));
            var routes=input.tasks().get(task);
            if (routes.isEmpty() || routes.size()>8 || routes.stream().anyMatch(Objects::isNull) || new HashSet<>(routes).size()!=routes.size())
                throw new BusinessRuleException("Mỗi chức năng cần 1 đến 8 model khác nhau, theo thứ tự ưu tiên.");
            for (int i=0;i<routes.size();i++) repository.route(task.name(),i,routes.get(i).provider().name(),routes.get(i).model());
            if (!routes.equals(before.tasks().get(task))) changes.add(task+": "+before.tasks().get(task)+" → "+routes);
            if(!routes.equals(before.tasks().get(task)) || enabled!=before.taskEnabled().get(task))
                details.add(new Change("TASK",task.name(),enabled!=before.taskEnabled().get(task)?enabled?"ENABLE":"DISABLE":"UPDATE",
                        Map.of("enabled",before.taskEnabled().get(task),"routes",before.tasks().get(task)),Map.of("enabled",enabled,"routes",routes)));
        }
        if(input.policy()!=null && !input.policy().equals(before.policy())) {
            repository.policy(input.policy());changes.add("POLICY: cập nhật chính sách vận hành");
            details.add(new Change("POLICY","GLOBAL","UPDATE",before.policy(),input.policy()));
        }
        if (!changes.isEmpty()) repository.audit(revision+1,actor,encode(changes),encodeValue(details));
        return get();
    }

    private void validate(Update input,View before) {
        if(!input.providers().keySet().equals(before.providers().keySet()) || input.providers().containsValue(null)
                || !input.tasks().keySet().equals(EnumSet.allOf(AiTaskType.class)) || input.tasks().containsValue(null)
                || input.taskEnabled()!=null && (!input.taskEnabled().keySet().equals(EnumSet.allOf(AiTaskType.class)) || input.taskEnabled().containsValue(null)))
            throw new BusinessRuleException("Cần cung cấp đầy đủ nhà cung cấp và chức năng AI.");
        var policy=input.policy()==null?before.policy():input.policy();
        if(policy.maxBackoffMs()<policy.initialBackoffMs() || policy.requestTimeoutSeconds()!=null && policy.totalBudgetSeconds()<policy.requestTimeoutSeconds())
            throw new BusinessRuleException("Ngân sách chuỗi phải lớn hơn hoặc bằng timeout; backoff tối đa không nhỏ hơn backoff ban đầu.");
        for(var task:AiTaskType.values()) {
            var routes=input.tasks().get(task);
            if(routes==null || routes.isEmpty() || routes.size()>8 || routes.stream().anyMatch(Objects::isNull) || new HashSet<>(routes).size()!=routes.size())
                throw new BusinessRuleException("Mỗi chức năng cần 1 đến 8 tuyến model không trùng nhau.");
            if(routes.stream().anyMatch(r -> !before.providers().containsKey(r.provider()))) throw new BusinessRuleException("Nhà cung cấp không tồn tại.");
            boolean enabled=input.taskEnabled()==null?before.taskEnabled().get(task):input.taskEnabled().get(task);
            if(!enabled) continue;
            boolean changed=!routes.equals(before.tasks().get(task)) || !before.taskEnabled().get(task);
            if(changed && routes.stream().anyMatch(r->!eligible(task,r.provider())))
                throw new BusinessRuleException(task+": nhà cung cấp không hỗ trợ dữ liệu bắt buộc của chức năng.");
            boolean providerDisabled=before.tasks().get(task).stream().anyMatch(r->before.providers().get(r.provider()).enabled() && !input.providers().get(r.provider()).enabled());
            if(changed || providerDisabled) {
                boolean usable=routes.stream().anyMatch(r->{var p=input.providers().get(r.provider());return p.enabled() && (p.registered()==null?before.providers().get(r.provider()).registered() || p.keyAction()==KeyAction.REPLACE:p.registered())
                        && (p.keyAction()==KeyAction.REPLACE || p.keyAction()==KeyAction.KEEP && before.providers().get(r.provider()).keyConfigured()) && eligible(task,r.provider());});
                if(!usable) throw new BusinessRuleException(task+": không còn tuyến phù hợp. Thêm dự phòng hoặc tắt chức năng trước khi tắt nhà cung cấp.");
            }
        }
    }

    @Transactional
    public View credential(AiProvider provider,Credential input,UUID actor) {
        long revision=repository.revision(true);
        if(revision!=input.revision()) throw new ConflictException("Cấu hình đã thay đổi. Tải lại trước khi cập nhật API key.");
        if(input.keyAction()==KeyAction.KEEP) throw new BusinessRuleException("Chọn thay hoặc xóa API key.");
        String secret="";
        if(input.keyAction()==KeyAction.REPLACE) {
            String key=input.apiKey()==null?"":input.apiKey().trim();
            if(key.length()<10 || key.chars().anyMatch(Character::isWhitespace)) throw new BusinessRuleException("API key không hợp lệ.");
            secret=cipher.encrypt(key);
        }
        var p=get().providers().get(provider);
        if(p==null) throw new BusinessRuleException("Nhà cung cấp không tồn tại.");
        repository.provider(provider.name(),p.enabled(),secret,true,encode(p.models()));
        repository.providerChanged(provider.name(),actor,true);
        repository.audit(revision+1,actor,encode(List.of(provider+": "+(input.keyAction()==KeyAction.REPLACE?"thay API key":"xóa API key"))),
                encodeValue(List.of(new Change("PROVIDER",provider.name(),"KEY_CHANGED",null,Map.of("credentialUpdated",true)))));
        return get();
    }

    public void takeProbe(UUID actor) {
        if(!repository.takeProbe(actor)) throw new ProbeLimitException();
    }
    public AiModelClient client(AiProvider provider, Runtime runtime) {
        if (!provider.custom()) return clients.get(provider);
        String endpoint = runtime.endpoints().get(provider);
        return endpoint == null ? null : com.theieltsspells.shared.ai.infrastructure.AdditionalAiModelClients.custom(json,defaults,provider,endpoint);
    }

    @Transactional
    public View customProvider(AiProvider provider, CustomProvider input, UUID actor) {
        long revision=repository.revision(true);
        if(input.revision()!=revision) throw new ConflictException("Cấu hình đã thay đổi. Tải lại trước khi lưu nhà cung cấp.");
        boolean create=provider==null;
        var before=get();
        if(create && before.providers().keySet().stream().filter(AiProvider::custom).count()>=50)
            throw new BusinessRuleException("Tối đa 50 nhà cung cấp tùy chỉnh.");
        var id=create?AiProvider.valueOf("CUSTOM_"+UUID.randomUUID()):provider;
        var old=before.providers().get(id);
        if(!create && (!id.custom() || old==null)) throw new BusinessRuleException("Nhà cung cấp tùy chỉnh không tồn tại.");
        String name=input.name().trim();
        if(name.chars().anyMatch(Character::isISOControl)) throw new BusinessRuleException("Tên nhà cung cấp không hợp lệ.");
        if(repository.nameExists(name,id.name())) throw new ConflictException("Tên nhà cung cấp đã tồn tại.");
        String endpoint=com.theieltsspells.shared.ai.infrastructure.CustomAiEndpoint.validate(input.baseUrl(),defaults.isAllowPrivateCustomEndpoints());
        if(new HashSet<>(input.models()).size()!=input.models().size()) throw new BusinessRuleException("Danh sách model không được trùng lặp.");
        if(!create && before.tasks().values().stream().flatMap(List::stream).anyMatch(r -> r.provider().equals(id) && !input.models().contains(r.model())))
            throw new BusinessRuleException("Đổi các tuyến đang dùng model trước khi xóa model khỏi danh sách.");
        if(input.keyAction()==KeyAction.CLEAR || create && input.keyAction()!=KeyAction.REPLACE)
            throw new BusinessRuleException("Nhà cung cấp mới cần API key. Dùng thao tác riêng để xóa key.");
        String secret=null;
        if(input.keyAction()==KeyAction.REPLACE) {
            String key=input.apiKey()==null?"":input.apiKey().trim();
            if(key.length()<10 || key.chars().anyMatch(Character::isWhitespace)) throw new BusinessRuleException("API key không hợp lệ.");
            secret=cipher.encrypt(key);
        } else {
            for(var row:repository.providers()) if(id.name().equals(row.get("provider"))) secret=(String)row.get("encrypted_key");
        }
        if(create) repository.createCustom(id.name(),name,endpoint,secret,encode(input.models()));
        else {
            repository.provider(id.name(),old.enabled(),secret,true,encode(input.models()));
            repository.customProvider(id.name(),name,endpoint);
        }
        repository.providerChanged(id.name(),actor,create || input.keyAction()==KeyAction.REPLACE || !endpoint.equals(old.baseUrl()));
        var values=Map.of("name",name,"baseUrl",endpoint,"models",input.models(),"credentialUpdated",input.keyAction()==KeyAction.REPLACE);
        repository.audit(revision+1,actor,encode(List.of(name+(create?": thêm nhà cung cấp tùy chỉnh":": cập nhật nhà cung cấp tùy chỉnh"))),
                encodeValue(List.of(new Change("PROVIDER",id.name(),create?"CREATE":"UPDATE",old==null?null:Map.of("name",old.name(),"baseUrl",old.baseUrl(),"models",old.models()),values))));
        return get();
    }
    public static class ProbeLimitException extends RuntimeException { }

    public Runtime preview(Trial input) {
        var before=get();var configuration=input.configuration();
        validate(configuration,before);
        if(configuration.providers().values().stream().anyMatch(p->p.keyAction()!=KeyAction.KEEP)) throw new BusinessRuleException("Chạy thử chỉ sử dụng API key đã lưu.");
        var active=runtime();var enabled=new LinkedHashMap<AiProvider,Boolean>();
        configuration.providers().forEach((p,v)->enabled.put(p,v.enabled() && (v.registered()==null?before.providers().get(p).registered():v.registered())));
        return new Runtime(active.revision(),active.keys(),enabled,configuration.tasks(),configuration.taskEnabled()==null?before.taskEnabled():configuration.taskEnabled(),configuration.policy()==null?active.policy():configuration.policy(),active.endpoints());
    }

    public ProbeResult test(Probe input,java.util.function.Function<AiGenerationRequest,AiGenerationResult> execution) {
        java.util.Objects.requireNonNull(execution);
        long version=repository.keyVersion(input.provider().name());
        var config=runtime(); var client=client(input.provider(),config);
        if (client==null || !Boolean.TRUE.equals(config.enabled().get(input.provider())) || config.keys().get(input.provider()).isBlank())
            throw new BusinessRuleException("Nhà cung cấp đang tắt hoặc chưa có API key. Lưu cấu hình trước khi kiểm tra.");
        long start=System.nanoTime();
        try {
            var request=new AiGenerationRequest("Reply briefly.","Say OK.",128,0.1,null,true,Duration.ofSeconds(20));
            execution.apply(request);
            var result=new ProbeResult(true,"Kết nối thành công, model đã phản hồi.",(System.nanoTime()-start)/1_000_000,Instant.now(),input.model(),List.of());
            repository.probe(input.provider().name(),version,false,encodeValue(result));return result;
        } catch (com.theieltsspells.shared.application.CodedApiException exception) {
            throw exception;
        } catch (Exception exception) {
            String message="Không thể kết nối. Kiểm tra API key, model, hạn mức và thử lại.";
            if (exception instanceof AiProviderException e) message=switch(e.kind()) {
                case PROVIDER_CONFIGURATION -> "API key hoặc quyền truy cập nhà cung cấp không hợp lệ.";
                case MODEL_UNAVAILABLE -> "Model không tồn tại hoặc tài khoản chưa được cấp quyền sử dụng.";
                case TRANSIENT -> "Nhà cung cấp đang quá tải, hết hạn mức hoặc kết nối quá thời gian.";
                default -> message;
            };
            var result=new ProbeResult(false,message,(System.nanoTime()-start)/1_000_000,Instant.now(),input.model(),List.of());
            repository.probe(input.provider().name(),version,false,encodeValue(result));return result;
        }
    }

    public ProbeResult authenticate(AiProvider provider) {
        long version=repository.keyVersion(provider.name());var config=runtime();var client=client(provider,config);
        if(client==null || config.keys().get(provider).isBlank()) throw new BusinessRuleException("Chưa có API key. Lưu API key trước khi kiểm tra.");
        long start=System.nanoTime();ProbeResult result;
        try {
            var models=client.listModels(config.keys().get(provider));
            boolean publicCatalog=provider==AiProvider.NVIDIA;
            result=new ProbeResult(true,publicCatalog?"Danh mục NVIDIA công khai đã phản hồi. Chưa xác minh key; chạy thử model để kiểm tra quyền inference."
                    : "Đã truy cập API danh sách model bằng key đã lưu. Chưa xác nhận quyền chạy từng model.",
                    (System.nanoTime()-start)/1_000_000,Instant.now(),null,models,publicCatalog?"PUBLIC_CATALOG":"AUTHENTICATION");
        } catch(Exception e) {
            String message=e instanceof AiProviderException error && error.kind()==AiProviderException.Kind.PROVIDER_CONFIGURATION
                    ? "API key hoặc quyền truy cập không hợp lệ." : "Không thể xác minh key. Kiểm tra quyền, hạn mức và kết nối nhà cung cấp.";
            result=new ProbeResult(false,message,(System.nanoTime()-start)/1_000_000,Instant.now(),null,List.of());
        }
        repository.probe(provider.name(),version,true,encodeValue(result));return result;
    }

    @Transactional(readOnly=true)
    public PageResponse<History> history(int page,int size) {
        return history(page,size,new AiSettingsRepository.HistoryFilter(null,null,null,null,null,null));
    }
    @Transactional(readOnly=true)
    public PageResponse<History> history(int page,int size,AiSettingsRepository.HistoryFilter filter) {
        if(filter.from()!=null && filter.to()!=null && !filter.to().isAfter(filter.from())) throw new BusinessRuleException("Khoảng thời gian không hợp lệ.");
        long total=repository.historyCount(filter);
        var content=repository.history(page,size,filter).stream().map(row -> new History(((Number)row.get("id")).longValue(),((Number)row.get("revision")).longValue(),
                (UUID)row.get("actor_id"),(String)row.get("actor_name"),decode((String)row.get("changes")),((java.sql.Timestamp)row.get("created_at")).toInstant(),decodeDetails((String)row.get("details")))).toList();
        int pages=(int)Math.ceil((double)total/size);
        return new PageResponse<>(content,page,size,total,pages,page==0,page+1>=pages);
    }
    @Transactional(readOnly=true)
    public List<Map<String,Object>> actors() {return repository.actors();}
    private String encode(List<String> values) {
        try { return json.writeValueAsString(values); } catch(Exception e) { throw new IllegalStateException("Cannot encode AI configuration history"); }
    }
    private String encodeValue(Object value) {
        try {return json.writeValueAsString(value);} catch(Exception e) {throw new IllegalStateException("Cannot encode AI configuration");}
    }
    private ProbeResult readProbe(String value) {
        if(value==null)return null;
        try {return json.readValue(value,ProbeResult.class);} catch(Exception e) {throw new IllegalStateException("Cannot read connection check");}
    }
    private List<Change> decodeDetails(String value) {
        try {return value==null?List.of():json.readValue(value,new TypeReference<List<Change>>(){});} catch(Exception e) {throw new IllegalStateException("Cannot read audit detail");}
    }
    private List<String> decode(String value) {
        try { return json.readValue(value,new TypeReference<List<String>>(){}); } catch(Exception e) { throw new IllegalStateException("Cannot read AI configuration history"); }
    }
}
