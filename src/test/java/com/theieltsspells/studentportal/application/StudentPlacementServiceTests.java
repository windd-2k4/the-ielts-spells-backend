package com.theieltsspells.studentportal.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.shared.application.ConflictException;
import com.theieltsspells.testing.PlacementAttemptAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class StudentPlacementServiceTests {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final PlacementAttemptAccess attempts = mock(PlacementAttemptAccess.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final StudentPlacementService service = new StudentPlacementService(jdbc, attempts, mapper);
    private final UUID placementId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();
    private final UUID reading = UUID.randomUUID();
    private final UUID listening = UUID.randomUUID();
    private final UUID writing1 = UUID.randomUUID();
    private final UUID writing2 = UUID.randomUUID();
    private final UUID speaking = UUID.randomUUID();
    private final OffsetDateTime completedAt = OffsetDateTime.now();
    private boolean missingReading;
    private boolean alreadyCompleted;

    @BeforeEach
    @SuppressWarnings({"rawtypes", "unchecked"})
    void placementRows() {
        doAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            RowMapper rowMapper = invocation.getArgument(1);
            ResultSet rs = mock(ResultSet.class);
            if (sql.contains("for update")) {
                when(rs.getObject("id", UUID.class)).thenReturn(placementId);
                when(rs.getObject("student_id", UUID.class)).thenReturn(studentId);
                when(rs.getString("status")).thenAnswer(ignored -> alreadyCompleted ? "COMPLETED" : "IN_PROGRESS");
                when(rs.getObject("reading_attempt_id", UUID.class)).thenAnswer(ignored -> missingReading ? null : reading);
                when(rs.getObject("listening_attempt_id", UUID.class)).thenReturn(listening);
                when(rs.getObject("writing_t1_attempt_id", UUID.class)).thenReturn(writing1);
                when(rs.getObject("writing_t2_attempt_id", UUID.class)).thenReturn(writing2);
                when(rs.getObject("speaking_attempt_id", UUID.class)).thenReturn(speaking);
            } else if (sql.contains("order by created_at")) {
                when(rs.getObject("id", UUID.class)).thenReturn(placementId);
                when(rs.getObject("student_id", UUID.class)).thenReturn(studentId);
                when(rs.getString("status")).thenReturn("COMPLETED");
                when(rs.getString("detailed_report")).thenReturn("{}");
            } else {
                when(rs.getBigDecimal(1)).thenReturn(new BigDecimal("6.5"));
                when(rs.getBigDecimal(2)).thenReturn(new BigDecimal("6.0"));
                when(rs.getBigDecimal(3)).thenReturn(new BigDecimal("6.5"));
                when(rs.getBigDecimal(4)).thenReturn(new BigDecimal("7.0"));
                when(rs.getBigDecimal(5)).thenReturn(new BigDecimal("6.5"));
                when(rs.getString("detailed_report")).thenReturn("{\"reading\":{\"band\":6.5}}");
                when(rs.getObject("completed_at", OffsetDateTime.class)).thenReturn(completedAt);
            }
            return List.of(rowMapper.mapRow(rs, 0));
        }).when(jdbc).query(anyString(), any(RowMapper.class), any(Object[].class));
    }

    @Test
    void calculatesBandFromPersistedScoreAndIgnoresSpoofedClientBand() throws Exception {
        when(attempts.objectiveScore(eq(reading), eq(studentId), any(UUID.class), eq("READING")))
                .thenReturn(new PlacementAttemptAccess.ObjectiveScore(27, 40, true));
        when(attempts.objectiveScore(eq(listening), eq(studentId), any(UUID.class), eq("LISTENING")))
                .thenReturn(new PlacementAttemptAccess.ObjectiveScore(23, 40, true));
        when(attempts.writingBand(eq(writing1), eq(studentId), any(UUID.class))).thenReturn(new BigDecimal("6.0"));
        when(attempts.writingBand(eq(writing2), eq(studentId), any(UUID.class))).thenReturn(new BigDecimal("6.5"));
        when(attempts.speakingBand(eq(speaking), eq(studentId), any(UUID.class))).thenReturn(new BigDecimal("7.0"));

        var first = service.complete(placementId, studentId, mapper.readTree("""
                {"reading":{"band":9.0},"listening":{"band":9.0},"speaking":{"band":9.0}}
                """));
        alreadyCompleted = true;
        var second = service.complete(placementId, studentId,
                mapper.readTree("{\"reading\":{\"band\":1.0}}"));
        assertThat(second).isEqualTo(first);
        verify(jdbc).update(contains("estimated_reading_band = ?"),
                eq(new BigDecimal("6.5")), eq(new BigDecimal("6.0")), eq(new BigDecimal("6.5")),
                eq(new BigDecimal("7.0")), eq(new BigDecimal("6.5")),
                argThat(value -> value instanceof String text && text.contains("\"band\":6.5")
                        && !text.contains("\"band\":9.0")), eq(placementId), eq(studentId));
    }

    @Test
    void rejectsUnpublishedAndIncompleteResults() {
        when(attempts.objectiveScore(eq(reading), eq(studentId), any(UUID.class), eq("READING")))
                .thenReturn(new PlacementAttemptAccess.ObjectiveScore(30, 40, false));
        when(attempts.objectiveScore(eq(listening), eq(studentId), any(UUID.class), eq("LISTENING")))
                .thenReturn(new PlacementAttemptAccess.ObjectiveScore(30, 40, true));
        assertThatThrownBy(() -> service.complete(placementId, studentId, null))
                .isInstanceOf(ConflictException.class).hasMessageContaining("chưa được công bố");

        when(attempts.objectiveScore(eq(reading), eq(studentId), any(UUID.class), eq("READING")))
                .thenReturn(new PlacementAttemptAccess.ObjectiveScore(30, 39, true));
        assertThatThrownBy(() -> service.complete(placementId, studentId, null))
                .isInstanceOf(ConflictException.class).hasMessageContaining("40 câu");
        verify(jdbc, never()).update(contains("estimated_reading_band = ?"), any(Object[].class));
    }

    @Test
    void rejectsPlacementWithMissingAttemptAndCompletedRequestIsIdempotent() {
        missingReading = true;
        assertThatThrownBy(() -> service.complete(placementId, studentId, null))
                .isInstanceOf(ConflictException.class).hasMessageContaining("năm phần thi");
        verifyNoInteractions(attempts);
        missingReading = false;
        alreadyCompleted = true;
        assertThat(service.complete(placementId, studentId, null).estimatedReadingBand())
                .isEqualByComparingTo("6.5");
        verifyNoInteractions(attempts);
    }

    @Test
    void linksOwnedReadingAttemptBeforeSubmissionAndRejectsSubmittedAttempt() {
        UUID version = UUID.fromString("838a5f5d-3c18-42ab-bd9f-53aa0c879604");
        when(attempts.requireOwned(reading, studentId, version, "READING"))
                .thenReturn(new PlacementAttemptAccess.Attempt(reading, version, "READING", "IN_PROGRESS", false));
        service.link(placementId, studentId, "reading", reading);
        verify(attempts).markReadingPlacement(reading, studentId, version);
        verify(jdbc).update(contains("reading_attempt_id = ?"), eq(reading), eq(placementId), eq(studentId));

        when(attempts.requireOwned(reading, studentId, version, "READING"))
                .thenReturn(new PlacementAttemptAccess.Attempt(reading, version, "READING", "GRADED", true));
        assertThatThrownBy(() -> service.link(placementId, studentId, "reading", reading))
                .isInstanceOf(ConflictException.class).hasMessageContaining("trước khi nộp");
        verify(attempts, times(1)).markReadingPlacement(reading, studentId, version);
    }

    @Test
    void oldRecordsWithoutTargetOrExamDateCanBeReadAndBandThresholdsRemainStable() {
        var historical = service.current(studentId);
        assertThat(historical.targetBand()).isNull();
        assertThat(historical.examDate()).isNull();
        assertThat(StudentPlacementService.objectiveBand(27, true)).isEqualByComparingTo("6.5");
        assertThat(StudentPlacementService.objectiveBand(23, false)).isEqualByComparingTo("6.0");
        assertThat(StudentPlacementService.objectiveBand(0, true)).isEqualByComparingTo("2.0");
    }

    @Test
    void startsWithoutTargetBandOrExamDateWithoutInventingValues() {
        when(jdbc.update(contains("update public.student_profiles"), any(Object[].class))).thenReturn(1);
        var started = service.start(studentId, new StudentPlacementService.Survey(null, null, null));
        assertThat(started.targetBand()).isNull();
        assertThat(started.examDate()).isNull();
        verify(jdbc).update(contains("insert into public.student_placement_tests"),
                eq(studentId), isNull(), isNull(), isNull());
    }

    @Test
    void objectiveBandMatchesMainWebLegacyConversionAtEveryBoundary() {
        // Golden threshold table from Main Web placementTestApi.ts calculateRawToBand.
        int[] reading = {39, 37, 35, 33, 30, 27, 23, 19, 15, 13, 10, 8, 6, 4};
        int[] listening = {39, 37, 35, 32, 30, 26, 23, 18, 16, 13, 10, 8, 6, 4};
        for (boolean isReading : new boolean[]{true, false}) {
            int[] thresholds = isReading ? reading : listening;
            for (int correct = 0; correct <= 40; correct++) {
                BigDecimal expected = new BigDecimal("2.0");
                for (int index = 0; index < thresholds.length; index++) {
                    if (correct >= thresholds[index]) {
                        expected = BigDecimal.valueOf(9.0 - index * 0.5);
                        break;
                    }
                }
                assertThat(StudentPlacementService.objectiveBand(correct, isReading))
                        .as("%s correct=%s", isReading ? "READING" : "LISTENING", correct)
                        .isEqualByComparingTo(expected);
            }
        }
    }
}
