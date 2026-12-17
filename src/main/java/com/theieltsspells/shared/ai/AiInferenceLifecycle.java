package com.theieltsspells.shared.ai;

/** Per-inference accounting. A rejected reservation prevents the provider call, including a retry. */
public interface AiInferenceLifecycle {
    void before(AiProvider provider, String model, int attempt);
    void after(AiRouteAttempt attempt, boolean validResponse);
}
