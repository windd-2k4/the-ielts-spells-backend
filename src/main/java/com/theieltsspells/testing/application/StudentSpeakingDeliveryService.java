package com.theieltsspells.testing.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.academic.application.AcademicMembershipService;
import com.theieltsspells.shared.application.BusinessRuleException;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import com.theieltsspells.testing.application.dto.*;
import com.theieltsspells.testing.domain.SpeakingSessionVariant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StudentSpeakingDeliveryService {
    private final com.theieltsspells.shared.ai.AiAssessmentJobs aiJobs;
    private final com.theieltsspells.shared.ai.AiBusinessAccess aiAccess;
    public com.theieltsspells.shared.ai.AiBusinessAccess.Status aiAccess(UUID attemptId,UUID studentId) {
        return aiAccess.status(studentId,aiJobs.describe(attemptId,studentId,com.theieltsspells.shared.ai.AiAssessmentJobs.Kind.SPEAKING),
                com.theieltsspells.shared.ai.AiTaskType.SPEAKING,java.util.Set.of(com.theieltsspells.shared.ai.AiBusinessAccess.Data.TRANSCRIPT,com.theieltsspells.shared.ai.AiBusinessAccess.Data.AUDIO));
    }
    public com.theieltsspells.shared.ai.AiBusinessAccess.Status examinerAiAccess(UUID attemptId,UUID studentId) {
        var feature=aiJobs.describe(attemptId,studentId,com.theieltsspells.shared.ai.AiAssessmentJobs.Kind.SPEAKING);
        if(feature==com.theieltsspells.shared.ai.AiBusinessAccess.BusinessFeature.SPEAKING_SELF)feature=com.theieltsspells.shared.ai.AiBusinessAccess.BusinessFeature.EXAMINER_SELF;
        return aiAccess.status(studentId,feature,com.theieltsspells.shared.ai.AiTaskType.SPEAKING_FOLLOW_UP,java.util.Set.of(com.theieltsspells.shared.ai.AiBusinessAccess.Data.TRANSCRIPT));
    }

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final AcademicMembershipService memberships;
    private final SpeakingEvaluationService evaluationService;
    private final SpeakingAudioService audioService;

    public List<StudentWritingAssignmentResponse> listAssignments(UUID studentId) {
        return jdbc.query("""
                select assignment.id assignment_id, assignment.test_version_id, version.title,
                  version.version_label, assignment.course_id, course.name course_name,
                  activity.id class_activity_id, assignment.session_id,
                  session.session_no, session.title session_title,
                  assignment.mode, assignment.opens_at, assignment.closes_at,
                  assignment.max_attempts, assignment.duration_seconds,
                  (select count(*) from public.test_attempts attempt
                    where attempt.test_assignment_id = assignment.id and attempt.student_id = ?) attempts_used,
                  (select max(attempt.expires_at) from public.test_attempts attempt
                    where attempt.test_assignment_id = assignment.id and attempt.student_id = ?
                      and attempt.status = 'IN_PROGRESS') active_attempt_expires_at
                from public.test_assignments assignment
                join public.test_versions version on version.id = assignment.test_version_id
                join public.courses course on course.id = assignment.course_id
                left join public.course_sessions session on session.id = assignment.session_id
                left join public.course_activities activity on activity.test_assignment_id = assignment.id
                join public.enrollments enrollment on enrollment.course_id = assignment.course_id
                where enrollment.student_id = ? and enrollment.status = 'ACTIVE'
                  and version.primary_skill = 'SPEAKING' and assignment.archived_at is null
                order by coalesce(assignment.opens_at, assignment.created_at) desc
                """, (rs, ignored) -> new StudentWritingAssignmentResponse(
                rs.getObject("assignment_id", UUID.class), rs.getObject("test_version_id", UUID.class),
                rs.getString("title"), rs.getString("version_label"), rs.getObject("course_id", UUID.class),
                rs.getString("course_name"), rs.getObject("class_activity_id", UUID.class),
                rs.getObject("session_id", UUID.class), rs.getObject("session_no", Short.class),
                rs.getString("session_title"), rs.getString("mode"),
                rs.getObject("opens_at", OffsetDateTime.class), rs.getObject("closes_at", OffsetDateTime.class),
                rs.getShort("max_attempts"), rs.getInt("attempts_used"),
                rs.getObject("duration_seconds", Integer.class),
                rs.getObject("active_attempt_expires_at", OffsetDateTime.class)
        ), studentId, studentId, studentId);
    }

    @Transactional
    public StudentSpeakingAttemptResponse startOrResumeSelfPractice(UUID testVersionId, UUID studentId, boolean restart) {
        var versions = jdbc.query("""
                select version.id, version.duration_minutes, version.primary_skill
                from public.tests test join public.test_versions version on version.id=test.current_published_version_id
                where version.id=? and test.status='PUBLISHED' for update of test
                """, (rs, ignored) -> new VersionContext(rs.getObject("id", UUID.class),
                rs.getInt("duration_minutes"), rs.getString("primary_skill")), testVersionId);
        if (versions.isEmpty() || !"SPEAKING".equals(versions.getFirst().skill())) {
            throw new ResourceNotFoundException("Không tìm thấy đề Speaking đã xuất bản");
        }
        var active = activeAttempt("test_version_id = ? and attempt_origin = 'SELF_PRACTICE'", testVersionId, studentId);
        if (active != null) {
            if (!restart && !hasAbortedExaminerSession(active)) {
                return payload(loadAttempt(active, studentId, false));
            }
            expireOpenSelfPracticeAttempts(testVersionId, studentId);
        }
        Integer used = jdbc.queryForObject("""
                select count(*) from public.test_attempts where test_version_id=? and student_id=?
                  and attempt_origin='SELF_PRACTICE'
                """, Integer.class, testVersionId, studentId);
        var now = now();
        var expiresAt = now.plusMinutes(Math.max(90, Math.max(1, versions.getFirst().durationMinutes()) * 3));
        UUID attemptId = jdbc.queryForObject("""
                insert into public.test_attempts(test_assignment_id, test_version_id, student_id, attempt_no,
                  status, started_at, expires_at, last_saved_at, attempt_origin)
                values (null, ?, ?, ?, 'IN_PROGRESS', ?, ?, ?, 'SELF_PRACTICE') returning id
                """, UUID.class, testVersionId, studentId,
                (short) Math.min(Short.MAX_VALUE, (used == null ? 0 : used) + 1), now, expiresAt, now);
        return payload(loadAttempt(attemptId, studentId, false));
    }

    @Transactional
    public StudentSpeakingAttemptResponse startOrResume(UUID assignmentId, UUID studentId) {
        var assignment = loadAssignment(assignmentId, true);
        assertStudentMayAccess(assignment, studentId);
        var now = now();
        assertWithinWindow(assignment, now);
        var active = activeAttempt("test_assignment_id = ?", assignmentId, studentId);
        if (active != null) return payload(loadAttempt(active, studentId, false));

        Integer used = jdbc.queryForObject("select count(*) from public.test_attempts where test_assignment_id=? and student_id=?",
                Integer.class, assignmentId, studentId);
        if (used != null && used >= assignment.maxAttempts()) {
            throw new BusinessRuleException("Bạn đã dùng hết số lượt làm bài được phép");
        }
        var expiresAt = expiresAt(assignment.durationSeconds(), assignment.durationMinutes(), assignment.closesAt(), now);
        UUID attemptId = jdbc.queryForObject("""
                insert into public.test_attempts(test_assignment_id, test_version_id, student_id, attempt_no,
                  status, started_at, expires_at, last_saved_at, attempt_origin)
                values (?, ?, ?, ?, 'IN_PROGRESS', ?, ?, ?, 'ASSIGNMENT') returning id
                """, UUID.class, assignment.id(), assignment.testVersionId(), studentId,
                (short) ((used == null ? 0 : used) + 1), now, expiresAt, now);
        return payload(loadAttempt(attemptId, studentId, false));
    }

    public StudentSpeakingAttemptResponse getAttempt(UUID attemptId, UUID studentId) {
        return payload(loadAttempt(attemptId, studentId, false));
    }

    @Transactional
    public StudentSpeakingAttemptResponse resumeAttempt(UUID attemptId, UUID studentId) {
        var attempt = loadAttempt(attemptId, studentId, true);
        assertInProgress(attempt);
        var pausedRemaining = attempt.pausedRemainingSeconds();
        if ("SELF_PRACTICE".equals(attempt.origin()) && pausedRemaining != null) {
            if (pausedRemaining <= 0) {
                jdbc.update("""
                        update public.test_attempts
                        set expires_at = now() + interval '30 minutes',
                          paused_remaining_seconds = null, updated_at = now()
                        where id = ? and status = 'IN_PROGRESS'
                        """, attempt.id());
            } else {
                jdbc.update("""
                        update public.test_attempts
                        set expires_at = now() + (? * interval '1 second'),
                          paused_remaining_seconds = null, updated_at = now()
                        where id = ? and status = 'IN_PROGRESS'
                        """, pausedRemaining, attempt.id());
            }
        }
        return payload(loadAttempt(attemptId, studentId, false));
    }

    @Transactional
    public void pauseAttempt(UUID attemptId, UUID studentId) {
        var attempt = loadAttempt(attemptId, studentId, true);
        if (!"SELF_PRACTICE".equals(attempt.origin()) || !"IN_PROGRESS".equals(attempt.status())
                || attempt.pausedRemainingSeconds() != null) return;
        jdbc.update("""
                update public.test_attempts
                set paused_remaining_seconds = ?,
                  updated_at = now()
                where id = ? and status = 'IN_PROGRESS'
                """, remainingSeconds(attempt.expiresAt()), attempt.id());
    }

    @Transactional
    public StudentSpeakingAttemptResponse saveResponses(UUID attemptId, SaveSpeakingResponsesRequest request, UUID studentId) {
        var attempt = loadAttempt(attemptId, studentId, true);
        if ("EXPIRED".equals(attempt.status()) && "SELF_PRACTICE".equals(attempt.origin())) {
            var extendedExpiresAt = now().plusMinutes(60);
            jdbc.update("update public.test_attempts set expires_at = ?, status = 'IN_PROGRESS', updated_at = now() where id = ?",
                    extendedExpiresAt, attempt.id());
            attempt = loadAttempt(attemptId, studentId, true);
        }
        assertInProgress(attempt);
        if (isExpired(attempt)) {
            if ("SELF_PRACTICE".equals(attempt.origin())) {
                var extendedExpiresAt = now().plusMinutes(60);
                jdbc.update("update public.test_attempts set expires_at = ?, status = 'IN_PROGRESS', updated_at = now() where id = ?",
                        extendedExpiresAt, attempt.id());
                attempt = loadAttempt(attemptId, studentId, true);
            } else {
                finalizeAttempt(attempt, "EXPIRED");
                throw new BusinessRuleException("Đã hết thời gian làm bài");
            }
        }

        for (var item : request.responses()) {
            Map<String, Object> answerMap = new LinkedHashMap<>();
            if (item.storageKey() != null) {
                audioService.assertOwnedStorageKey(attempt.id(), studentId, item.storageKey(), item.questionKey());
                answerMap.put("storageKey", item.storageKey());
            }
            if (item.transcript() != null) answerMap.put("transcript", item.transcript());
            if (item.hintChoices() != null) answerMap.put("hintChoices", item.hintChoices());

            String answerJson = json(answerMap);
            jdbc.update("""
                    insert into public.test_attempt_responses(attempt_id, question_key, question_type, answer,
                      normalized_answer, max_score, client_revision, answered_at, updated_at)
                    values (?, ?, 'SPEAKING_QUESTION', cast(? as jsonb), '[]'::jsonb, 9, ?, now(), now())
                    on conflict (attempt_id, question_key) do update set
                      answer = excluded.answer,
                      client_revision = excluded.client_revision,
                      answered_at = now(),
                      updated_at = now()
                    where public.test_attempt_responses.client_revision <= excluded.client_revision
                    """, attempt.id(), item.questionKey(), answerJson, item.clientRevision());
        }

        jdbc.update("update public.test_attempts set last_saved_at=now(), updated_at=now() where id=?", attempt.id());
        return payload(loadAttempt(attempt.id(), studentId, false));
    }

    @Transactional
    public SpeakingAttemptResultResponse submit(UUID attemptId, UUID studentId) {
        var attempt = loadAttempt(attemptId, studentId, true);
        if ("SUBMITTED".equals(attempt.status()) || "GRADED".equals(attempt.status())) {
            evaluationService.registerAttempt(attemptId, studentId);
            return getResult(attemptId, studentId);
        }
        if ("EXPIRED".equals(attempt.status()) && "SELF_PRACTICE".equals(attempt.origin())) {
            jdbc.update("update public.test_attempts set status = 'IN_PROGRESS', updated_at = now() where id = ?", attempt.id());
            attempt = loadAttempt(attemptId, studentId, true);
        }
        assertInProgress(attempt);
        finalizeAttempt(attempt, "SUBMITTED");
        evaluationService.registerAttempt(attemptId, studentId);
        return getResult(attemptId, studentId);
    }

    public SpeakingAttemptResultResponse getResult(UUID attemptId, UUID studentId) {
        var attempt = loadAttempt(attemptId, studentId, false);
        var variant = examinerVariant(attempt.id());
        var parts = parseParts(attempt.builderContent());
        if (variant != null) {
            parts = parts.stream().filter(part -> variant.partsIncluded().contains(part.partNo())).toList();
            parts = examinerParts(attempt.id(), parts);
        }
        var partsEvaluated = variant != null
                ? variant.partsIncluded()
                : parts.stream().map(SpeakingPartResponse::partNo).distinct().sorted().toList();
        boolean overallBandAvailable = variant != null
                ? variant.overallBandAvailable()
                : partsEvaluated.containsAll(List.of(1, 2, 3));
        var responses = responses(attempt.id());
        var evaluations = attempt.showResult()
                ? evaluations(attempt.id(), variant, partsEvaluated, overallBandAvailable)
                : List.<SpeakingEvaluationResponse>of();

        return new SpeakingAttemptResultResponse(
                attempt.id(),
                attempt.status(),
                variant,
                partsEvaluated,
                overallBandAvailable,
                attempt.submittedAt(),
                attempt.showResult(),
                attempt.showResult() && evaluationService.isAiEligible(studentId, attempt.id()),
                parts,
                responses,
                evaluations
        );
    }

    public int requestAi(UUID attemptId, UUID studentId) {
        return evaluationService.requestAi(attemptId, studentId);
    }

    private StudentSpeakingAttemptResponse payload(AttemptContext attempt) {
        long remaining = remainingSeconds(attempt.expiresAt());
        var parts = parseParts(attempt.builderContent());
        var responses = responses(attempt.id());

        return new StudentSpeakingAttemptResponse(
                attempt.id(),
                SpeakingExamMode.FIXED_PRACTICE,
                attempt.testVersionId(),
                attempt.title(),
                attempt.description(),
                Math.max(15, (int) Math.ceil(remaining / 60.0)),
                remaining,
                attempt.pausedRemainingSeconds(),
                attempt.pausedRemainingSeconds() != null,
                attempt.status(),
                attempt.startedAt(),
                attempt.expiresAt(),
                attempt.showResult(),
                parts,
                responses
        );
    }

    private List<SpeakingSavedResponse> responses(UUID attemptId) {
        var examinerResponses = jdbc.query("""
                select turn.id::text question_key, turn.transcript, turn.submitted_at
                from public.speaking_exam_turns turn
                join public.speaking_exam_sessions session on session.id=turn.session_id
                where session.attempt_id=? and turn.submitted_at is not null and turn.part_no is not null
                order by turn.sequence_no
                """, (rs, ignored) -> new SpeakingSavedResponse(
                rs.getString("question_key"),
                SpeakingAudioService.audioPath(attemptId, rs.getString("question_key")),
                rs.getString("transcript"), Map.of(), 1,
                rs.getObject("submitted_at", OffsetDateTime.class)), attemptId);
        if (!examinerResponses.isEmpty()) return examinerResponses;
        return jdbc.query("""
                select question_key, answer::text, client_revision, answered_at
                from public.test_attempt_responses where attempt_id=? and question_type='SPEAKING_QUESTION'
                order by question_key
                """, (rs, ignored) -> {
            String answerJson = rs.getString("answer");
            Map<String, Object> map = readMap(answerJson);
            String audioUrl = map.get("storageKey") != null
                    ? SpeakingAudioService.audioPath(attemptId, rs.getString("question_key"))
                    : map.get("audioUrl") != null ? map.get("audioUrl").toString() : null;
            String transcript = map.get("transcript") != null ? map.get("transcript").toString() : null;
            Map<String, String> hintChoices = new HashMap<>();
            if (map.get("hintChoices") instanceof Map<?, ?> hintMap) {
                hintMap.forEach((k, v) -> {
                    if (k != null && v != null) hintChoices.put(k.toString(), v.toString());
                });
            }
            return new SpeakingSavedResponse(
                    rs.getString("question_key"),
                    audioUrl,
                    transcript,
                    hintChoices,
                    rs.getInt("client_revision"),
                    rs.getObject("answered_at", OffsetDateTime.class)
            );
        }, attemptId);
    }

    private List<SpeakingPartResponse> examinerParts(UUID attemptId, List<SpeakingPartResponse> parts) {
        var questionsByPart = jdbc.query("""
                select turn.id::text question_key, turn.part_no, turn.sequence_no, turn.prompt_text,
                       turn.answer_time_seconds
                from public.speaking_exam_turns turn
                join public.speaking_exam_sessions session on session.id=turn.session_id
                where session.attempt_id=? and turn.part_no is not null
                order by turn.sequence_no
                """, (rs, ignored) -> Map.entry(rs.getInt("part_no"), new SpeakingQuestionResponse(
                rs.getString("question_key"),
                rs.getString("question_key"),
                rs.getInt("sequence_no"),
                rs.getString("prompt_text"),
                null,
                false,
                List.of(),
                null,
                (Integer) rs.getObject("answer_time_seconds")
        )), attemptId).stream().collect(java.util.stream.Collectors.groupingBy(
                Map.Entry::getKey,
                java.util.LinkedHashMap::new,
                java.util.stream.Collectors.mapping(Map.Entry::getValue, java.util.stream.Collectors.toList())
        ));

        return parts.stream().map(part -> new SpeakingPartResponse(
                part.id(), part.partNo(), part.topicTitle(), part.cueCardPromptHtml(), part.cueCardBullets(),
                part.audioUrl(), part.hintsEnabled(), part.hintSteps(), part.preparationTimeSeconds(),
                part.answerTimeSeconds(), part.followUpQuestions(),
                questionsByPart.getOrDefault(part.partNo(), part.questions()), part.sampleResponseText()
        )).toList();
    }

    private List<SpeakingEvaluationResponse> evaluations(UUID attemptId, SpeakingSessionVariant variant,
                                                          List<Integer> partsEvaluated,
                                                          boolean overallBandAvailable) {
        return jdbc.query("""
                select question_key, status, overall_band, fluency_band, lexical_band,
                       grammar_band, pronunciation_band, fluency_feedback, lexical_feedback,
                       grammar_feedback, pronunciation_feedback, strengths::text, improvements::text,
                       speech_metrics::text, answer_upgrades::text,
                       updated_at, teacher_status, overall_band_teacher, fluency_band_teacher,
                       lexical_band_teacher, grammar_band_teacher, pronunciation_band_teacher,
                       fluency_feedback_teacher, lexical_feedback_teacher, grammar_feedback_teacher,
                       pronunciation_feedback_teacher, teacher_feedback, teacher_strengths::text,
                       teacher_improvements::text, published_at
                from public.speaking_evaluations
                where attempt_id = ? and question_key = ?
                order by created_at asc
                """, (rs, ignored) -> {
            Map<String, String> criteria = new LinkedHashMap<>();
            putIfPresent(criteria, "fluency_coherence", rs.getString("fluency_feedback"));
            putIfPresent(criteria, "lexical_resource", rs.getString("lexical_feedback"));
            putIfPresent(criteria, "grammatical_range_accuracy", rs.getString("grammar_feedback"));
            putIfPresent(criteria, "pronunciation", rs.getString("pronunciation_feedback"));

            List<String> strengths = readList(rs.getString("strengths"));
            List<String> improvements = readList(rs.getString("improvements"));
            SpeakingAiAnalytics.SpeechMetrics speechMetrics = readSpeechMetrics(rs.getString("speech_metrics"));
            List<SpeakingAiAnalytics.AnswerUpgrade> answerUpgrades = readAnswerUpgrades(rs.getString("answer_upgrades"));
            boolean published = "PUBLISHED".equals(rs.getString("teacher_status"));
            Map<String, String> teacherCriteria = new LinkedHashMap<>();
            if (published) {
                teacherCriteria.put("fluency_coherence", rs.getString("fluency_feedback_teacher"));
                teacherCriteria.put("lexical_resource", rs.getString("lexical_feedback_teacher"));
                teacherCriteria.put("grammatical_range_accuracy", rs.getString("grammar_feedback_teacher"));
                teacherCriteria.put("pronunciation", rs.getString("pronunciation_feedback_teacher"));
            }

            Map<String, BigDecimal> criteriaBands = new LinkedHashMap<>();
            putIfPresent(criteriaBands, "fluencyCoherence", rs.getBigDecimal("fluency_band"));
            putIfPresent(criteriaBands, "lexicalResource", rs.getBigDecimal("lexical_band"));
            putIfPresent(criteriaBands, "grammar", rs.getBigDecimal("grammar_band"));
            putIfPresent(criteriaBands, "pronunciation", rs.getBigDecimal("pronunciation_band"));

            return new SpeakingEvaluationResponse(
                    rs.getString("question_key"),
                    rs.getString("status"),
                    variant,
                    partsEvaluated,
                    overallBandAvailable,
                    criteriaBands,
                    overallBandAvailable ? rs.getBigDecimal("overall_band") : null,
                    rs.getBigDecimal("fluency_band"),
                    rs.getBigDecimal("lexical_band"),
                    rs.getBigDecimal("grammar_band"),
                    rs.getBigDecimal("pronunciation_band"),
                    criteria,
                    strengths,
                    improvements,
                    speechMetrics,
                    answerUpgrades,
                    rs.getObject("updated_at", OffsetDateTime.class),
                    rs.getString("teacher_status"),
                    published ? rs.getBigDecimal("overall_band_teacher") : null,
                    published ? rs.getBigDecimal("fluency_band_teacher") : null,
                    published ? rs.getBigDecimal("lexical_band_teacher") : null,
                    published ? rs.getBigDecimal("grammar_band_teacher") : null,
                    published ? rs.getBigDecimal("pronunciation_band_teacher") : null,
                    teacherCriteria,
                    published ? rs.getString("teacher_feedback") : null,
                    published ? readList(rs.getString("teacher_strengths")) : List.of(),
                    published ? readList(rs.getString("teacher_improvements")) : List.of(),
                    published ? rs.getObject("published_at", OffsetDateTime.class) : null
            );
        }, attemptId, SpeakingEvaluationService.ATTEMPT_KEY);
    }

    private <T> void putIfPresent(Map<String, T> target, String key, T value) {
        if (value != null) target.put(key, value);
    }

    private SpeakingSessionVariant examinerVariant(UUID attemptId) {
        var variants = jdbc.queryForList("select variant from public.speaking_exam_sessions where attempt_id=?",
                String.class, attemptId);
        return variants.isEmpty() ? null : SpeakingSessionVariant.valueOf(variants.getFirst());
    }

    @SuppressWarnings("unchecked")
    private List<SpeakingPartResponse> parseParts(Map<String, Object> content) {
        Object rawParts = content.get("parts");
        if (!(rawParts instanceof List<?> partList) || partList.isEmpty()) {
            return List.of();
        }

        List<SpeakingPartResponse> result = new ArrayList<>();
        for (int i = 0; i < partList.size(); i++) {
            if (!(partList.get(i) instanceof Map<?, ?> partMapRaw)) continue;
            var partMap = (Map<String, Object>) partMapRaw;

            int partNo = number(partMap.get("partNo"), i + 1);
            String partId = text(partMap.get("id"), "speaking-part-" + partNo);
            String topicTitle = text(partMap.get("topicTitle"), "Part " + partNo);
            String cueCardPromptHtml = text(partMap.get("cueCardPromptHtml"), "");
            String audioUrl = nullableText(partMap.get("audioUrl"));
            boolean hintsEnabled = !Boolean.FALSE.equals(partMap.get("hintsEnabled"));

            List<String> cueCardBullets = new ArrayList<>();
            if (partMap.get("cueCardBullets") instanceof List<?> bullets) {
                bullets.forEach(b -> { if (b != null) cueCardBullets.add(b.toString()); });
            }

            int prepTime = number(partMap.get("preparationTimeSeconds"), partNo == 2 ? 60 : 0);
            int ansTime = number(partMap.get("answerTimeSeconds"), partNo == 2 ? 120 : 30);

            List<String> followUps = new ArrayList<>();
            if (partMap.get("followUpQuestions") instanceof List<?> fList) {
                fList.forEach(f -> { if (f != null) followUps.add(f.toString()); });
            }

            List<SpeakingHintStepResponse> partHintSteps = parseHintSteps(partMap.get("hintSteps"));

            // Parse questions for Part 1 or Part 3
            List<SpeakingQuestionResponse> questions = new ArrayList<>();
            if (partMap.get("questions") instanceof List<?> qList) {
                int qIndex = 1;
                for (Object qObj : qList) {
                    if (!(qObj instanceof Map<?, ?> qMapRaw)) continue;
                    var qMap = (Map<String, Object>) qMapRaw;

                    String qId = text(qMap.get("id"), "spk-q-" + partNo + "-" + qIndex);
                    String promptText = text(qMap.get("promptText"), "");
                    String qAudioUrl = nullableText(qMap.get("audioUrl"));
                    boolean qHintsEnabled = !Boolean.FALSE.equals(qMap.get("hintsEnabled"));
                    List<SpeakingHintStepResponse> qHintSteps = parseHintSteps(qMap.get("hintSteps"));
                    String sampleResponse = nullableText(qMap.get("sampleResponseText"));
                    Integer qAnsTime = qMap.get("answerTimeSeconds") != null ? number(qMap.get("answerTimeSeconds"), ansTime) : ansTime;

                    questions.add(new SpeakingQuestionResponse(
                            qId,
                            qId,
                            qIndex,
                            promptText,
                            qAudioUrl,
                            qHintsEnabled,
                            qHintSteps,
                            sampleResponse,
                            qAnsTime
                    ));
                    qIndex++;
                }
            }

            // For Part 2, if no questions array, create a virtual question for the cue card
            if (partNo == 2 && questions.isEmpty()) {
                questions.add(new SpeakingQuestionResponse(
                        partId + "-cue",
                        partId + "-cue",
                        1,
                        topicTitle + (cueCardPromptHtml.isBlank() ? "" : ": " + cueCardPromptHtml),
                        audioUrl,
                        hintsEnabled,
                        partHintSteps,
                        nullableText(partMap.get("sampleResponseText")),
                        ansTime
                ));
            }

            result.add(new SpeakingPartResponse(
                    partId,
                    partNo,
                    topicTitle,
                    cueCardPromptHtml,
                    cueCardBullets,
                    audioUrl,
                    hintsEnabled,
                    partHintSteps,
                    prepTime,
                    ansTime,
                    followUps,
                    questions,
                    nullableText(partMap.get("sampleResponseText"))
            ));
        }

        return result;
    }

    @SuppressWarnings("unchecked")
    private List<SpeakingHintStepResponse> parseHintSteps(Object stepsObj) {
        if (!(stepsObj instanceof List<?> list)) return List.of();
        List<SpeakingHintStepResponse> result = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            if (!(list.get(i) instanceof Map<?, ?> stepMapRaw)) continue;
            var stepMap = (Map<String, Object>) stepMapRaw;

            String id = text(stepMap.get("id"), "step-" + (i + 1));
            String title = text(stepMap.get("title"), "Bước " + (i + 1));
            String instruction = text(stepMap.get("instruction"), "");

            List<SpeakingHintOptionResponse> options = new ArrayList<>();
            if (stepMap.get("options") instanceof List<?> optList) {
                int optIndex = 1;
                for (Object optObj : optList) {
                    if (!(optObj instanceof Map<?, ?> optMapRaw)) continue;
                    var optMap = (Map<String, Object>) optMapRaw;
                    String optId = text(optMap.get("id"), "opt-" + optIndex);
                    String label = text(optMap.get("label"), "");
                    String phrase = text(optMap.get("phrase"), "");
                    String fullSentence = text(optMap.get("fullSentence"), phrase);
                    options.add(new SpeakingHintOptionResponse(optId, label, phrase, fullSentence));
                    optIndex++;
                }
            }
            result.add(new SpeakingHintStepResponse(id, title, instruction, options));
        }
        return result;
    }

    private boolean hasAbortedExaminerSession(UUID attemptId) {
        Integer count = jdbc.queryForObject("""
                select count(*) from public.speaking_exam_sessions
                where attempt_id = ? and state = 'ABORTED'
                """, Integer.class, attemptId);
        return count != null && count > 0;
    }

    private void expireOpenSelfPracticeAttempts(UUID testVersionId, UUID studentId) {
        jdbc.update("""
                update public.test_attempts
                set status = cast('EXPIRED' as public.attempt_status),
                  submitted_at = coalesce(submitted_at, now()),
                  last_saved_at = now(),
                  updated_at = now()
                where test_version_id = ? and student_id = ?
                  and attempt_origin = 'SELF_PRACTICE' and status = 'IN_PROGRESS'
                """, testVersionId, studentId);
    }

    private void finalizeAttempt(AttemptContext attempt, String status) {
        jdbc.update("""
                update public.test_attempts
                set status = cast(? as public.attempt_status),
                  submitted_at = coalesce(submitted_at, now()),
                  last_saved_at = now(),
                  updated_at = now()
                where id = ?
                """, status, attempt.id());
    }

    private UUID activeAttempt(String predicate, UUID value, UUID studentId) {
        var ids = jdbc.query("select id from public.test_attempts where " + predicate +
                        " and student_id=? and status='IN_PROGRESS' order by started_at desc limit 1",
                (rs, ignored) -> rs.getObject("id", UUID.class), value, studentId);
        return ids.isEmpty() ? null : ids.getFirst();
    }

    private AssignmentContext loadAssignment(UUID id, boolean lock) {
        var values = jdbc.query("""
                select assignment.id, assignment.test_version_id, assignment.course_id, assignment.opens_at,
                  assignment.closes_at, assignment.max_attempts, assignment.duration_seconds,
                  assignment.show_result_after_submit, assignment.archived_at, version.duration_minutes,
                  version.primary_skill from public.test_assignments assignment
                join public.test_versions version on version.id=assignment.test_version_id where assignment.id=?
                """ + (lock ? " for update of assignment" : ""), (rs, ignored) -> new AssignmentContext(
                rs.getObject("id", UUID.class), rs.getObject("test_version_id", UUID.class),
                rs.getObject("course_id", UUID.class), rs.getObject("opens_at", OffsetDateTime.class),
                rs.getObject("closes_at", OffsetDateTime.class), rs.getShort("max_attempts"),
                rs.getObject("duration_seconds", Integer.class), rs.getBoolean("show_result_after_submit"),
                rs.getObject("archived_at", OffsetDateTime.class), rs.getInt("duration_minutes"),
                rs.getString("primary_skill")), id);
        if (values.isEmpty()) throw new ResourceNotFoundException("Không tìm thấy bài Speaking được giao");
        if (!"SPEAKING".equals(values.getFirst().skill())) throw new BusinessRuleException("Bài được giao không phải đề Speaking");
        return values.getFirst();
    }

    private AttemptContext loadAttempt(UUID id, UUID studentId, boolean lock) {
        var values = jdbc.query("""
                select attempt.id, attempt.test_assignment_id, attempt.test_version_id, attempt.student_id,
                  attempt.attempt_origin, attempt.status::text status, attempt.started_at, attempt.submitted_at,
                  attempt.expires_at, attempt.paused_remaining_seconds, assignment.course_id,
                  coalesce(assignment.show_result_after_submit, true) show_result,
                  version.title, version.description, version.primary_skill, version.builder_content::text builder_content
                from public.test_attempts attempt
                left join public.test_assignments assignment on assignment.id=attempt.test_assignment_id
                join public.test_versions version on version.id=attempt.test_version_id where attempt.id=?
                """ + (lock ? " for update of attempt" : ""), (rs, ignored) -> new AttemptContext(
                rs.getObject("id", UUID.class), rs.getObject("test_assignment_id", UUID.class),
                rs.getObject("test_version_id", UUID.class), rs.getObject("student_id", UUID.class),
                rs.getString("attempt_origin"), rs.getString("status"), rs.getObject("started_at", OffsetDateTime.class),
                rs.getObject("submitted_at", OffsetDateTime.class), rs.getObject("expires_at", OffsetDateTime.class),
                rs.getObject("paused_remaining_seconds", Long.class),
                rs.getObject("course_id", UUID.class), rs.getBoolean("show_result"), rs.getString("title"),
                rs.getString("description"), rs.getString("primary_skill"), readMap(rs.getString("builder_content"))), id);
        if (values.isEmpty() || !values.getFirst().studentId().equals(studentId)) {
            throw new ResourceNotFoundException("Không tìm thấy lượt làm bài Speaking");
        }
        var attempt = values.getFirst();
        if (!"SPEAKING".equals(attempt.skill())) throw new BusinessRuleException("Lượt làm này không phải đề Speaking");
        if ("ASSIGNMENT".equals(attempt.origin()) && attempt.courseId() == null) {
            SystemTestAssignmentService.assertAccess(jdbc, attempt.testAssignmentId(), studentId);
        } else if ("ASSIGNMENT".equals(attempt.origin()) && !memberships.hasActiveEnrollment(attempt.courseId(), studentId)) {
            throw new BusinessRuleException("Bạn không có ghi danh đang hoạt động trong khóa học này");
        }
        return attempt;
    }

    private void assertStudentMayAccess(AssignmentContext assignment, UUID studentId) {
        if (assignment.archivedAt() != null) throw new ResourceNotFoundException("Bài kiểm tra không còn khả dụng");
        if (assignment.courseId() == null) {
            SystemTestAssignmentService.assertAccess(jdbc, assignment.id(), studentId);
        } else if (!memberships.hasActiveEnrollment(assignment.courseId(), studentId)) {
            throw new BusinessRuleException("Bạn không có ghi danh đang hoạt động trong khóa học này");
        }
    }

    private void assertWithinWindow(AssignmentContext assignment, OffsetDateTime now) {
        if (assignment.opensAt() != null && now.isBefore(assignment.opensAt())) throw new BusinessRuleException("Bài kiểm tra chưa đến thời gian mở");
        if (assignment.closesAt() != null && !now.isBefore(assignment.closesAt())) throw new BusinessRuleException("Bài kiểm tra đã đóng");
    }

    private void assertInProgress(AttemptContext attempt) {
        if (!"IN_PROGRESS".equals(attempt.status())) throw new BusinessRuleException("Bài làm đã hoàn thành hoặc hết hạn");
    }

    private boolean isExpired(AttemptContext attempt) {
        return attempt.expiresAt() != null && now().isAfter(attempt.expiresAt());
    }

    private long remainingSeconds(OffsetDateTime expiresAt) {
        if (expiresAt == null) return 0;
        long seconds = expiresAt.toEpochSecond() - now().toEpochSecond();
        return Math.max(0, seconds);
    }

    private OffsetDateTime expiresAt(Integer customSeconds, int durationMinutes, OffsetDateTime closesAt, OffsetDateTime now) {
        int seconds = customSeconds != null ? customSeconds : Math.max(1, durationMinutes) * 60;
        var standard = now.plusSeconds(seconds);
        return closesAt != null && closesAt.isBefore(standard) ? closesAt : standard;
    }

    private OffsetDateTime now() { return OffsetDateTime.now(ZoneOffset.UTC); }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalArgumentException(e);
        }
    }

    private SpeakingAiAnalytics.SpeechMetrics readSpeechMetrics(String json) {
        if (json == null || json.isBlank() || "{}".equals(json.trim())) return SpeakingAiAnalytics.SpeechMetrics.empty();
        try {
            return objectMapper.readValue(json, SpeakingAiAnalytics.SpeechMetrics.class);
        } catch (Exception e) {
            return SpeakingAiAnalytics.SpeechMetrics.empty();
        }
    }

    private Map<String, Object> readMap(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }

    private List<SpeakingAiAnalytics.AnswerUpgrade> readAnswerUpgrades(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private List<String> readList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private int number(Object value, int fallback) {
        if (value instanceof Number n) return n.intValue();
        if (value instanceof String s) {
            try { return Integer.parseInt(s.trim()); } catch (NumberFormatException ignored) {}
        }
        return fallback;
    }

    private String text(Object value, String fallback) {
        return value instanceof String s && !s.isBlank() ? s.trim() : fallback;
    }

    private String nullableText(Object value) {
        return value instanceof String s && !s.isBlank() ? s.trim() : null;
    }

    private record VersionContext(UUID id, int durationMinutes, String skill) {}
    private record AssignmentContext(UUID id, UUID testVersionId, UUID courseId, OffsetDateTime opensAt,
                                     OffsetDateTime closesAt, short maxAttempts, Integer durationSeconds,
                                     boolean showResultAfterSubmit, OffsetDateTime archivedAt,
                                     int durationMinutes, String skill) {}
    private record AttemptContext(UUID id, UUID testAssignmentId, UUID testVersionId, UUID studentId,
                                  String origin, String status, OffsetDateTime startedAt, OffsetDateTime submittedAt,
                                  OffsetDateTime expiresAt, Long pausedRemainingSeconds, UUID courseId,
                                  boolean showResult, String title, String description, String skill,
                                  Map<String, Object> builderContent) {}
}
