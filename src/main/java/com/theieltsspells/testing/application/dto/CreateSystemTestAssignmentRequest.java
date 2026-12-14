package com.theieltsspells.testing.application.dto;

import jakarta.validation.constraints.*;
import java.time.OffsetDateTime;
import java.util.UUID;

public record CreateSystemTestAssignmentRequest(
        @NotNull UUID testVersionId,
        OffsetDateTime opensAt,
        @NotNull OffsetDateTime closesAt,
        @NotNull @Min(1) Short maxAttempts,
        @NotBlank @Pattern(regexp = "PRACTICE|EXAM") String mode,
        @Min(1) Integer durationSeconds,
        Boolean showResultAfterSubmit,
        @Size(max = 2000) String instructions
) {}
