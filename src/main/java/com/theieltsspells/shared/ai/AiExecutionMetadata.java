package com.theieltsspells.shared.ai;

import java.util.UUID;

/** Additive, secret-free provenance. Quota is internal, never a provider balance. */
public record AiExecutionMetadata(String source,AiProvider provider,String model,UUID businessRequestId,
        int inferenceCount,boolean governed) { }
