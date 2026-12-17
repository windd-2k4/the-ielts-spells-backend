package com.theieltsspells.testing;

import com.theieltsspells.shared.application.ConflictException;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import com.theieltsspells.testing.application.StudentReadingDeliveryService;
import com.theieltsspells.testing.application.StudentWritingDeliveryService;
import com.theieltsspells.testing.application.StudentSpeakingDeliveryService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;
import java.math.BigDecimal;

/** Public Testing boundary for the student portal's placement workflow. */
@Service
@RequiredArgsConstructor
public class PlacementAttemptAccess {
    private final JdbcTemplate jdbc;
    private final StudentReadingDeliveryService readingDelivery;
    private final StudentWritingDeliveryService writingDelivery;
    private final StudentSpeakingDeliveryService speakingDelivery;

    public record Attempt(UUID id, UUID versionId, String skill, String status, boolean submitted) { }
    public record ObjectiveScore(int correctCount, int questionCount, boolean visible) { }

    public Attempt requireOwned(UUID attemptId, UUID studentId, UUID expectedVersionId, String expectedSkill) {
        var values = jdbc.query("""
                select attempt.id, attempt.test_version_id, version.primary_skill::text skill,
                       attempt.status, attempt.submitted_at is not null submitted
                  from public.test_attempts attempt
                  join public.test_versions version on version.id = attempt.test_version_id
                 where attempt.id = ? and attempt.student_id = ?
                   and attempt.attempt_origin = 'SELF_PRACTICE' and attempt.adaptive_recommendation_id is null and attempt.metadata->>'tutorProposalId' is null
                """, (rs, index) -> new Attempt(rs.getObject("id", UUID.class),
                rs.getObject("test_version_id", UUID.class), rs.getString("skill"),
                rs.getString("status"), rs.getBoolean("submitted")), attemptId, studentId);
        var attempt = values.stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy lượt thi đầu vào của học viên"));
        if (!expectedVersionId.equals(attempt.versionId()) || !expectedSkill.equals(attempt.skill())) {
            throw new ConflictException("Lượt làm không thuộc phần thi đầu vào đã chọn");
        }
        return attempt;
    }

    @Transactional
    public void markReadingPlacement(UUID attemptId, UUID studentId, UUID expectedVersionId) {
        var attempt = requireOwned(attemptId, studentId, expectedVersionId, "READING");
        if (attempt.submitted()) throw new ConflictException("Cần liên kết Reading trước khi nộp bài");
        jdbc.update("""
                update public.test_attempts
                   set metadata = coalesce(metadata, '{}'::jsonb)
                         || '{"adaptiveEvidenceSource":"PLACEMENT"}'::jsonb
                 where id = ? and student_id = ?
                """, attemptId, studentId);
    }

    public ObjectiveScore objectiveScore(UUID attemptId, UUID studentId, UUID expectedVersionId, String skill) {
        var attempt = requireOwned(attemptId, studentId, expectedVersionId, skill);
        if (!attempt.submitted() || !("GRADED".equals(attempt.status()) || "EXPIRED".equals(attempt.status()))) {
            throw new ConflictException("Phần thi đầu vào chưa hoàn tất");
        }
        var result = readingDelivery.getResult(attemptId, studentId);
        return new ObjectiveScore(result.correctCount(), result.questions().size(), result.resultVisible());
    }

    public BigDecimal writingBand(UUID attemptId, UUID studentId, UUID expectedVersionId) {
        var attempt = requireOwned(attemptId, studentId, expectedVersionId, "WRITING");
        if (!attempt.submitted()) throw new ConflictException("Phần Writing đầu vào chưa nộp");
        var result = writingDelivery.getResult(attemptId, studentId);
        if (!result.resultVisible()) throw new ConflictException("Kết quả Writing chưa được công bố");
        return result.evaluations().stream().map(evaluation ->
                evaluation.overallBandTeacher() != null ? evaluation.overallBandTeacher() : evaluation.overallBandAi())
                .filter(value -> value != null).findFirst()
                .orElseThrow(() -> new ConflictException("Writing đang chờ chấm"));
    }

    public BigDecimal speakingBand(UUID attemptId, UUID studentId, UUID expectedVersionId) {
        var attempt = requireOwned(attemptId, studentId, expectedVersionId, "SPEAKING");
        if (!attempt.submitted()) throw new ConflictException("Phần Speaking đầu vào chưa nộp");
        var result = speakingDelivery.getResult(attemptId, studentId);
        if (!result.resultVisible()) throw new ConflictException("Kết quả Speaking chưa được công bố");
        return result.evaluations().stream().map(evaluation ->
                evaluation.overallBandTeacher() != null ? evaluation.overallBandTeacher() : evaluation.overallBand())
                .filter(value -> value != null).findFirst()
                .orElseThrow(() -> new ConflictException("Speaking đang chờ chấm"));
    }
}
