package com.theieltsspells.testing.application.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.util.UUID;

public record SpeakingSupportPromptRequest(
        @NotNull UUID clientPromptId,
        @NotNull UUID examinerTurnId,
        @PositiveOrZero long stateVersion,
        @NotNull SpeakingSupportPromptType type
) {}
