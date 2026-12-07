package com.theieltsspells.testing.application;

import java.time.OffsetDateTime;

final class ReadingAttemptTiming {
    private ReadingAttemptTiming() { }

    static long elapsedSeconds(long budget, OffsetDateTime expiresAt, OffsetDateTime submittedAt, Long pausedRemaining) {
        long remaining = pausedRemaining != null ? pausedRemaining
                : expiresAt == null || submittedAt == null ? 0
                : expiresAt.toEpochSecond() - submittedAt.toEpochSecond();
        return Math.max(0, Math.min(budget, budget - Math.max(0, remaining)));
    }
}
