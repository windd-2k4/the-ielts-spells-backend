package com.theieltsspells.reporting.application;

import com.theieltsspells.shared.application.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class StudentStudyActivityServiceTests {
    @Test
    void doesNotReadVocabularyForMissingStudent() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        UUID studentId = UUID.randomUUID();
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq(studentId))).thenReturn(false);

        assertThatThrownBy(() -> new StudentStudyActivityService(jdbc).get(studentId, 0, 20))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(jdbc).queryForObject(anyString(), eq(Boolean.class), eq(studentId));
        verifyNoMoreInteractions(jdbc);
    }

    @Test
    void mapsVocabularyMasteryThresholds() {
        assertThat(StudentStudyActivityService.masteryStatus((short) 0)).isEqualTo("NOT_LEARNED");
        assertThat(StudentStudyActivityService.masteryStatus((short) 3)).isEqualTo("FAMILIAR");
        assertThat(StudentStudyActivityService.masteryStatus((short) 5)).isEqualTo("MASTERED");
    }
}
