package com.theieltsspells.testing.application;

import org.junit.jupiter.api.Test;
import java.time.OffsetDateTime;
import static org.assertj.core.api.Assertions.assertThat;

class ReadingAttemptTimingTests {
    @Test
    void excludesTimeSpentPausedAndBoundsExpiredAttempts() {
        var submitted = OffsetDateTime.parse("2026-12-07T10:00:00Z");
        assertThat(ReadingAttemptTiming.elapsedSeconds(2400, submitted.plusSeconds(2340), submitted, null)).isEqualTo(60);
        assertThat(ReadingAttemptTiming.elapsedSeconds(2400, submitted.minusHours(4), submitted, 2300L)).isEqualTo(100);
        assertThat(ReadingAttemptTiming.elapsedSeconds(2400, submitted.minusHours(4), submitted, null)).isEqualTo(2400);
    }
}
