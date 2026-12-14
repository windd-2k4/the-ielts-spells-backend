package com.theieltsspells.progress.application.dto;

import java.time.OffsetDateTime;
import java.util.List;

public record VocabularyStudyResponse(
        double desiredRetention,
        int dailyNewLimit,
        int newRemainingToday,
        int dueCount,
        int newCount,
        int missingMeaningCount,
        OffsetDateTime nextDueAt,
        OffsetDateTime serverNow,
        List<StudyCard> cards
) {
    public record StudyCard(
            VocabularyNotebookResponse.Card card,
            String state,
            int reviewCount,
            Double stability,
            Double difficulty,
            Double retrievability,
            OffsetDateTime dueAt,
            List<ReviewOption> options
    ) {}
    public record ReviewOption(VocabularyReviewRating rating, OffsetDateTime dueAt) {}
}
