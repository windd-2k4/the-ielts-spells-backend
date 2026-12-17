package com.theieltsspells.shared.ai;

/** Transport result only; never carries credentials or prompts. */
public record AiRouteAttempt(AiProvider provider, String model, AiGenerationResult result,
                             AiProviderException failure, long latencyMs) { }
