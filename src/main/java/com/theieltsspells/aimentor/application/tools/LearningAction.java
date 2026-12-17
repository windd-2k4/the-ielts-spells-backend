package com.theieltsspells.aimentor.application.tools;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.*;

/** Backend action state and receipt, independent from LLM generation lifecycle. */
public record LearningAction(UUID id,UUID generationId,String tool,int schemaVersion,String classification,
                             String status,long revision,Instant expiresAt,Map<String,Object> preview,JsonNode arguments,
                             Map<String,Object> result,String resourceKind,UUID resourceId,String errorCode,
                             String freshness,boolean canConfirm,Instant confirmedAt,Instant finishedAt) {
    public record Confirm(@NotNull UUID requestId,@PositiveOrZero long revision) { }
    public record Edit(@PositiveOrZero long revision,@NotNull JsonNode arguments) { }
}
