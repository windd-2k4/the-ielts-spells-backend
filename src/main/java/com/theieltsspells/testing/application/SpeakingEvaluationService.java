package com.theieltsspells.testing.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.shared.application.BusinessRuleException;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import com.theieltsspells.academic.application.AcademicMembershipService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SpeakingEvaluationService {
    public static final String ATTEMPT_KEY = "__ATTEMPT__";
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final AcademicMembershipService memberships;
    private final com.theieltsspells.identity.StudentPlanService access;
    private final com.theieltsspells.shared.ai.AiAssessmentJobs aiJobs;

    @Transactional
    public void registerAttempt(UUID attemptId, UUID studentId) {
        var responses = responseSources(attemptId);
        String transcript = responses.stream().filter(value -> value.transcript() != null && !value.transcript().isBlank())
                .map(value -> value.questionKey() + ": " + value.transcript().trim())
                .reduce((left, right) -> left + "\n\n" + right).orElse("");
        jdbc.update("""
                insert into public.speaking_evaluations(attempt_id, student_id, question_key,
                  transcript, status, rubric_version, prompt_version)
                values (?, ?, ?, ?, 'NOT_ELIGIBLE', ?, ?)
                on conflict (attempt_id, question_key) do update set transcript=excluded.transcript,
                  audio_url=null, updated_at=now()
                """, attemptId, studentId, ATTEMPT_KEY, transcript,
                SpeakingAiEvaluator.RUBRIC_VERSION, SpeakingAiEvaluator.PROMPT_VERSION);
    }

    @Transactional
    public int requestAi(UUID attemptId, UUID studentId) {
        var attempts = jdbc.queryForList("""
                select attempt.id from public.test_attempts attempt
                join public.test_versions version on version.id=attempt.test_version_id
                where attempt.id=? and attempt.student_id=? and attempt.status <> 'IN_PROGRESS'
                  and version.primary_skill='SPEAKING' for update of attempt
                """, UUID.class, attemptId, studentId);
        if (attempts.isEmpty()) throw new ResourceNotFoundException("Không tìm thấy bài Speaking đã nộp");
        var assignments = jdbc.queryForList("""
                select assignment.course_id, assignment.show_result_after_submit
                from public.test_attempts attempt join public.test_assignments assignment
                  on assignment.id=attempt.test_assignment_id where attempt.id=?
                """, attemptId);
        if (!assignments.isEmpty()) {
            var assignment = assignments.getFirst();
            if (!memberships.hasActiveEnrollment((UUID) assignment.get("course_id"), studentId)
                    || !Boolean.TRUE.equals(assignment.get("show_result_after_submit"))) {
                throw new BusinessRuleException("Bài trong khóa chưa khả dụng để yêu cầu TIS chấm");
            }
        }
        jdbc.queryForObject("select user_id from public.student_profiles where user_id=? for update", UUID.class, studentId);
        registerAttempt(attemptId, studentId);
        var requestable = jdbc.queryForList("""
                select id from public.speaking_evaluations
                where attempt_id=? and question_key=? and status in ('NOT_ELIGIBLE','FAILED') for update
                """, UUID.class, attemptId, ATTEMPT_KEY);
        if (requestable.isEmpty()) return 0;
        requestable.forEach(id->aiJobs.register(id,attemptId,studentId,com.theieltsspells.shared.ai.AiAssessmentJobs.Kind.SPEAKING,false));
        access.consume(studentId,com.theieltsspells.identity.StudentPlanService.Feature.SPEAKING_EVALUATION,attemptId);
        return jdbc.update("""
                update public.speaking_evaluations set status='QUEUED', error_message=null,
                  ai_requested_at=now(), processing_token=null, processing_started_at=null, updated_at=now()
                where attempt_id=? and question_key=? and status in ('NOT_ELIGIBLE','FAILED')
                """, attemptId, ATTEMPT_KEY);
    }

    public boolean isAiEligible(UUID studentId) {
        return access.available(studentId,com.theieltsspells.identity.StudentPlanService.Feature.SPEAKING_EVALUATION);
    }
    public boolean isAiEligible(UUID studentId, UUID attemptId) {
        return access.availableFor(studentId,com.theieltsspells.identity.StudentPlanService.Feature.SPEAKING_EVALUATION,attemptId);
    }

    public List<ResponseSource> responseSources(UUID attemptId) {
        var examinerSources = jdbc.query("""
                select turn.id::text question_key, turn.transcript, turn.answer_storage_key,
                  turn.duration_ms
                from public.speaking_exam_turns turn
                join public.speaking_exam_sessions session on session.id=turn.session_id
                where session.attempt_id=? and turn.submitted_at is not null and turn.part_no is not null
                order by turn.sequence_no
                """, (rs, ignored) -> new ResponseSource(rs.getString("question_key"),
                rs.getString("transcript"), rs.getString("answer_storage_key"), null,
                rs.getObject("duration_ms", Integer.class)), attemptId);
        if (!examinerSources.isEmpty()) return examinerSources;
        return jdbc.query("""
                select response.question_key, response.answer::text,
                  asset.duration_ms
                from public.test_attempt_responses response
                left join public.speaking_audio_assets asset
                  on asset.storage_key=response.answer->>'storageKey'
                 and asset.attempt_id=response.attempt_id
                 and asset.question_key=response.question_key
                where response.attempt_id=? and response.question_type='SPEAKING_QUESTION'
                order by response.answered_at, response.question_key
                """, (rs, ignored) -> {
            try {
                Map<String, Object> answer = objectMapper.readValue(rs.getString("answer"), new TypeReference<>() {});
                return new ResponseSource(rs.getString("question_key"), text(answer.get("transcript")),
                        text(answer.get("storageKey")), text(answer.get("audioUrl")),
                        rs.getObject("duration_ms", Integer.class));
            } catch (Exception exception) {
                return new ResponseSource(rs.getString("question_key"), null, null, null, null);
            }
        }, attemptId);
    }

    boolean hasSufficientData(List<ResponseSource> sources) {
        int recognizedWords = sources.stream()
                .map(ResponseSource::transcript)
                .filter(value -> value != null && !value.isBlank())
                .mapToInt(value -> value.trim().split("\\s+").length)
                .sum();
        return recognizedWords >= 6;
    }

    @Transactional
    public void refreshRegisteredTranscript(UUID attemptId) {
        String transcript = responseSources(attemptId).stream()
                .filter(value -> value.transcript() != null && !value.transcript().isBlank())
                .map(value -> value.questionKey() + ": " + value.transcript().trim())
                .reduce((left, right) -> left + "\n\n" + right).orElse("");
        jdbc.update("""
                update public.speaking_evaluations set transcript=?, updated_at=now()
                where attempt_id=? and question_key=?
                """, transcript, attemptId, ATTEMPT_KEY);
    }

    private String text(Object value) { return value == null || value.toString().isBlank() ? null : value.toString(); }
    public record ResponseSource(String questionKey, String transcript, String storageKey,
                                 String legacyAudioUrl, Integer durationMs) {}
}
