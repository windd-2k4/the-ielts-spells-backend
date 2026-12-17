package com.theieltsspells.adaptivelearning.application.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record AdaptiveInterventionRequest(
        @NotNull UUID contentMappingId,
        @NotBlank @Size(max = 1000) String reason,
        @NotNull UUID courseId,
        @NotNull @jakarta.validation.constraints.Future java.time.OffsetDateTime lockedUntil
) {
}
