package com.theieltsspells.aimentor.application.access;

import com.theieltsspells.aimentor.infrastructure.access.AiAccessRepository;
import com.theieltsspells.shared.ai.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import static com.theieltsspells.aimentor.application.access.AiAccessTypes.*;

/** Only application services select Feature; controllers never accept a business-origin override. */
@Service
public class AiCredentialResolver implements AiBusinessAccess {
    private final AiAccessRepository repository;
    private final AiConnectionsService connections;
    private final PersonalAiCipher cipher;
    private final AiProviderRouter router;
    private final AiSettingsService settings;
    private final AiUsageService usage;
    private final AiMigrationService migration;
    private final com.theieltsspells.aimentor.application.tools.LearningToolRegistry tools;
    public AiCredentialResolver(AiAccessRepository repository,AiConnectionsService connections,PersonalAiCipher cipher,
            AiProviderRouter router,AiSettingsService settings,AiUsageService usage,com.theieltsspells.aimentor.application.tools.LearningToolRegistry tools,AiMigrationService migration) {
        this.repository=repository;this.connections=connections;this.cipher=cipher;this.router=router;this.settings=settings;this.usage=usage;this.tools=tools;this.migration=migration;
    }

    /** Existing business callers keep their own decoder and domain writes. Source is pinned, never cost-fallback. */
    public <T> T executeBusiness(UUID owner,Feature feature,UUID businessId,AiTaskType task,
            List<AiProvider> order,AiGenerationRequest request,AiResultDecoder<T> decoder,
            java.util.Set<AiMigrationTypes.DataClass> classes) {
        return executeBusiness(owner,feature,businessId,task,order,request,decoder,classes,(value,metadata)->value);
    }
    @Override
    public AiBusinessAccess.Status status(UUID owner,BusinessFeature businessFeature,AiTaskType task,java.util.Set<AiBusinessAccess.Data> data) {
        Feature feature=Feature.valueOf(businessFeature.name());
        boolean governed=migration.enabled(feature);
        var policy=repository.policy(feature);
        var pref=repository.preferences(owner).stream().filter(p->p.feature()==feature).findFirst().orElse(null);
        Source source=!feature.official()&&pref!=null?pref.source():Source.SYSTEM;
        AiProvider provider=null;String model=null;
        try {
            if(source==Source.PERSONAL&&!governed)throw new AiAccessException(HttpStatus.SERVICE_UNAVAILABLE,"MIGRATION_DISABLED","Tích hợp đang tạm dừng.");
            if(!policy.enabled()||governed&&!repository.configuration(cipher.available()).enabled())throw AiAccessException.denied();
            if(!feature.official()&&pref==null&&repository.count("select count(*) from ai_learning_data_consents where owner_id=? and feature=?",owner,feature.name())>0)
                throw new AiAccessException(HttpStatus.CONFLICT,"CREDENTIAL_CHANGED","Kết nối đã thay đổi.");
            boolean consent=pref!=null&&pref.source()==Source.PERSONAL&&CONSENT_VERSION.equals(pref.consentVersion())&&pref.consentAt()!=null;
            if(!AiSourcePolicy.candidates(feature,policy.policy(),source,consent).contains(source))throw AiAccessException.denied();
            var runtime=settings.runtime();
            if(!Boolean.TRUE.equals(runtime.taskEnabled().get(task)))throw AiAccessException.denied();
            var routes=runtime.tasks().getOrDefault(task,List.of()).stream().filter(r->Boolean.TRUE.equals(runtime.enabled().get(r.provider()))
                    &&(source==Source.PERSONAL?r.provider()==pref.provider()&&repository.provider(r.provider()).models().contains(r.model()):!runtime.keys().getOrDefault(r.provider(),"").isBlank())).toList();
            if(routes.isEmpty())throw failure("MODEL_NOT_SUPPORTED");
            var route=routes.getFirst();provider=route.provider();model=route.model();
            if(governed) {
                long version=0;
                if(source==Source.SYSTEM&&repository.count("select count(*) from student_profiles where user_id=?",owner)>0)connections.requireEligible(owner,provider);
                if(source==Source.PERSONAL) {
                    connections.requireEligible(owner,provider);
                    var selected=provider;
                    var c=repository.connections(owner).stream().filter(k->k.provider()==selected&&k.enabled()).findFirst().orElseThrow(AiAccessException::denied);
                    version=repository.stored(owner,c.id()).credentialVersion();
                }
                migration.requireData(owner,feature,provider,model,task,data.stream().map(d->AiMigrationTypes.DataClass.valueOf(d.name())).collect(java.util.stream.Collectors.toSet()),source,version);
            }
            return new AiBusinessAccess.Status(businessFeature,source.name(),provider,model,governed,true,null,feature.official());
        } catch(AiAccessException e) {return new AiBusinessAccess.Status(businessFeature,source.name(),provider,model,governed,false,e.code(),feature.official());}
    }
    @Override
    public <T> T execute(AiBusinessAccess.Call call,AiGenerationRequest request,AiResultDecoder<T> decoder,
            java.util.function.BiFunction<T,AiExecutionMetadata,T> decorate) {
        return executeBusiness(call.owner(),AiAccessTypes.Feature.valueOf(call.feature().name()),call.businessRequestId(),call.task(),call.providerOrder(),request,decoder,
                call.dataClasses().stream().map(d->AiMigrationTypes.DataClass.valueOf(d.name())).collect(java.util.stream.Collectors.toSet()),decorate,call.authorize());
    }
    public <T> T executeBusiness(UUID owner,Feature feature,UUID businessId,AiTaskType task,
            List<AiProvider> order,AiGenerationRequest request,AiResultDecoder<T> decoder,
            java.util.Set<AiMigrationTypes.DataClass> classes,java.util.function.BiFunction<T,AiExecutionMetadata,T> decorate) {
        return executeBusiness(owner,feature,businessId,task,order,request,decoder,classes,decorate,()->{});
    }
    private <T> T executeBusiness(UUID owner,Feature feature,UUID businessId,AiTaskType task,
            List<AiProvider> order,AiGenerationRequest request,AiResultDecoder<T> decoder,
            java.util.Set<AiMigrationTypes.DataClass> classes,java.util.function.BiFunction<T,AiExecutionMetadata,T> decorate,Runnable authorize) {
        return executeBusiness(owner,feature,businessId,task,order,request,decoder,classes,decorate,authorize,null);
    }
    @Override public <T> T systemPreview(UUID actor,AiTaskType task,AiGenerationRequest request,AiResultDecoder<T> decoder,AiSettingsService.Runtime draft) {
        return executeBusiness(actor,Feature.OPERATIONS,UUID.randomUUID(),task,null,request,decoder,java.util.Set.of(),(value,metadata)->value,()->{},draft);
    }
    @Override public AiGenerationResult systemProbe(UUID actor,AiProvider provider,String model,AiGenerationRequest request) {
        var runtime=settings.runtime();
        var policy=new AiOperatingPolicy(20,30,0,0,0,false,false,false,false);
        var draft=new AiSettingsService.Runtime(runtime.revision(),runtime.keys(),runtime.enabled(),
                java.util.Map.of(AiTaskType.CHAT,List.of(new AiSettingsService.Route(provider,model))),java.util.Map.of(AiTaskType.CHAT,true),policy,runtime.endpoints());
        return systemPreview(actor,AiTaskType.CHAT,request,result->result,draft);
    }
    private <T> T executeBusiness(UUID owner,Feature feature,UUID businessId,AiTaskType task,
            List<AiProvider> order,AiGenerationRequest request,AiResultDecoder<T> decoder,
            java.util.Set<AiMigrationTypes.DataClass> classes,java.util.function.BiFunction<T,AiExecutionMetadata,T> decorate,Runnable authorize,AiSettingsService.Runtime draft) {
        if(owner==null||businessId==null)throw AiAccessException.denied();
        if(repository.count("select count(*) from profiles where id=? and is_active",owner)!=1)throw AiAccessException.denied();
        authorize.run();
        var requiredClasses=new java.util.HashSet<>(classes);
        if(!request.images().isEmpty())requiredClasses.add(AiMigrationTypes.DataClass.IMAGE);
        if(!request.audio().isEmpty())requiredClasses.add(AiMigrationTypes.DataClass.AUDIO);
        var preference=repository.preferences(owner).stream().filter(p->p.feature()==feature).findFirst().orElse(null);
        if(!feature.official()&&preference==null&&repository.count("select count(*) from ai_learning_data_consents where owner_id=? and feature=?",owner,feature.name())>0)
            throw new AiAccessException(HttpStatus.CONFLICT,"CREDENTIAL_CHANGED","Kết nối đã thay đổi. Hãy chọn lại nguồn AI trong cài đặt.");
        boolean personal=!feature.official()&&preference!=null&&preference.source()==Source.PERSONAL;
        var policy=repository.policy(feature);
        boolean consent=preference!=null&&CONSENT_VERSION.equals(preference.consentVersion())&&preference.consentAt()!=null;
        if(!policy.enabled()||!AiSourcePolicy.candidates(feature,policy.policy(),personal?Source.PERSONAL:Source.SYSTEM,personal&&consent).contains(personal?Source.PERSONAL:Source.SYSTEM))throw AiAccessException.denied();
        if(!migration.enabled(feature)) {
            if(personal)throw new AiAccessException(HttpStatus.SERVICE_UNAVAILABLE,"MIGRATION_DISABLED","Tính năng AI cá nhân đang tạm dừng. Vui lòng kiểm tra cài đặt kết nối.");
            AiResultDecoder<T> legacy=r->decorate.apply(decoder.decode(r),new AiExecutionMetadata("SYSTEM",r.provider(),r.model(),businessId,0,false));
            if(draft!=null)return router.preview(task,request,legacy,draft);
            return order==null?router.execute(task,request,legacy):router.execute(task,order,request,legacy);
        }
        if(!repository.configuration(cipher.available()).enabled()||!policy.enabled())throw AiAccessException.denied();
        AiDataDisclosurePolicy.requireSafe(request.systemPrompt(),request.userPrompt());
        if(request.systemPrompt().length()+request.userPrompt().length()>policy.maxInputChars()||request.maxOutputTokens()>policy.maxOutputTokens())
            throw new AiAccessException(HttpStatus.UNPROCESSABLE_ENTITY,"REQUEST_LIMIT_EXCEEDED","Yêu cầu vượt giới hạn AI của tính năng.");
        Source source=personal?Source.PERSONAL:Source.SYSTEM;
        var executionRuntime=draft==null?settings.runtime():draft;
        com.theieltsspells.aimentor.infrastructure.access.AiAccessRepository.StoredConnection stored=null;
        String model=null;
        if(personal) {
            connections.requireEligible(owner,preference.provider());
            var metadata=repository.connections(owner).stream().filter(c->c.provider()==preference.provider()&&c.enabled()).findFirst().orElseThrow(AiAccessException::denied);
            stored=repository.stored(owner,metadata.id());
            var runtime=settings.runtime();
            // Select only a task-configured, explicitly approved model. No arbitrary model aliases.
            var chosen=runtime.tasks().getOrDefault(task,List.of()).stream()
                    .filter(r->r.provider()==preference.provider()&&repository.provider(r.provider()).models().contains(r.model()))
                    .filter(r->order==null||order.contains(r.provider())).findFirst().orElseThrow(()->failure("MODEL_NOT_SUPPORTED"));
            model=chosen.model();
            if(!router.supportsExplicitInput(stored.provider(),request))throw failure("MODEL_NOT_SUPPORTED");
            migration.requireData(owner,feature,stored.provider(),model,task,requiredClasses,source,stored.credentialVersion());
        }
        usage.claimBusiness(owner,feature,businessId);
        var pinned=stored;
        var pinnedModel=model;
        int[] inferenceCount={0};
        var lifecycle=new AiInferenceLifecycle() {
            private int sequence;
            private UUID reservation;
            public void before(AiProvider provider,String actualModel,int retry) {
                authorize.run();
                var fresh=repository.policy(feature);
                if(!migration.enabled(feature)||!repository.configuration(cipher.available()).enabled()||!fresh.enabled())throw AiAccessException.denied();
                var currentRuntime=settings.runtime();
                if(pinned==null&&currentRuntime.revision()!=executionRuntime.revision())
                    throw new AiAccessException(HttpStatus.CONFLICT,"CREDENTIAL_CHANGED","Cấu hình nguồn AI đã thay đổi. Hãy gửi yêu cầu mới.");
                if(pinned!=null&&(!Boolean.TRUE.equals(currentRuntime.taskEnabled().get(task))||!Boolean.TRUE.equals(currentRuntime.enabled().get(provider))
                        ||currentRuntime.tasks().getOrDefault(task,List.of()).stream().noneMatch(r->r.provider()==provider&&r.model().equals(actualModel))))throw AiAccessException.denied();
                if(pinned!=null) {
                    connections.requireEligible(owner,provider);
                    var current=repository.stored(owner,pinned.id());
                    var pref=repository.preferences(owner).stream().filter(p->p.feature()==feature).findFirst().orElseThrow(AiAccessException::denied);
                    if(!current.metadata().enabled()||current.credentialVersion()!=pinned.credentialVersion()||pref.source()!=Source.PERSONAL
                            ||pref.provider()!=provider||!CONSENT_VERSION.equals(pref.consentVersion())||fresh.policy()==Policy.SYSTEM_ONLY)throw AiAccessException.denied();
                } else {
                    if(fresh.policy()==Policy.PERSONAL_ONLY)throw AiAccessException.denied();
                    if(!feature.official()&&repository.preferences(owner).stream().anyMatch(p->p.feature()==feature&&p.source()==Source.PERSONAL))
                        throw new AiAccessException(HttpStatus.CONFLICT,"CREDENTIAL_CHANGED","Lựa chọn nguồn AI đã thay đổi. Hãy gửi yêu cầu mới.");
                }
                if(!requiredClasses.isEmpty()) {
                    if(source==Source.SYSTEM&&repository.count("select count(*) from student_profiles where user_id=?",owner)>0)connections.requireEligible(owner,provider);
                    migration.requireData(owner,feature,provider,actualModel,task,requiredClasses,source,pinned==null?0:pinned.credentialVersion());
                }
                // Bytes are a conservative upper bound for text tokenization; images/audio need separate verified budgets.
                long tokens=(long)request.systemPrompt().getBytes(java.nio.charset.StandardCharsets.UTF_8).length
                        +request.userPrompt().getBytes(java.nio.charset.StandardCharsets.UTF_8).length+request.maxOutputTokens();
                tokens+=request.images().stream().mapToLong(i->i.base64Data().length()).sum()+request.audio().stream().mapToLong(a->a.base64Data().length()).sum();
                reservation=usage.reserveInference(owner,fresh,businessId,++sequence,source,tokens,retry-1,(request.timeout().toMillis()+999)/1000);
                inferenceCount[0]=sequence;
            }
            public void after(AiRouteAttempt attempt,boolean valid) {
                usage.finishInference(owner,reservation,source,pinned==null?null:pinned.id(),pinned==null?0:pinned.credentialVersion(),attempt,valid);
            }
        };
        AiResultDecoder<T> detailed=r->decorate.apply(decoder.decode(r),new AiExecutionMetadata(source.name(),r.provider(),r.model(),businessId,inferenceCount[0],true));
        try {
            if(pinned==null)return draft==null?router.executeGoverned(task,order,request,detailed,executionRuntime,lifecycle):router.previewGoverned(task,request,detailed,draft,lifecycle);
            String secret=cipher.decrypt(owner,pinned.id(),pinned.provider().name(),pinned.keyId(),pinned.ciphertext());
            return router.executeWithCredential(task,request,pinned.provider(),pinnedModel,secret,"PERSONAL:"+pinned.id(),pinned.credentialVersion(),null,detailed,lifecycle);
        } catch(AiRoutingException e) {throw failure(code(e)).withRetryAfterSeconds(retryAfter(e));}
    }
    public TestResult test(UUID owner,UUID connectionId,ConnectionTest input) {
        var stored=repository.stored(owner,connectionId);
        if(!CONSENT_VERSION.equals(input.consentVersion())) throw AiAccessException.denied();
        return execute(owner,Feature.CONNECTION_TEST,input.clientRequestId(),stored.provider(),input.model(),stored.id(),
                new AiGenerationRequest("Return only OK.","Synthetic Smart IELTS connection check. Return OK.",64,0.1,null,true,Duration.ofSeconds(20)));
    }
    public TestResult execute(UUID owner,Feature feature,UUID clientId,AiProvider selectedProvider,String selectedModel,
            UUID explicitConnection,AiGenerationRequest request) {
        var policy=repository.policy(feature);
        if(!repository.configuration(cipher.available()).enabled() || !policy.enabled()) throw AiAccessException.denied();
        if(request.systemPrompt().length()+request.userPrompt().length()>policy.maxInputChars() || request.maxOutputTokens()>policy.maxOutputTokens()
                || !request.audio().isEmpty() || !request.images().isEmpty())
            throw new AiAccessException(HttpStatus.UNPROCESSABLE_ENTITY,"MODEL_NOT_SUPPORTED","Yêu cầu vượt giới hạn hoặc định dạng chưa được hỗ trợ.");
        var preference=repository.preferences(owner).stream().filter(p->p.feature()==feature).findFirst().orElse(null);
        boolean explicit=feature==Feature.CONNECTION_TEST;
        boolean consent=explicit || preference!=null && CONSENT_VERSION.equals(preference.consentVersion()) && preference.consentAt()!=null;
        var sources=AiSourcePolicy.candidates(feature,policy.policy(),explicit?Source.PERSONAL:preference==null?Source.SYSTEM:preference.source(),consent);
        if(explicit && policy.policy()!=Policy.PERSONAL_ONLY) throw AiAccessException.denied();
        long reserve=(long)((request.systemPrompt()+request.userPrompt()).getBytes(java.nio.charset.StandardCharsets.UTF_8).length+request.maxOutputTokens())*36;
        var operating=settings.get().policy();
        UUID requestId=usage.reserve(owner,policy,clientId,sources.getFirst(),reserve);
        String error="PROVIDER_UNAVAILABLE"; UUID lastCredential=null; long version=0;
        Integer retryAfter=null;
        long deadline=System.nanoTime()+Duration.ofSeconds(60).toNanos();
        try {
            sourceLoop: for(Source source:sources) {
                try {
                    if(source==Source.PERSONAL) {
                        AiProvider provider=explicit?selectedProvider:preference==null?null:preference.provider();
                        if(provider==null) throw AiAccessException.denied();
                        connections.requireEligible(owner,provider);
                        var metadata=explicit?repository.stored(owner,explicitConnection).metadata():repository.connections(owner).stream()
                                .filter(c->c.provider().equals(provider)).findFirst().orElseThrow(AiAccessException::denied);
                        var stored=repository.stored(owner,metadata.id());lastCredential=stored.id();version=stored.credentialVersion();
                        if(!metadata.enabled()) throw new AiAccessException(HttpStatus.UNPROCESSABLE_ENTITY,"CREDENTIAL_DISABLED","Kết nối cá nhân đang tắt.");
                        var models=repository.provider(provider).models();
                        String model=explicit?selectedModel:models.stream().findFirst().orElseThrow(AiAccessException::denied);
                        if(!models.contains(model)) throw new AiAccessException(HttpStatus.UNPROCESSABLE_ENTITY,"MODEL_NOT_SUPPORTED","Model chưa được phê duyệt cho kết nối cá nhân.");
                        var key=cipher.decrypt(owner,stored.id(),provider.name(),stored.keyId(),stored.ciphertext());
                        UUID credentialId=stored.id();long credentialVersion=stored.credentialVersion();
                        var result=router.executeWithCredential(AiTaskType.CHAT,bounded(request,deadline),provider,model,key,"PERSONAL:"+credentialId,version,
                                a->usage.attempt(requestId,source,credentialId,credentialVersion,a));
                        usage.complete(owner,requestId,credentialId,version,null,source);
                        return result(requestId,source,result);
                    }
                    var runtime=settings.runtime();
                    if(!Boolean.TRUE.equals(runtime.taskEnabled().get(AiTaskType.CHAT))) throw AiAccessException.denied();
                    for(var route:runtime.tasks().getOrDefault(AiTaskType.CHAT,List.of()).stream().limit(8).toList()) {
                        if(!Boolean.TRUE.equals(runtime.enabled().get(route.provider())) || runtime.keys().getOrDefault(route.provider(),"").isBlank() || route.provider().custom()) continue;
                        try {
                            connections.requireEligible(owner,route.provider());
                            var result=router.executeWithCredential(AiTaskType.CHAT,bounded(request,deadline),route.provider(),route.model(),runtime.keys().get(route.provider()),
                                    "HYBRID_SYSTEM",runtime.revision(),a->usage.attempt(requestId,source,null,0,a));
                            usage.complete(owner,requestId,null,0,null,source);return result(requestId,source,result);
                        } catch(AiRoutingException failure) {
                            error=code(failure);
                            retryAfter=retryAfter(failure);
                            if("PROVIDER_RATE_LIMITED".equals(error)||!permitsFallback(failure,operating)) break sourceLoop;
                        }
                    }
                } catch(AiRoutingException failure) {
                    error=code(failure);
                    retryAfter=retryAfter(failure);
                    if("PROVIDER_RATE_LIMITED".equals(error)||!permitsFallback(failure,operating)) break;
                } catch(AiAccessException failure) {
                    error=failure.code();
                    if("ACCESS_DENIED".equals(error)) break;
                    if("CREDENTIAL_DISABLED".equals(error)&&!operating.fallbackAuth()) break;
                    if("MODEL_NOT_SUPPORTED".equals(error)&&!operating.fallbackUnavailable()) break;
                }
            }
            throw failure(error).withRetryAfterSeconds(retryAfter);
        } catch(Exception failure) {
            if(failure instanceof AiAccessException access) {
                error=access.code();
                if(access.retryAfterSeconds()!=null) retryAfter=access.retryAfterSeconds();
            }
            usage.complete(owner,requestId,lastCredential,version,error);
            throw failure(error).withRetryAfterSeconds(retryAfter);
        }
    }
    public record TutorOption(Source source,AiProvider provider,String model) { }
    public record TutorOptions(boolean enabled,int maxInputChars,int maxOutputTokens,String policy,
            java.util.List<TutorOption> options) { }

    public TutorOptions tutorOptions(UUID owner) {return tutorOptions(owner,Feature.TUTOR);}
    public TutorOptions tutorOptions(UUID owner,Feature feature) {
        if(feature!=Feature.TUTOR&&feature!=Feature.MISTAKE_EXPLANATION)throw AiAccessException.denied();
        var policy=repository.policy(feature);
        var options=new java.util.ArrayList<TutorOption>();
        boolean personalEnabled=repository.configuration(cipher.available()).enabled();
        boolean featureEnabled=policy.enabled()&&(feature==Feature.TUTOR || personalEnabled);
        if(featureEnabled) {
            var runtime=settings.runtime();
            if(Boolean.TRUE.equals(runtime.taskEnabled().get(AiTaskType.CHAT))) {
                for(var route:runtime.tasks().getOrDefault(AiTaskType.CHAT,List.of())) {
                    if(policy.policy()==Policy.PERSONAL_ONLY || !Boolean.TRUE.equals(runtime.enabled().get(route.provider()))
                            || runtime.keys().getOrDefault(route.provider(),"").isBlank()) continue;
                    try {
                        if(feature==Feature.TUTOR)connections.requireSystemTutorEligible(owner,route.provider());
                        else connections.requireEligible(owner,route.provider());
                        if(router.supportsTextStreaming(route.provider()) && (feature==Feature.TUTOR || repository.provider(route.provider()).models().contains(route.model())))
                            options.add(new TutorOption(Source.SYSTEM,route.provider(),route.model()));
                    } catch(RuntimeException ignored) { /* Metadata only: a disallowed provider is not an available option. */ }
                }
                var pref=repository.preferences(owner).stream().filter(p->p.feature()==feature).findFirst().orElse(null);
                if(personalEnabled && policy.policy()!=Policy.SYSTEM_ONLY && pref!=null && pref.source()==Source.PERSONAL
                        && CONSENT_VERSION.equals(pref.consentVersion()) && pref.consentAt()!=null && pref.provider()!=null) {
                    try {connections.requireEligible(owner,pref.provider());
                        boolean enabled=repository.connections(owner).stream().anyMatch(c->c.provider().equals(pref.provider())&&c.enabled());
                        if(enabled && router.supportsTextStreaming(pref.provider()) && Boolean.TRUE.equals(runtime.enabled().get(pref.provider())))
                            for(String model:repository.provider(pref.provider()).models()) options.add(new TutorOption(Source.PERSONAL,pref.provider(),model));
                    } catch(RuntimeException ignored) { }
                }
            }
        }
        return new TutorOptions(featureEnabled,Math.min(4000,policy.maxInputChars()),
                Math.min(2048,policy.maxOutputTokens()),policy.policy().name(),options.stream().distinct().toList());
    }

    public record TutorRequestLimits(int maxInputChars,int maxOutputTokens,int maxContextBytes) { }
    /** Sizing only. streamTutorPinned still resolves fresh eligibility, credentials and quota. */
    public TutorRequestLimits tutorRequestLimits(Feature feature) {
        if(feature!=Feature.TUTOR&&feature!=Feature.MISTAKE_EXPLANATION)throw AiAccessException.denied();
        var policy=repository.policy(feature);
        return new TutorRequestLimits(Math.min(4000,policy.maxInputChars()),
                Math.min(2048,policy.maxOutputTokens()),Math.min(18000,policy.maxInputChars()));
    }

    public int tutorContextLimit(Feature feature) {return repository.policy(feature).maxInputChars();}
    /** Phase 2 Tutor caller. Resolves fresh metadata/consent per generation; pins exactly one stream. */
    public void streamTutor(UUID owner,UUID clientId,TutorAiSelection selection,AiChatRequest input,
            AiCancellation cancellation,TutorStreamListener listener) {streamTutor(owner,clientId,selection,input,cancellation,listener,Feature.TUTOR);}
    public void streamTutor(UUID owner,UUID clientId,TutorAiSelection selection,AiChatRequest input,
            AiCancellation cancellation,TutorStreamListener listener,Feature feature) {
        streamTutorPinned(owner,clientId,selection,input,cancellation,listener,feature,null);
    }
    public record TutorPin(Source source,AiProvider provider,String model,UUID credentialId,long credentialVersion) { }
    public record TutorRun(TutorPin pin,UUID usageRequestId,AiGenerationResult result) { }
    /** Policy/metadata recheck for a confirmed business action; never decrypts or invokes a provider. */
    public void requireToolPin(UUID owner,Feature feature,TutorPin pin) {
        if(!tools.nativeSupported(pin.provider(),pin.model())||tutorOptions(owner,feature).options().stream().noneMatch(o->o.source()==pin.source()&&o.provider().equals(pin.provider())&&o.model().equals(pin.model())))throw AiAccessException.denied();
        connections.requireEligible(owner,pin.provider());
        if(!repository.provider(pin.provider()).learningContextEnabled())throw AiAccessException.denied();
        if(pin.credentialId()!=null) {
            var stored=repository.stored(owner,pin.credentialId());
            if(stored.credentialVersion()!=pin.credentialVersion()||!stored.provider().equals(pin.provider()))throw AiAccessException.denied();
        } else if(settings.runtime().revision()!=pin.credentialVersion())throw new AiAccessException(HttpStatus.CONFLICT,"CREDENTIAL_CHANGED","Nguồn AI đã thay đổi; hãy tạo đề xuất mới.");
    }
    /** One inference, using the existing resolver/reservation/router. Continuations cannot change credentials. */
    public TutorRun streamTutorPinned(UUID owner,UUID clientId,TutorAiSelection selection,AiChatRequest input,
            AiCancellation cancellation,TutorStreamListener listener,Feature feature,TutorPin pinned) {
        if(feature!=Feature.TUTOR&&feature!=Feature.MISTAKE_EXPLANATION)throw AiAccessException.denied();
        var policy=repository.policy(feature);
        if(!policy.enabled()) throw AiAccessException.denied();
        if(input.turns().stream().mapToInt(t->t.content().length()).sum()+input.systemInstruction().length()>policy.maxInputChars()
                ||input.maxOutputTokens()>policy.maxOutputTokens()) throw failure("MODEL_NOT_SUPPORTED");
        var pref=repository.preferences(owner).stream().filter(p->p.feature()==feature).findFirst().orElse(null);
        Source defaultSource=feature==Feature.TUTOR||pref==null?Source.SYSTEM:pref.source();
        Source requested=selection!=null&&selection.source()!=null?selection.source():defaultSource;
        if((requested==Source.PERSONAL || feature!=Feature.TUTOR) && !repository.configuration(cipher.available()).enabled())throw AiAccessException.denied();
        boolean consent=pref!=null&&pref.source()==Source.PERSONAL&&pref.consentAt()!=null&&CONSENT_VERSION.equals(pref.consentVersion());
        if(requested==Source.PERSONAL&&(!consent||policy.policy()==Policy.SYSTEM_ONLY)) throw AiAccessException.denied();
        if(requested==Source.SYSTEM&&policy.policy()==Policy.PERSONAL_ONLY) throw AiAccessException.denied();
        var candidates=AiSourcePolicy.candidates(feature,policy.policy(),requested,consent);
        if(pinned!=null) {
            if(!candidates.contains(pinned.source()))throw AiAccessException.denied();
            candidates=List.of(pinned.source());
        }
        var available=tutorOptions(owner,feature).options();
        TutorOption chosen=null;
        for(Source source:candidates) {
            chosen=available.stream().filter(o->o.source()==source)
                    .filter(o->pinned==null||o.provider().equals(pinned.provider())&&o.model().equals(pinned.model()))
                    .filter(o->selection==null||selection.provider()==null||o.provider().equals(selection.provider()))
                    .filter(o->selection==null||selection.model()==null||o.model().equals(selection.model())).findFirst().orElse(null);
            if(chosen!=null)break;
        }
        if(chosen==null) throw failure("MODEL_NOT_SUPPORTED");
        var option=chosen;
        if(!input.tools().isEmpty()&&!tools.nativeSupported(option.provider(),option.model()))
            throw new AiAccessException(HttpStatus.UNPROCESSABLE_ENTITY,"TOOL_MODEL_NOT_SUPPORTED","Model hiện chưa được xác minh cho thao tác học tập. Bạn vẫn có thể dùng chat thông thường.");
        if(option.source()==Source.SYSTEM && feature==Feature.TUTOR)connections.requireSystemTutorEligible(owner,option.provider());
        else connections.requireEligible(owner,option.provider());
        String secret;UUID credential=null;long version;String scope;
        if(option.source()==Source.PERSONAL) {
            var metadata=repository.connections(owner).stream().filter(c->c.provider().equals(option.provider())&&c.enabled()).findFirst().orElseThrow(AiAccessException::denied);
            var stored=repository.stored(owner,metadata.id());credential=stored.id();version=stored.credentialVersion();scope="PERSONAL:"+credential;
            secret=cipher.decrypt(owner,credential,option.provider().name(),stored.keyId(),stored.ciphertext());
        } else {
            var runtime=settings.runtime();
            if(!Boolean.TRUE.equals(runtime.taskEnabled().get(AiTaskType.CHAT))||!Boolean.TRUE.equals(runtime.enabled().get(option.provider())))throw AiAccessException.denied();
            secret=runtime.keys().getOrDefault(option.provider(),"");version=runtime.revision();scope="HYBRID_SYSTEM";
            if(secret.isBlank())throw failure("CREDENTIAL_DISABLED");
        }
        if(pinned!=null&&(!java.util.Objects.equals(credential,pinned.credentialId())||version!=pinned.credentialVersion()))
            throw new AiAccessException(HttpStatus.CONFLICT,"CREDENTIAL_CHANGED","Nguồn AI đã thay đổi; hãy gửi yêu cầu mới.");
        cancellation.check();
        UUID requestId=usage.reserve(owner,policy,clientId,option.source(),(long)input.inputBytes()+input.maxOutputTokens());
        UUID credentialId=credential;long credentialVersion=version;
        var measured=new Long[2];long start=System.nanoTime();String error=null;
        try {
            listener.started(requestId,option.source(),option.provider(),option.model());
            var result=router.streamWithCredential(option.provider(),option.model(),secret,scope,version,input,cancellation,new AiTextStream() {
                public void delta(String value) {cancellation.check();listener.delta(value);}
                public void usage(Long i,Long o) {measured[0]=i;measured[1]=o;listener.usage(i,o);}
                public void toolCall(AiToolCall call) {cancellation.check();listener.toolCall(call);}
            });
            measured[0]=result.inputTokens();measured[1]=result.outputTokens();
            return new TutorRun(new TutorPin(option.source(),option.provider(),option.model(),credentialId,credentialVersion),requestId,result);
        } catch(java.util.concurrent.CancellationException cancelled) {error="CANCELLED";throw cancelled;}
          catch(AiProviderException provider) {error=code(provider);throw failure(error).withRetryAfterSeconds(retryAfter(provider));}
          catch(RuntimeException failure) {error=failure instanceof AiAccessException access?access.code():"PROVIDER_UNAVAILABLE";throw failure;}
        finally {
            var partial=new AiGenerationResult(option.provider(),option.model(),"",measured[0],measured[1]);
            var failure=error==null?null:new AiProviderException(AiProviderException.Kind.TRANSIENT,"Stream ended without completion");
            usage.streamAttempt(requestId,option.source(),credentialId,credentialVersion,new AiRouteAttempt(option.provider(),option.model(),partial,failure,Duration.ofNanos(System.nanoTime()-start).toMillis()),error);
            usage.complete(owner,requestId,credentialId,credentialVersion,error,option.source());
        }
    }

    private AiGenerationRequest bounded(AiGenerationRequest r,long deadline) {
        long remaining=deadline-System.nanoTime();
        if(remaining<=0) throw failure("REQUEST_TIMEOUT");
        return new AiGenerationRequest(r.systemPrompt(),r.userPrompt(),r.maxOutputTokens(),r.temperature(),r.responseMimeType(),r.disableReasoning(),
                Duration.ofNanos(Math.min(remaining,r.timeout().toNanos())));
    }
    private boolean permitsFallback(Throwable failure,AiOperatingPolicy policy) {
        for(Throwable e=failure;e!=null;e=e.getCause()) if(e instanceof AiProviderException provider) return policy.permits(provider.kind());
        return false;
    }
    private Integer retryAfter(Throwable failure) {
        for(Throwable e=failure;e!=null;e=e.getCause()) if(e instanceof AiProviderException p && p.retryAfter()!=null)
            return (int)Math.clamp((p.retryAfter().toMillis()+999)/1000,0,Integer.MAX_VALUE);
        return null;
    }
    private TestResult result(UUID id,Source source,AiGenerationResult result) {
        return new TestResult(true,source,result.provider(),result.model(),Instant.now(),id,
                result.inputTokens()!=null&&result.outputTokens()!=null,result.inputTokens(),result.outputTokens());
    }
    public static String code(Throwable failure) {
        for(Throwable e=failure;e!=null;e=e.getCause()) if(e instanceof AiProviderException p) {
            if(p.httpStatus()!=null && p.httpStatus()==429) return "PROVIDER_RATE_LIMITED";
            return switch(p.kind()) {
                case PROVIDER_CONFIGURATION -> "INVALID_CREDENTIAL";
                case MODEL_UNAVAILABLE -> "MODEL_NOT_SUPPORTED";
                case INVALID_REQUEST -> "ACCESS_DENIED";
                case INVALID_RESPONSE -> "PROVIDER_UNAVAILABLE";
                case TRANSIENT -> p.getMessage().toLowerCase(java.util.Locale.ROOT).contains("timeout")?"REQUEST_TIMEOUT":"PROVIDER_UNAVAILABLE";
            };
        }
        return "PROVIDER_UNAVAILABLE";
    }
    private AiAccessException failure(String code) {
        HttpStatus status=switch(code) {
            case "INVALID_CREDENTIAL","CREDENTIAL_DISABLED","MODEL_NOT_SUPPORTED" -> HttpStatus.UNPROCESSABLE_ENTITY;
            case "ACCESS_DENIED" -> HttpStatus.FORBIDDEN;
            case "PERSONAL_QUOTA_EXCEEDED","SYSTEM_QUOTA_EXCEEDED","PROVIDER_RATE_LIMITED" -> HttpStatus.TOO_MANY_REQUESTS;
            case "REQUEST_TIMEOUT" -> HttpStatus.GATEWAY_TIMEOUT;
            default -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        return new AiAccessException(status,code,"Không thể hoàn tất yêu cầu AI. Kiểm tra kết nối, quyền và hạn mức rồi thử lại.");
    }
}
