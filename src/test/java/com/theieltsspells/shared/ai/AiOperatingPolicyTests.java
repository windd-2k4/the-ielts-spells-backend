package com.theieltsspells.shared.ai;

import org.junit.jupiter.api.Test;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AiOperatingPolicyTests {
    final AtomicInteger calls=new AtomicInteger();
    AiProviderRouter router(AiOperatingPolicy policy,java.util.function.Function<String,String> generate) {
        var client=new AiModelClient() {
            public AiProvider provider(){return AiProvider.NVIDIA;}
            public boolean isConfigured(){return true;}
            public AiGenerationResult generate(String model,AiGenerationRequest request){calls.incrementAndGet();return new AiGenerationResult(provider(),model,generate.apply(model));}
        };
        var settings=mock(AiSettingsService.class);
        var runtime=new AiSettingsService.Runtime(12,Map.of(AiProvider.NVIDIA,"fake-key"),Map.of(AiProvider.NVIDIA,true),
                Map.of(AiTaskType.CHAT,List.of(new AiSettingsService.Route(AiProvider.NVIDIA,"primary"),new AiSettingsService.Route(AiProvider.NVIDIA,"fallback"))),
                Map.of(AiTaskType.CHAT,true),policy);
        when(settings.runtime()).thenReturn(runtime);
        return new AiProviderRouter(List.of(client),new AiRoutingProperties(),settings);
    }
    AiGenerationRequest request(){return new AiGenerationRequest("","test",100,0.1,null,true,Duration.ofSeconds(5));}
    @Test void retriesTransientErrorsEvenWhenCrossModelFallbackIsDisabled() {
        var router=router(new AiOperatingPolicy(null,10,1,0,0,false,false,false,false),model->{
            if(calls.get()==1)throw new AiProviderException(AiProviderException.Kind.TRANSIENT,"transient");return "OK";});
        assertThat(router.execute(AiTaskType.CHAT,request(),AiGenerationResult::content)).isEqualTo("OK");
        assertThat(calls.get()).isEqualTo(2);
    }
    @Test void fallbackPolicyStopsAfterRetriesAreExhausted() {
        var router=router(new AiOperatingPolicy(null,10,1,0,0,false,true,true,true),model->{throw new AiProviderException(AiProviderException.Kind.TRANSIENT,"transient");});
        assertThatThrownBy(()->router.execute(AiTaskType.CHAT,request(),AiGenerationResult::content)).isInstanceOf(AiRoutingException.class);
        assertThat(calls.get()).isEqualTo(2);
    }
    @Test void modelUnavailableFallsBackWithoutRetryingAndPreservesOrder() {
        var router=router(new AiOperatingPolicy(null,10,3,0,0,true,true,true,true),model->{
            if(model.equals("primary"))throw new AiProviderException(AiProviderException.Kind.MODEL_UNAVAILABLE,"missing");return model;});
        assertThat(router.execute(AiTaskType.CHAT,request(),AiGenerationResult::content)).isEqualTo("fallback");
        assertThat(calls.get()).isEqualTo(2);
    }
    @Test void invalidInputNeverFallsBackEvenWithAllPoliciesEnabled() {
        var router=router(new AiOperatingPolicy(null,10,3,0,0,true,true,true,true),model->{throw new AiProviderException(AiProviderException.Kind.INVALID_REQUEST,"bad input");});
        assertThatThrownBy(()->router.execute(AiTaskType.CHAT,request(),AiGenerationResult::content)).isInstanceOf(AiRoutingException.class);
        assertThat(calls.get()).isEqualTo(1);
    }
    @Test void chainBudgetIsAWallClockLimitAndCancelsSlowCalls() {
        var router=router(new AiOperatingPolicy(null,1,0,0,0,true,true,true,true),model->{
            try{Thread.sleep(5000);}catch(InterruptedException e){Thread.currentThread().interrupt();}return "late";});
        long started=System.nanoTime();
        assertThatThrownBy(()->router.execute(AiTaskType.CHAT,request(),AiGenerationResult::content)).isInstanceOf(AiRoutingException.class).hasMessageContaining("ngân sách");
        assertThat(Duration.ofNanos(System.nanoTime()-started)).isLessThan(Duration.ofSeconds(3));
        assertThat(calls.get()).isEqualTo(1);
    }
}
