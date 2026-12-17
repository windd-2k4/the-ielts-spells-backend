package com.theieltsspells.studentportal.application;
import org.junit.jupiter.api.Test;
import java.time.*;
import static org.assertj.core.api.Assertions.assertThat;
class StudentLearningGapServiceTests {
    @Test void daysUseVietnamMidnightInsteadOfUtc() {
        var before = Clock.fixed(Instant.parse("2026-12-14T16:59:59Z"),ZoneOffset.UTC);
        var after = Clock.fixed(Instant.parse("2026-12-14T17:00:00Z"),ZoneOffset.UTC);
        var exam = LocalDate.parse("2026-12-16");
        assertThat(StudentLearningGapService.daysRemaining(exam,before)).isEqualTo(2);
        assertThat(StudentLearningGapService.daysRemaining(exam,after)).isEqualTo(1);
        assertThat(StudentLearningGapService.daysRemaining(null,after)).isNull();
        assertThat(StudentLearningGapService.daysRemaining(LocalDate.parse("2026-12-01"),after)).isZero();
    }
}
