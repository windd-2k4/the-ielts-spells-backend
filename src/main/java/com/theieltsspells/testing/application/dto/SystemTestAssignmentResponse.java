package com.theieltsspells.testing.application.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record SystemTestAssignmentResponse(
        UUID id, UUID testVersionId, String title, String skill, String instructions,
        String mode, OffsetDateTime opensAt, OffsetDateTime closesAt, int maxAttempts,
        int durationMinutes, boolean showResultAfterSubmit, OffsetDateTime archivedAt,
        int attemptsCount, UUID activeAttemptId, java.util.Map<String, Object> coverImage
) {}
