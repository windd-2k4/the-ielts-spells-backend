package com.theieltsspells.reporting.application.dto;

import com.theieltsspells.shared.web.PageResponse;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record StudentStudyActivityResponse(
        int activeDaysLast7,
        int activeDaysLast30,
        int totalVocabulary,
        int familiarVocabulary,
        int masteredVocabulary,
        List<Day> days,
        PageResponse<Card> notebook
) {
    public record Day(LocalDate date, int testAttempts, int flashcardReviews, int vocabularyAdded) {}

    public record Card(
            UUID id,
            String topic,
            String term,
            String meaning,
            String exampleSentence,
            String partOfSpeech,
            String note,
            String sourceLabel,
            String masteryStatus,
            OffsetDateTime createdAt,
            OffsetDateTime lastReviewedAt
    ) {}
}
