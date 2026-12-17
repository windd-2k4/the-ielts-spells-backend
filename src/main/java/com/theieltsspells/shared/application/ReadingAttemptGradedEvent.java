package com.theieltsspells.shared.application;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record ReadingAttemptGradedEvent(
        UUID attemptId,
        UUID learnerId,
        UUID testVersionId,
        String skill,
        String title,
        OffsetDateTime submittedAt,
        List<QuestionEvidence> evidence,
        String source
) {
    public ReadingAttemptGradedEvent {
        evidence = List.copyOf(evidence);
        source = source == null ? "PRACTICE" : source;
    }

    public ReadingAttemptGradedEvent(UUID attemptId, UUID learnerId, UUID testVersionId,
                                     String skill, String title, OffsetDateTime submittedAt,
                                     List<QuestionEvidence> evidence) {
        this(attemptId, learnerId, testVersionId, skill, title, submittedAt, evidence, "PRACTICE");
    }

    public record QuestionEvidence(
            String questionKey,
            String questionType,
            boolean answered,
            Boolean correct
    ) {
    }
}

