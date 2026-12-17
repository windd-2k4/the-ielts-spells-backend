package com.theieltsspells.shared.ai;

import java.util.*;
import java.util.function.BiFunction;

/** Dependency-inverted port implemented by the existing credential resolver, never by business modules. */
public interface AiBusinessAccess {
    enum BusinessFeature { MENTOR, QUICK_SPEAKING, WRITING_SELF, SPEAKING_SELF, EXAMINER_SELF, DICTIONARY_SELF,
        MANAGEMENT_IMPORT, MATERIAL_GENERATION, ASSIGNMENT_EVALUATION, OFFICIAL_PLACEMENT, OPERATIONS }
    enum Data { CHAT, LEARNING_TEXT, ESSAY, TRANSCRIPT, AUDIO, IMAGE }
    record Status(BusinessFeature feature,String source,AiProvider provider,String model,boolean governed,
            boolean ready,String reason,boolean official) { }
    Status status(UUID owner,BusinessFeature feature,AiTaskType task,Set<Data> data);
    <T> T systemPreview(UUID actor,AiTaskType task,AiGenerationRequest request,AiResultDecoder<T> decoder,AiSettingsService.Runtime runtime);
    AiGenerationResult systemProbe(UUID actor,AiProvider provider,String model,AiGenerationRequest request);
    record Call(UUID owner,BusinessFeature feature,UUID businessRequestId,AiTaskType task,List<AiProvider> providerOrder,Set<Data> dataClasses,Runnable authorize) {
        public Call(UUID owner,BusinessFeature feature,UUID businessRequestId,AiTaskType task,List<AiProvider> providerOrder,Set<Data> dataClasses) {
            this(owner,feature,businessRequestId,task,providerOrder,dataClasses,()->{});
        }
        public Call {
            Objects.requireNonNull(owner);Objects.requireNonNull(feature);Objects.requireNonNull(businessRequestId);Objects.requireNonNull(task);
            providerOrder=providerOrder==null?null:List.copyOf(providerOrder);dataClasses=Set.copyOf(dataClasses);
            if(dataClasses.isEmpty())throw new IllegalArgumentException("Data classification required");
            Objects.requireNonNull(authorize);
        }
    }
    <T> T execute(Call call,AiGenerationRequest request,AiResultDecoder<T> decoder,BiFunction<T,AiExecutionMetadata,T> decorate);
    default <T> T execute(Call call,AiGenerationRequest request,AiResultDecoder<T> decoder) {
        return execute(call,request,decoder,(value,metadata)->value);
    }
}
