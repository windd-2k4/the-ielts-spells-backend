package com.theieltsspells.shared.ai;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

@Slf4j
@Service
public class AiProviderRouter {

    private final Map<AiProvider, AiModelClient> clients = new LinkedHashMap<>();
    private final AiRoutingProperties properties;
    private final AiSettingsService settings;
    private final Map<ModelKey, CircuitState> circuits = new ConcurrentHashMap<>();
    private final Map<ProviderKey, Instant> providerCooldowns = new ConcurrentHashMap<>();
    private final Map<ProviderKey, Instant> rateLimitedUntil = new ConcurrentHashMap<>();

    public AiProviderRouter(List<AiModelClient> clients, AiRoutingProperties properties) {
        this(clients, properties, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public AiProviderRouter(List<AiModelClient> clients, AiRoutingProperties properties, AiSettingsService settings) {
        for (AiModelClient client : clients) this.clients.put(client.provider(), client);
        this.properties = properties;
        this.settings = settings;
    }

    public Duration timeoutFor(AiTaskType taskType) {
        return properties.timeoutFor(taskType);
    }

    public boolean supportsTextStreaming(AiProvider provider) {
        var client=clients.get(provider);return client!=null&&!provider.custom()&&client.supportsExplicitCredentials()&&client.supportsTextStreaming();
    }

    public boolean supportsExplicitInput(AiProvider provider, AiGenerationRequest request) {
        var client=clients.get(provider);
        return client!=null && !provider.custom() && client.supportsExplicitCredentials()
                && (request.images().isEmpty() || client.supportsImages())
                && (request.audio().isEmpty() || client.supportsAudio());
    }

    /** Existing System routing with accounting at the actual inference boundary. */
    public <T> T executeGoverned(AiTaskType task,List<AiProvider> order,AiGenerationRequest request,
            AiResultDecoder<T> decoder,AiInferenceLifecycle lifecycle) {
        return execute(task,order,request,decoder,settings==null?null:settings.runtime(),"SYSTEM",null,lifecycle);
    }
    public <T> T executeGoverned(AiTaskType task,List<AiProvider> order,AiGenerationRequest request,
            AiResultDecoder<T> decoder,AiSettingsService.Runtime runtime,AiInferenceLifecycle lifecycle) {
        return execute(task,order,request,decoder,runtime,"SYSTEM",null,lifecycle);
    }

    /** A stream is pinned to one credential/model. Never replay it on another route after content is emitted. */
    public AiGenerationResult streamWithCredential(AiProvider provider,String model,String apiKey,String scope,long version,
            AiChatRequest request,AiCancellation cancel,AiTextStream listener) {
        if(!supportsTextStreaming(provider)) throw new AiProviderException(AiProviderException.Kind.MODEL_UNAVAILABLE,"Streaming model is not supported");
        var key=new ModelKey(provider,model,version,scope);
        if(circuitOpen(key)||providerCircuitOpen(new ProviderKey(provider,version,scope)))
            throw new AiProviderException(AiProviderException.Kind.TRANSIENT,"AI stream circuit is unavailable");
        var timer=Thread.ofVirtual().start(()->{
            try {Thread.sleep(request.timeout());cancel.timeout();}catch(InterruptedException ignored){Thread.currentThread().interrupt();}
        });
        try {
            cancel.check();
            var result=clients.get(provider).stream(model,request,apiKey,cancel,listener);
            cancel.check();recordSuccess(key);return result;
        } catch(AiProviderException e) {recordFailure(key);throw e;}
        finally {timer.interrupt();}
    }

    public <T> T execute(AiTaskType taskType, AiGenerationRequest request, AiResultDecoder<T> decoder) {
        return execute(taskType, null, request, decoder);
    }

    public <T> T execute(AiTaskType taskType, List<AiProvider> providerOrder,
                         AiGenerationRequest request, AiResultDecoder<T> decoder) {
        return execute(taskType,providerOrder,request,decoder,settings==null?null:settings.runtime());
    }

    public <T> T preview(AiTaskType taskType,AiGenerationRequest request,AiResultDecoder<T> decoder,AiSettingsService.Runtime draft) {
        return execute(taskType,null,request,decoder,draft);
    }
    public <T> T previewGoverned(AiTaskType task,AiGenerationRequest request,AiResultDecoder<T> decoder,
            AiSettingsService.Runtime draft,AiInferenceLifecycle lifecycle) {
        return execute(task,null,request,decoder,draft,"SYSTEM",null,lifecycle);
    }

    private <T> T execute(AiTaskType taskType,List<AiProvider> providerOrder,AiGenerationRequest request,
                          AiResultDecoder<T> decoder,AiSettingsService.Runtime config) {
        return execute(taskType,providerOrder,request,decoder,config,"SYSTEM",null);
    }

    /** Explicit credential execution is isolated from all legacy System-Key circuits. */
    public AiGenerationResult executeWithCredential(AiTaskType task, AiGenerationRequest request,
            AiProvider provider, String model, String apiKey, String credentialScope, long version,
            java.util.function.Consumer<AiRouteAttempt> observer) {
        return executeWithCredential(task,request,provider,model,apiKey,credentialScope,version,observer,value->value,null);
    }

    public <T> T executeWithCredential(AiTaskType task,AiGenerationRequest request,AiProvider provider,
            String model,String apiKey,String credentialScope,long version,
            java.util.function.Consumer<AiRouteAttempt> observer,AiResultDecoder<T> decoder,AiInferenceLifecycle lifecycle) {
        AiModelClient adapter=clients.get(provider);
        if(adapter==null || !adapter.supportsExplicitCredentials()) throw new AiRoutingException("Explicit credentials are not supported");
        var view=settings==null?null:settings.get();
        var routes=java.util.Map.of(task,java.util.List.of(new AiSettingsService.Route(provider,model)));
        var enabled=view==null?true:view.providers().containsKey(provider)&&view.providers().get(provider).enabled();
        var policy=view==null?new AiOperatingPolicy(20,30,0,0,0,false,false,false,false):view.policy();
        var bounded=new AiOperatingPolicy(policy.requestTimeoutSeconds()==null?20:Math.min(20,policy.requestTimeoutSeconds()),
                Math.min(60,policy.totalBudgetSeconds()),policy.maxRetries(),policy.initialBackoffMs(),policy.maxBackoffMs(),false,false,false,false);
        if(lifecycle!=null)bounded=new AiOperatingPolicy(policy.requestTimeoutSeconds(),policy.totalBudgetSeconds(),policy.maxRetries(),
                policy.initialBackoffMs(),policy.maxBackoffMs(),false,false,false,false);
        var config=new AiSettingsService.Runtime(version,Map.of(provider,apiKey),Map.of(provider,enabled),routes,
                Map.of(task,view==null||Boolean.TRUE.equals(view.taskEnabled().get(task))),bounded);
        return execute(task,null,request,decoder,config,credentialScope,observer,lifecycle);
    }

    private <T> T execute(AiTaskType taskType,List<AiProvider> providerOrder,AiGenerationRequest request,
                          AiResultDecoder<T> decoder,AiSettingsService.Runtime config,String scope,
                          java.util.function.Consumer<AiRouteAttempt> observer) {
        return execute(taskType,providerOrder,request,decoder,config,scope,observer,null);
    }

    private <T> T execute(AiTaskType taskType,List<AiProvider> providerOrder,AiGenerationRequest request,
                          AiResultDecoder<T> decoder,AiSettingsService.Runtime config,String scope,
                          java.util.function.Consumer<AiRouteAttempt> observer,AiInferenceLifecycle lifecycle) {
        Throwable lastFailure = null;
        boolean configuredProviderFound = false;
        boolean capableProviderFound = false;
        var policy=config==null?new AiOperatingPolicy(null,3600,Math.clamp(properties.getRetry().getMaxRetriesPerModel(),0,3),
                (int)Math.clamp(properties.getRetry().getInitialBackoffMillis(),0,30000),
                (int)Math.clamp(properties.getRetry().getMaxBackoffMillis(),0,60000),true,true,true,true):config.policy();
        long deadline=System.nanoTime()+Duration.ofSeconds(policy.totalBudgetSeconds()).toNanos();
        if(observer!=null || lifecycle!=null) deadline=Math.min(deadline,System.nanoTime()+request.timeout().toNanos());
        if (config != null && !config.taskEnabled().get(taskType)) {
            throw new AiRoutingException("Chức năng AI đang được Admin tắt.");
        }
        long revision = config == null ? -1 : config.revision();
        var routes = config == null
                ? (providerOrder == null ? properties.providersFor(taskType) : providerOrder).stream()
                    .flatMap(p -> properties.modelsFor(p, taskType).stream().map(m -> new AiSettingsService.Route(p,m))).toList()
                : config.tasks().get(taskType);
        if (providerOrder != null && config != null) {
            var configuredRoutes = routes;
            routes = providerOrder.stream().flatMap(p -> configuredRoutes.stream().filter(r -> r.provider().equals(p))).toList();
        }

        for (var route : routes) {
            AiProvider provider = route.provider();
            AiModelClient client = provider.custom() && settings != null && config != null ? settings.client(provider, config) : clients.get(provider);
            if (client == null || (config == null ? !client.isConfigured()
                    : !config.enabled().get(provider) || config.keys().get(provider).isBlank())) {
                log.debug("AI provider {} is not configured; skipping it for {}", provider, taskType);
                continue;
            }
            configuredProviderFound = true;
            if (!request.images().isEmpty() && !client.supportsImages()) {
                log.debug("AI provider {} does not support image input; skipping it for {}", provider, taskType);
                continue;
            }
            if (!request.audio().isEmpty() && !client.supportsAudio()) {
                log.debug("AI provider {} does not support audio input; skipping it for {}", provider, taskType);
                continue;
            }
            capableProviderFound = true;
            if(lifecycle!=null) {
                var until=rateLimitedUntil.get(new ProviderKey(provider,revision,scope));
                if(until!=null&&until.isAfter(Instant.now()))throw new AiRoutingException("Credential rate limit is still active",
                        new AiProviderException(AiProviderException.Kind.TRANSIENT,"Provider rate limited").metadata(429,Duration.between(Instant.now(),until)));
            }
            if (providerCircuitOpen(new ProviderKey(provider, revision, scope))) {
                log.debug("AI provider circuit is open for {}; trying the next provider", provider);
                continue;
            }
            List<String> models = List.of(route.model());
            if (models.isEmpty()) {
                log.warn("AI provider {} has no models configured for {}", provider, taskType);
                continue;
            }

            boolean providerConfigurationFailure = false;
            for (String model : models) {
                ModelKey key = new ModelKey(provider, model, revision, scope);
                if (circuitOpen(key)) {
                    log.debug("AI circuit is open for provider={} model={}; trying the next route", provider, model);
                    continue;
                }

                int maxAttempts = policy.maxRetries()+1;
                for (int attempt = 1; attempt <= maxAttempts; attempt++) {
                    long remaining=deadline-System.nanoTime();
                    if(remaining<=0) throw new AiRoutingException("Đã hết ngân sách thời gian cho chuỗi AI.");
                    Duration timeout=policy.requestTimeoutSeconds()==null?request.timeout():Duration.ofSeconds(policy.requestTimeoutSeconds());
                    timeout=Duration.ofNanos(Math.min(timeout.toNanos(),remaining));
                    var boundedRequest=new AiGenerationRequest(request.systemPrompt(),request.userPrompt(),request.maxOutputTokens(),request.temperature(),request.responseMimeType(),request.disableReasoning(),timeout,request.images(),request.audio());
                    long startedAt = System.nanoTime();
                    boolean observed=false;
                    // Outside the provider catch: quota, consent and credential failures are not provider failures.
                    if(lifecycle!=null) lifecycle.before(provider,model,attempt);
                    AiGenerationResult inferenceResult=null;
                    AiProviderException inferenceFailure=null;
                    boolean validResponse=false;
                    try {
                        AiGenerationResult result = generate(client,model,boundedRequest,config==null?null:config.keys().get(provider));
                        inferenceResult=result;
                        if(observer!=null) { observer.accept(new AiRouteAttempt(provider,model,result,null,elapsedMillis(startedAt))); observed=true; }
                        T decoded = decoder.decode(result);
                        validResponse=true;
                        recordSuccess(key);
                        log.info("AI request succeeded task={} provider={} model={} attempt={} latencyMs={}",
                                taskType, provider, model, attempt, elapsedMillis(startedAt));
                        return decoded;
                    } catch (AiProviderException exception) {
                        inferenceFailure=exception;
                        lastFailure = exception;
                        if(observer!=null && !observed) observer.accept(new AiRouteAttempt(provider,model,null,exception,elapsedMillis(startedAt)));
                        log.warn("AI request failed task={} provider={} model={} attempt={} kind={} latencyMs={}",
                                taskType, provider, model, attempt, exception.kind(), elapsedMillis(startedAt));

                        if(lifecycle!=null && Integer.valueOf(429).equals(exception.httpStatus())) {
                            rateLimitedUntil.put(new ProviderKey(provider,revision,scope),Instant.now().plus(exception.retryAfter()==null?Duration.ofSeconds(60):exception.retryAfter()));
                            throw new AiRoutingException("Provider rate limited; credential fallback prohibited",exception);
                        }

                        if(exception.kind()==AiProviderException.Kind.TRANSIENT && attempt<maxAttempts) {
                            if((observer!=null || lifecycle!=null) && exception.retryAfter()!=null) {
                                long delay=exception.retryAfter().toMillis();
                                if(delay>=Duration.ofNanos(deadline-System.nanoTime()).toMillis()) throw new AiRoutingException("Provider retry exceeds request budget",exception);
                                try { Thread.sleep(delay); } catch(InterruptedException interrupted) { Thread.currentThread().interrupt();throw new AiRoutingException("AI request interrupted",exception); }
                            } else sleepBeforeRetry(attempt,policy,deadline);
                            continue;
                        }
                        if (!policy.permits(exception.kind())) {
                            throw new AiRoutingException("AI request is invalid and cannot be retried", exception);
                        }
                        if (exception.kind() == AiProviderException.Kind.PROVIDER_CONFIGURATION) {
                            providerConfigurationFailure = true;
                            providerCooldowns.put(new ProviderKey(provider, revision, scope), Instant.now());
                            break;
                        }
                        if (exception.kind() != AiProviderException.Kind.TRANSIENT || attempt == maxAttempts) {
                            recordFailure(key);
                            break;
                        }
                    } catch (Exception exception) {
                        lastFailure = exception;
                        recordFailure(key);
                        log.warn("AI response validation failed task={} provider={} model={} latencyMs={}",
                                taskType, provider, model, elapsedMillis(startedAt));
                        if(!policy.fallbackInvalidResponse()) throw new AiRoutingException("AI response is invalid; fallback disabled",exception);
                        break;
                    } finally {
                        if(lifecycle!=null) lifecycle.after(new AiRouteAttempt(provider,model,inferenceResult,inferenceFailure,elapsedMillis(startedAt)),validResponse);
                    }
                }
                if (providerConfigurationFailure) {
                    log.warn("AI provider {} is misconfigured; moving to the next provider", provider);
                    break;
                }
            }
        }

        if (!configuredProviderFound) {
            throw new AiRoutingException("No AI provider is configured");
        }
        if (!capableProviderFound) {
            throw new AiRoutingException("No configured AI provider supports the requested media input");
        }
        throw new AiRoutingException("All configured AI routes failed", lastFailure);
    }

    private boolean circuitOpen(ModelKey key) {
        CircuitState state = circuits.get(key);
        if (state == null || state.openedAt == null) return false;
        Duration cooldown = Duration.ofSeconds(Math.max(1,
                properties.getCircuitBreaker().getCooldownSeconds()));
        if (Instant.now().isAfter(state.openedAt.plus(cooldown))) {
            circuits.remove(key, state);
            return false;
        }
        return true;
    }

    private boolean providerCircuitOpen(ProviderKey provider) {
        Instant openedAt = providerCooldowns.get(provider);
        if (openedAt == null) return false;
        Duration cooldown = Duration.ofSeconds(Math.max(1,
                properties.getCircuitBreaker().getCooldownSeconds()));
        if (Instant.now().isAfter(openedAt.plus(cooldown))) {
            providerCooldowns.remove(provider, openedAt);
            return false;
        }
        return true;
    }

    private void recordSuccess(ModelKey key) {
        circuits.remove(key);
        providerCooldowns.remove(new ProviderKey(key.provider(), key.revision(), key.scope()));
    }

    private void recordFailure(ModelKey key) {
        int threshold = Math.max(1, properties.getCircuitBreaker().getFailureThreshold());
        circuits.compute(key, (ignored, current) -> {
            int failures = current == null ? 1 : current.failures + 1;
            return new CircuitState(failures, failures >= threshold ? Instant.now() : null);
        });
    }

    private void sleepBeforeRetry(int attempt,AiOperatingPolicy policy,long deadline) {
        long initial = policy.initialBackoffMs();
        long maximum = policy.maxBackoffMs();
        long exponential = initial == 0 ? 0 : initial * (1L << Math.min(attempt - 1, 10));
        long capped = Math.min(exponential, maximum);
        long jitter = capped == 0 ? 0 : ThreadLocalRandom.current().nextLong(Math.max(1, capped / 4 + 1));
        try {
            long remaining=Math.max(0,Duration.ofNanos(deadline-System.nanoTime()).toMillis());
            Thread.sleep(Math.min(remaining,Math.min(maximum, capped + jitter)));
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AiRoutingException("AI fallback was interrupted", exception);
        }
    }

    private AiGenerationResult generate(AiModelClient client,String model,AiGenerationRequest request,String key) throws Exception {
        var task=new java.util.concurrent.FutureTask<AiGenerationResult>(() -> key==null?client.generate(model,request):client.generate(model,request,key));
        Thread.ofVirtual().start(task);
        try {return task.get(request.timeout().toNanos(),java.util.concurrent.TimeUnit.NANOSECONDS);}
        catch(java.util.concurrent.TimeoutException e) {
            task.cancel(true);throw new AiProviderException(AiProviderException.Kind.TRANSIENT,"AI request timeout");
        } catch(InterruptedException e) {
            task.cancel(true);Thread.currentThread().interrupt();throw new AiProviderException(AiProviderException.Kind.INVALID_REQUEST,"AI request interrupted");
        } catch(java.util.concurrent.ExecutionException e) {
            if(e.getCause() instanceof Exception cause) throw cause;
            throw new IllegalStateException("AI request failed");
        }
    }

    private static long elapsedMillis(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000;
    }

    private record ModelKey(AiProvider provider, String model, long revision, String scope) { }
    private record ProviderKey(AiProvider provider, long revision, String scope) { }

    private static final class CircuitState {
        private final int failures;
        private final Instant openedAt;

        private CircuitState(int failures, Instant openedAt) {
            this.failures = failures;
            this.openedAt = openedAt;
        }
    }
}
