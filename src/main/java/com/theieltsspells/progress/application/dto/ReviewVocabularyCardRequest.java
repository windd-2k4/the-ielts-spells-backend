package com.theieltsspells.progress.application.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record ReviewVocabularyCardRequest(
        @NotNull UUID reviewId,
        @NotNull VocabularyReviewRating rating,
        @NotNull @Min(0) Integer expectedReviewCount
) {}
