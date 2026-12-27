package com.theieltsspells.testing.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.academic.application.AcademicMembershipService;
import com.theieltsspells.shared.application.BusinessRuleException;
import com.theieltsspells.shared.application.ConflictException;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import com.theieltsspells.shared.application.ReadingAttemptGradedEvent;
import com.theieltsspells.testing.application.dto.ReadingEvidenceMode;
import com.theieltsspells.testing.application.dto.ReadingAttemptResultResponse;
import com.theieltsspells.testing.application.dto.ReadingAnnotationResponse;
import com.theieltsspells.testing.application.dto.SaveReadingAnnotationRequest;
import com.theieltsspells.testing.application.dto.SaveReadingResponseItem;
import com.theieltsspells.testing.application.dto.SaveReadingResponsesRequest;
import com.theieltsspells.testing.application.dto.StudentReadingAssignmentResponse;
import com.theieltsspells.testing.application.dto.StudentReadingAttemptResponse;
import com.theieltsspells.testing.application.dto.StudentReadingCatalogItemResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** Student-facing Reading attempt workflow backed only by immutable TestVersion rows. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StudentReadingDeliveryService {

    private final JdbcTemplate jdbc;
    private final StudentAttemptAnnotationService annotationService;
    private final ObjectMapper objectMapper;
    private final AcademicMembershipService memberships;
    private final ReadingVersionMaterializer readingVersionMaterializer;
    private final ApplicationEventPublisher events;
    private final PracticeBankAccessService practiceAccess;
    private final ReadingAutoGrader grader = new ReadingAutoGrader();

    public List<StudentReadingAssignmentResponse> listAssignments(UUID studentId, String skill) {
        return jdbc.query("""
                select assignment.id assignment_id, assignment.test_version_id, version.title,
                  version.version_label, assignment.course_id, course.name course_name,
                  activity.id class_activity_id,
                  assignment.session_id, session.session_no, session.title session_title,
                  assignment.mode, assignment.opens_at, assignment.closes_at,
                  assignment.max_attempts, assignment.duration_seconds,
                  (select count(*) from public.test_attempts attempt
                    where attempt.test_assignment_id = assignment.id and attempt.student_id = ?) attempts_used,
                  exists (
                    select 1 from public.test_attempts attempt
                    where attempt.test_assignment_id = assignment.id
                      and attempt.student_id = ?
                      and attempt.status <> 'IN_PROGRESS'
                  ) completed_attempt,
                  exists (
                    select 1
                    from public.student_activity_attempts activity_attempt
                    join public.activity_evidence evidence on evidence.attempt_id = activity_attempt.id
                    where activity_attempt.class_activity_id = activity.id
                      and activity_attempt.student_id = ?
                      and activity_attempt.status = 'COMPLETED'
                  ) evidence_replacement,
                  (select max(attempt.expires_at) from public.test_attempts attempt
                    where attempt.test_assignment_id = assignment.id and attempt.student_id = ?
                      and attempt.status = 'IN_PROGRESS') active_attempt_expires_at
                from public.test_assignments assignment
                join public.test_versions version on version.id = assignment.test_version_id
                join public.courses course on course.id = assignment.course_id
                left join public.course_sessions session on session.id = assignment.session_id
                left join public.course_activities activity on activity.test_assignment_id = assignment.id
                join public.enrollments enrollment on enrollment.course_id = assignment.course_id
                where enrollment.student_id = ?
                  and enrollment.status = 'ACTIVE'
                  and version.primary_skill = cast(? as public.skill_type)
                  and assignment.archived_at is null
                order by coalesce(assignment.opens_at, assignment.created_at) desc
                """, (rs, ignored) -> new StudentReadingAssignmentResponse(
                rs.getObject("assignment_id", UUID.class), rs.getObject("test_version_id", UUID.class),
                rs.getString("title"), rs.getString("version_label"), rs.getObject("course_id", UUID.class),
                rs.getString("course_name"), rs.getObject("class_activity_id", UUID.class),
                rs.getObject("session_id", UUID.class),
                rs.getObject("session_no", Short.class), rs.getString("session_title"), rs.getString("mode"),
                rs.getObject("opens_at", OffsetDateTime.class), rs.getObject("closes_at", OffsetDateTime.class),
                rs.getShort("max_attempts"), rs.getInt("attempts_used"),
                rs.getBoolean("completed_attempt"), rs.getBoolean("evidence_replacement"),
                rs.getObject("duration_seconds", Integer.class),
                rs.getObject("active_attempt_expires_at", OffsetDateTime.class)
        ), studentId, studentId, studentId, studentId, studentId, skill);
    }

    public List<StudentReadingCatalogItemResponse> listPublishedTests(UUID studentId) {
        practiceAccess.requireAccess(studentId);
        return jdbc.query("""
                select test.id test_id, version.id test_version_id, test.code, version.title,
                  version.description, version.test_type, version.duration_minutes,
                  version.tags::text tags, version.published_at,
                  (select count(*) from public.test_version_sections section
                    where section.test_version_id = version.id) sections_count,
                  (select count(*) from public.test_version_questions question
                    where question.test_version_id = version.id) total_questions,
                  (select count(*) from public.test_attempts attempt
                    where attempt.student_id = ? and attempt.test_version_id = version.id
                      and attempt.attempt_origin = 'SELF_PRACTICE' and attempt.adaptive_recommendation_id is null and attempt.metadata->>'tutorProposalId' is null) attempts_count,
                  active_attempt.id active_attempt_id,
                  active_attempt.expires_at active_attempt_expires_at,
                  previous_attempt.final_score last_score
                from public.tests test
                join public.test_versions version on version.id = test.current_published_version_id
                left join lateral (
                  select attempt.id, attempt.expires_at
                  from public.test_attempts attempt
                  where attempt.student_id = ? and attempt.test_version_id = version.id
                    and attempt.attempt_origin = 'SELF_PRACTICE' and attempt.adaptive_recommendation_id is null and attempt.metadata->>'tutorProposalId' is null and attempt.status = 'IN_PROGRESS'
                  order by attempt.started_at desc limit 1
                ) active_attempt on true
                left join lateral (
                  select attempt.final_score
                  from public.test_attempts attempt
                  where attempt.student_id = ? and attempt.test_version_id = version.id
                    and attempt.attempt_origin = 'SELF_PRACTICE' and attempt.adaptive_recommendation_id is null and attempt.metadata->>'tutorProposalId' is null and attempt.status <> 'IN_PROGRESS'
                  order by attempt.submitted_at desc nulls last, attempt.started_at desc limit 1
                ) previous_attempt on true
                where test.status = 'PUBLISHED'
                  and version.primary_skill = 'READING'
                order by version.published_at desc, version.title
                """, (rs, ignored) -> new StudentReadingCatalogItemResponse(
                rs.getObject("test_id", UUID.class), rs.getObject("test_version_id", UUID.class),
                rs.getString("code"), rs.getString("title"), rs.getString("description"),
                rs.getString("test_type"), rs.getInt("sections_count"), rs.getInt("total_questions"),
                rs.getInt("duration_minutes"), readStrings(rs.getString("tags")),
                rs.getObject("published_at", OffsetDateTime.class), rs.getInt("attempts_count"),
                rs.getObject("active_attempt_id", UUID.class),
                rs.getObject("active_attempt_expires_at", OffsetDateTime.class), rs.getBigDecimal("last_score")
        ), studentId, studentId, studentId);
    }

    @Transactional
    public StudentReadingAttemptResponse startOrResume(UUID assignmentId, UUID studentId) {
        var assignment = loadAssignment(assignmentId, true);
        assertStudentMayAccess(assignment, studentId);
        // Share the root-test lock with self-practice and confirmed Tutor creation.
        jdbc.queryForList("select t.id from tests t join test_versions v on v.test_id=t.id where v.id=? for update of t",assignment.testVersionId());
        var now = now();
        assertWithinAssignmentWindow(assignment, now);

        var active = jdbc.query("""
                select id from public.test_attempts
                where test_assignment_id = ? and student_id = ? and status = 'IN_PROGRESS'
                order by started_at desc limit 1
                """, (rs, ignored) -> rs.getObject("id", UUID.class), assignmentId, studentId);
        if (!active.isEmpty()) {
            return attemptPayload(loadAttempt(active.getFirst(), studentId, false));
        }

        Integer used = jdbc.queryForObject("""
                select count(*) from public.test_attempts where test_assignment_id = ? and student_id = ?
                """, Integer.class, assignmentId, studentId);
        if (used != null && used >= assignment.maxAttempts()) {
            throw new BusinessRuleException("Bạn đã dùng hết số lượt làm bài được phép");
        }

        OffsetDateTime expiresAt = expiresAt(assignment, now);
        if (!expiresAt.isAfter(now)) {
            throw new BusinessRuleException("Bài kiểm tra đã hết thời gian làm bài");
        }
        short attemptNo = (short) ((used == null ? 0 : used) + 1);
        UUID attemptId = jdbc.queryForObject("""
                insert into public.test_attempts(
                  test_assignment_id, test_version_id, student_id, attempt_no, status,
                  started_at, expires_at, last_saved_at
                ) values (?, ?, ?, ?, 'IN_PROGRESS', ?, ?, ?)
                returning id
                """, UUID.class, assignment.id(), assignment.testVersionId(), studentId,
                attemptNo, now, expiresAt, now);
        return attemptPayload(loadAttempt(attemptId, studentId, false));
    }

    @Transactional
    public StudentReadingAttemptResponse startOrResumeSelfPractice(UUID testVersionId, UUID studentId) {
        return startOrResumeSelfPractice(testVersionId, studentId, false);
    }

    @Transactional
    public StudentReadingAttemptResponse startOrResumeSelfPractice(UUID testVersionId, UUID studentId,
                                                                   boolean restart) {
        return startOrResumeSelfPractice(testVersionId, studentId, restart, null);
    }

    @Transactional
    public StudentReadingAttemptResponse startOrResumeSelfPractice(UUID testVersionId, UUID studentId,
                                                                   boolean restart, Integer durationMinutes) {
        if (durationMinutes != null && (durationMinutes < 5 || durationMinutes > 120 || durationMinutes % 5 != 0)) {
            throw new BusinessRuleException("Thời gian luyện tập phải từ 5 đến 120 phút, theo bước 5 phút");
        }
        practiceAccess.requireAccess(studentId);
        var versions = jdbc.query("""
                select version.id test_version_id, version.title, version.description,
                  version.duration_minutes, version.primary_skill, version.builder_content::text builder_content
                from public.tests test
                join public.test_versions version on version.id = test.current_published_version_id
                where version.id = ? and test.status = 'PUBLISHED'
                for update of test
                """, (rs, ignored) -> new SelfPracticeVersion(
                rs.getObject("test_version_id", UUID.class), rs.getString("title"),
                rs.getString("description"), rs.getInt("duration_minutes"), rs.getString("primary_skill"),
                rs.getString("builder_content")
        ), testVersionId);
        if (versions.isEmpty() || (!"READING".equals(versions.getFirst().skill()) && !"LISTENING".equals(versions.getFirst().skill()))) {
            throw new ResourceNotFoundException("Không tìm thấy đề tự luyện đã xuất bản");
        }
        var version = versions.getFirst();
        readingVersionMaterializer.ensureMaterialized(version.id(), readMap(version.builderContent()));

        var active = jdbc.query("""
                select id from public.test_attempts
                where test_version_id = ? and student_id = ?
                  and attempt_origin = 'SELF_PRACTICE' and adaptive_recommendation_id is null and metadata->>'tutorProposalId' is null and status = 'IN_PROGRESS'
                order by started_at desc limit 1
                """, (rs, ignored) -> rs.getObject("id", UUID.class), testVersionId, studentId);
        Integer previousDuration = null;
        if (!active.isEmpty()) {
            if (!restart) {
                return attemptPayload(loadAttempt(active.getFirst(), studentId, false));
            }
            previousDuration = jdbc.queryForObject("select (metadata->>'practiceDurationSeconds')::integer / 60 from public.test_attempts where id = ?",
                    Integer.class, active.getFirst());
            finalizeAttempt(loadAttempt(active.getFirst(), studentId, true), "EXPIRED");
        }

        Integer used = jdbc.queryForObject("""
                select count(*) from public.test_attempts
                where test_version_id = ? and student_id = ? and attempt_origin = 'SELF_PRACTICE' and adaptive_recommendation_id is null and metadata->>'tutorProposalId' is null
                """, Integer.class, testVersionId, studentId);
        var now = now();
        int selectedMinutes = durationMinutes != null ? durationMinutes
                : previousDuration != null ? previousDuration : Math.max(1, version.durationMinutes());
        var expiresAt = now.plusMinutes(selectedMinutes);
        short attemptNo = (short) Math.min(Short.MAX_VALUE, (used == null ? 0 : used) + 1);
        UUID attemptId = jdbc.queryForObject("""
                insert into public.test_attempts(
                  test_assignment_id, test_version_id, student_id, attempt_no, status,
                  started_at, expires_at, last_saved_at, attempt_origin, paused_remaining_seconds, metadata
                ) values (null, ?, ?, ?, 'IN_PROGRESS', ?, ?, ?, 'SELF_PRACTICE', ?, cast(? as jsonb))
                returning id
                """, UUID.class, version.id(), studentId, attemptNo, now, expiresAt, now,
                selectedMinutes * 60L, json(Map.of("practiceDurationSeconds", selectedMinutes * 60)));
        return attemptPayload(loadAttempt(attemptId, studentId, false));
    }

    @Transactional
    public UUID startAdaptivePractice(UUID version, UUID student, UUID recommendation, String group,
                                     List<String> questionKeys, int minutes) {
        var versions=jdbc.queryForList("""
                select v.id from test_versions v join tests t on t.current_published_version_id=v.id
                where v.id=? and t.status='PUBLISHED' and v.primary_skill='READING' for update of t
                """,UUID.class,version);
        if(versions.isEmpty()) throw new ConflictException("Đề nguồn không còn được xuất bản");
        var actual=jdbc.query("""
                select q.question_key from test_version_questions q join test_version_question_groups g on g.id=q.group_id
                where q.test_version_id=? and g.group_key=? order by q.question_no
                """,(rs,i)->rs.getString(1),version,group);
        if(actual.isEmpty() || !actual.equals(questionKeys)) throw new ConflictException("Nhóm câu không còn phù hợp; hãy cập nhật đề xuất");
        var now=now();
        UUID attempt=jdbc.queryForObject("""
                insert into test_attempts(test_version_id,student_id,attempt_no,status,attempt_origin,
                  adaptive_recommendation_id,started_at,expires_at,last_saved_at,metadata,paused_remaining_seconds)
                values(?,?,1,'IN_PROGRESS','SELF_PRACTICE',?,?,?,?,cast(? as jsonb),?) returning id
                """,UUID.class,version,student,recommendation,now,now.plusMinutes(minutes),now,
                json(Map.of("adaptiveDurationSeconds",minutes*60)),minutes*60L);
        for(String key:actual) jdbc.update("insert into test_attempt_question_selections values(?,?)",attempt,key);
        return attempt;
    }

    private java.util.Set<String> selection(UUID attempt) {
        return new java.util.HashSet<>(jdbc.query("select question_key from test_attempt_question_selections where attempt_id=?",(rs,i)->rs.getString(1),attempt));
    }

    /** Uses the existing micro-practice pipeline with no fabricated Adaptive recommendation FK. */
    @Transactional
    public UUID startTutorPractice(UUID version,UUID student,UUID proposal,String group,List<String> keys,int minutes,String kind) {
        jdbc.queryForList("select t.id from tests t join test_versions v on v.test_id=t.id where v.id=? for update of t",version);
        var previous=jdbc.queryForList("select id,test_version_id from test_attempts where student_id=? and metadata->>'tutorProposalId'=?",student,proposal.toString());
        if(!previous.isEmpty()) {
            UUID id=(UUID)previous.getFirst().get("id");
            if(!version.equals(previous.getFirst().get("test_version_id"))||!selection(id).equals(new java.util.HashSet<>(keys)))throw new ConflictException("Mã thao tác đã dùng cho bài luyện khác.");
            return id;
        }
        if(minutes<1||minutes>60||keys.isEmpty()||keys.size()>40)throw new ConflictException("Phạm vi bài luyện chưa hợp lệ.");
        Boolean active=jdbc.queryForObject("""
                select exists(select 1 from test_attempts a join test_versions av on av.id=a.test_version_id
                  join test_versions wanted on wanted.test_id=av.test_id
                  where wanted.id=? and a.student_id=? and a.status='IN_PROGRESS')
                """,Boolean.class,version,student);
        if(Boolean.TRUE.equals(active))throw new ConflictException("Bạn đang làm bài cùng nguồn; hãy hoàn tất trước khi tạo bài luyện.");
        UUID id=startAdaptivePractice(version,student,null,group,keys,minutes);
        jdbc.update("update test_attempts set metadata=metadata||cast(? as jsonb) where id=?",json(Map.of("tutorProposalId",proposal,"tutorPracticeKind",kind)),id);
        return id;
    }

    private List<ReadingAutoGrader.QuestionDefinition> definitions(AttemptContext attempt) {
        var keys=selection(attempt.id());
        return definitions(attempt.testVersionId()).stream().filter(q->keys.isEmpty() || keys.contains(q.questionKey())).toList();
    }

    private List<Map<String,Object>> selectedSections(AttemptContext attempt) {
        var sections=studentSections(attempt.testVersionId(),!"IN_PROGRESS".equals(attempt.status()) && attempt.showResultAfterSubmit());
        var keys=selection(attempt.id());
        if(keys.isEmpty()) return sections;
        for(var section:sections) {
            var groups=list(section,"questionGroups");
            for(var group:groups) list(group,"questions").removeIf(q->!keys.contains(q.get("key")));
            groups.removeIf(g->list(g,"questions").isEmpty());
        }
        return sections.stream().filter(s->!list(s,"questionGroups").isEmpty()).toList();
    }

    public StudentReadingAttemptResponse getAttempt(UUID attemptId, UUID studentId) {
        return attemptPayload(loadAttempt(attemptId, studentId, false));
    }

    @Transactional
    public StudentReadingAttemptResponse resumeAttempt(UUID attemptId, UUID studentId) {
        return resumeAttempt(attemptId, studentId, null);
    }

    @Transactional
    public StudentReadingAttemptResponse resumeAttempt(UUID attemptId, UUID studentId, String requestedMode) {
        if (requestedMode != null && !List.of("EXAM", "PRACTICE").contains(requestedMode)) {
            throw new BusinessRuleException("Chế độ làm bài không hợp lệ");
        }
        var attempt = loadAttempt(attemptId, studentId, true);
        assertInProgress(attempt);
        boolean startExam = List.of("READING", "LISTENING").contains(attempt.skill()) && "EXAM".equals(requestedMode)
                && "SELF_PRACTICE".equals(attempt.origin()) && !"EXAM".equals(attempt.mode());
        boolean exam = startExam || "EXAM".equals(attempt.mode());
        if (exam && !startExam && isExpired(attempt)) {
            finalizeAttempt(attempt, "EXPIRED");
            return attemptPayload(loadAttempt(attemptId, studentId, false));
        }
        var paused = pausedRemainingSeconds(attempt);
        if ("SELF_PRACTICE".equals(attempt.origin()) && (paused != null || startExam)) {
            long budget = Math.min(fullDurationSeconds(attempt), paused != null
                    ? Math.max(0, paused) : remainingSeconds(attempt.expiresAt()));
            jdbc.update("""
                    update public.test_attempts set expires_at = ?, paused_remaining_seconds = null,
                      metadata = coalesce(metadata, '{}'::jsonb) || cast(? as jsonb), updated_at = now()
                    where id = ? and status = 'IN_PROGRESS'
                    """, now().plusSeconds(budget), json(Map.of("timerMode", exam ? "EXAM" : "PRACTICE")), attempt.id());
        }
        return attemptPayload(loadAttempt(attemptId, studentId, false));
    }

    @Transactional
    public StudentReadingAttemptResponse configureListeningTiming(UUID attemptId, UUID studentId,
                                                                  int audioSeconds, int reviewSeconds) {
        if (audioSeconds < 1 || audioSeconds > 7200 || !List.of(0, 60, 120).contains(reviewSeconds)) {
            throw new BusinessRuleException("Thời lượng Listening không hợp lệ");
        }
        var attempt = loadAttempt(attemptId, studentId, true);
        assertInProgress(attempt);
        if (!"LISTENING".equals(attempt.skill())) {
            throw new BusinessRuleException("Chỉ áp dụng thời lượng audio cho Listening");
        }
        Integer configured = jdbc.queryForObject("select (metadata->>'listeningReviewSeconds')::integer from public.test_attempts where id = ?",
                Integer.class, attemptId);
        if (configured == null) {
            if (isExpired(attempt)) throw new BusinessRuleException("Bài làm đã hết thời gian");
            long budget = reviewSeconds == 0 ? effectiveRemainingSeconds(attempt) : (long) audioSeconds + reviewSeconds;
            if ("ASSIGNMENT".equals(attempt.origin())) budget = Math.min(budget, effectiveRemainingSeconds(attempt));
            jdbc.update("""
                    update public.test_attempts set expires_at = ?, paused_remaining_seconds = null,
                      metadata = coalesce(metadata, '{}'::jsonb) || cast(? as jsonb), updated_at = now()
                    where id = ?
                    """, now().plusSeconds(budget), json(Map.of("listeningReviewSeconds", reviewSeconds,
                    "listeningDurationSeconds", budget, "timerMode", "EXAM")), attemptId);
        } else {
            return resumeAttempt(attemptId, studentId, "EXAM");
        }
        return attemptPayload(loadAttempt(attemptId, studentId, false));
    }

    @Transactional
    public StudentReadingAttemptResponse finishListeningAudio(UUID attemptId, UUID studentId) {
        var attempt = loadAttempt(attemptId, studentId, true);
        assertInProgress(attempt);
        if (!"LISTENING".equals(attempt.skill())) {
            throw new BusinessRuleException("Chỉ áp dụng cho Listening");
        }
        if (isExpired(attempt)) throw new BusinessRuleException("Bài làm đã hết thời gian");
        Integer review = jdbc.queryForObject("select (metadata->>'listeningReviewSeconds')::integer from public.test_attempts where id = ?",
                Integer.class, attemptId);
        if (review == null || review == 0) return attemptPayload(attempt);
        Boolean finished = jdbc.queryForObject("select coalesce((metadata->>'listeningAudioFinished')::boolean, false) from public.test_attempts where id = ?",
                Boolean.class, attemptId);
        if (!Boolean.TRUE.equals(finished)) {
            long elapsed = Math.max(0, fullDurationSeconds(attempt) - effectiveRemainingSeconds(attempt));
            long remainingReview = "ASSIGNMENT".equals(attempt.origin()) ? Math.min(review, effectiveRemainingSeconds(attempt)) : review;
            jdbc.update("""
                    update public.test_attempts set expires_at = ?,
                      metadata = coalesce(metadata, '{}'::jsonb) || cast(? as jsonb), updated_at = now()
                    where id = ?
                    """, now().plusSeconds(remainingReview), json(Map.of("listeningAudioFinished", true,
                    "listeningDurationSeconds", elapsed + remainingReview)), attemptId);
        }
        return attemptPayload(loadAttempt(attemptId, studentId, false));
    }

    @Transactional
    public void pauseAttempt(UUID attemptId, UUID studentId) {
        var attempt = loadAttempt(attemptId, studentId, true);
        if (!"SELF_PRACTICE".equals(attempt.origin()) || !"IN_PROGRESS".equals(attempt.status())
                || "EXAM".equals(attempt.mode()) || pausedRemainingSeconds(attempt) != null) {
            return;
        }
        jdbc.update("""
                update public.test_attempts
                set paused_remaining_seconds = ?,
                  updated_at = now()
                where id = ? and status = 'IN_PROGRESS'
                """, pauseBudgetSeconds(attempt), attempt.id());
    }

    @Transactional
    public StudentReadingAttemptResponse saveResponses(UUID attemptId, SaveReadingResponsesRequest request,
                                                       UUID studentId) {
        var attempt = loadAttempt(attemptId, studentId, true);
        assertInProgress(attempt);
        if (isExpired(attempt)) {
            finalizeAttempt(attempt, "EXPIRED");
            throw new BusinessRuleException("Đã hết thời gian làm bài; bài đã được chấm với các đáp án đã lưu");
        }

        var questions = definitions(attempt).stream()
                .collect(Collectors.toMap(ReadingAutoGrader.QuestionDefinition::questionKey, value -> value));
        var seen = new java.util.HashSet<String>();
        for (var response : request.responses()) {
            if (!seen.add(response.questionKey())) {
                throw new BusinessRuleException("Một câu hỏi chỉ được lưu một lần trong mỗi yêu cầu");
            }
            var question = questions.get(response.questionKey());
            if (question == null) {
                throw new BusinessRuleException("Câu hỏi không thuộc phiên bản đề này: " + response.questionKey());
            }
            if (!response.answer().isObject()) {
                throw new BusinessRuleException("Đáp án phải có dạng đối tượng JSON, ví dụ {\"value\": \"A\"}");
            }
            var normalized = grader.normalizedValues(response.answer());
            jdbc.update("""
                    insert into public.test_attempt_responses(
                      attempt_id, question_key, question_type, answer, normalized_answer,
                      max_score, client_revision, answered_at, updated_at
                    ) values (?, ?, ?, cast(? as jsonb), cast(? as jsonb), ?, ?, now(), now())
                    on conflict (attempt_id, question_key) do update set
                      answer = excluded.answer,
                      normalized_answer = excluded.normalized_answer,
                      is_correct = null,
                      auto_score = null,
                      max_score = excluded.max_score,
                      client_revision = excluded.client_revision,
                      answered_at = now(),
                      updated_at = now()
                    where public.test_attempt_responses.client_revision <= excluded.client_revision
                    """, attempt.id(), question.questionKey(), question.typeFormat(), json(response.answer()),
                    json(normalized), question.maxScore(), response.clientRevision());
        }
        jdbc.update("""
                update public.test_attempts set last_saved_at = now(), updated_at = now() where id = ?
                """, attempt.id());
        return attemptPayload(loadAttempt(attempt.id(), studentId, false));
    }

    @Transactional
    public ReadingAnnotationResponse saveAnnotation(UUID attemptId, UUID annotationId,
                                                    SaveReadingAnnotationRequest request, UUID studentId) {
        loadAttempt(attemptId, studentId, false);
        return annotationService.save(attemptId, annotationId, request, studentId);
    }

    @Transactional
    public void deleteAnnotation(UUID attemptId, UUID annotationId, UUID studentId) {
        loadAttempt(attemptId, studentId, false);
        annotationService.delete(attemptId, annotationId, studentId);
    }

    @Transactional
    public ReadingAttemptResultResponse submit(UUID attemptId, UUID studentId) {
        var attempt = loadAttempt(attemptId, studentId, true);
        boolean finalized = false;
        if ("IN_PROGRESS".equals(attempt.status())) {
            finalizeAttempt(attempt, isExpired(attempt) ? "EXPIRED" : "GRADED");
            finalized = true;
        }
        var completed = loadAttempt(attemptId, studentId, false);
        if (finalized && "READING".equals(completed.skill()) && completed.showResultAfterSubmit()) {
            events.publishEvent(gradedEvent(completed));
        }
        return result(completed, false);
    }

    private ReadingAttemptGradedEvent gradedEvent(AttemptContext attempt) {
        String evidenceSource = jdbc.queryForObject("""
                select case when metadata->>'adaptiveEvidenceSource' in ('PLACEMENT', 'MOCK_TEST')
                            then metadata->>'adaptiveEvidenceSource' else 'PRACTICE' end
                  from public.test_attempts where id = ?
                """, String.class, attempt.id());
        var responses = storedResponses(attempt.id()).stream()
                .collect(Collectors.toMap(StoredResponse::questionKey, value -> value));
        var evidence = definitions(attempt).stream().map(question -> {
            var response = responses.get(question.questionKey());
            boolean answered = response != null && !grader.normalizedValues(response.answer()).isEmpty();
            return new ReadingAttemptGradedEvent.QuestionEvidence(
                    question.questionKey(), question.typeFormat(), answered,
                    answered ? response.correct() : null
            );
        }).toList();
        return new ReadingAttemptGradedEvent(
                attempt.id(), attempt.studentId(), attempt.testVersionId(), attempt.skill(),
                attempt.title(), attempt.submittedAt(), evidence, evidenceSource
        );
    }

    /** Public application query for rebuilding the adaptive projection from persisted grades. */
    public List<ReadingAttemptGradedEvent> adaptiveEvidence(UUID learnerId, java.util.Set<UUID> knownAttempts) {
        return jdbc.query("""
                select attempt.id
                from public.test_attempts attempt
                join public.test_versions version on version.id = attempt.test_version_id
                left join public.test_assignments assignment on assignment.id = attempt.test_assignment_id
                where attempt.student_id = ? and version.primary_skill = 'READING'
                  and attempt.status in ('GRADED', 'EXPIRED') and attempt.submitted_at is not null
                  and coalesce(assignment.show_result_after_submit, true)
                  and (assignment.id is null or assignment.audience = 'SYSTEM' or exists (
                    select 1 from public.enrollments enrollment
                    where enrollment.student_id = attempt.student_id
                      and enrollment.course_id = assignment.course_id and enrollment.status = 'ACTIVE'
                  ))
                order by attempt.submitted_at, attempt.id
                """, (rs, ignored) -> rs.getObject(1, UUID.class), learnerId).stream()
                .filter(id -> !knownAttempts.contains(id))
                .map(id -> gradedEvent(loadAttempt(id, learnerId, false)))
                .toList();
    }

    public ReadingAttemptResultResponse getResult(UUID attemptId, UUID studentId) {
        var attempt = loadAttempt(attemptId, studentId, false);
        if ("IN_PROGRESS".equals(attempt.status())) {
            throw new ConflictException("Bài làm chưa được nộp");
        }
        return result(attempt, false);
    }

    /** Teacher-only delivery of the immutable attempt payload, including saved answers. */
    public StudentReadingAttemptResponse getAdminAttempt(UUID attemptId, UUID courseId) {
        return attemptPayload(loadAttemptForCourse(attemptId, courseId));
    }

    /** Teacher-only result delivery. It deliberately ignores the student's result visibility flag. */
    public ReadingAttemptResultResponse getAdminResult(UUID attemptId, UUID courseId) {
        var attempt = loadAttemptForCourse(attemptId, courseId);
        if ("IN_PROGRESS".equals(attempt.status())) {
            throw new ConflictException("Bài làm chưa được nộp");
        }
        return result(attempt, true);
    }

    private void finalizeAttempt(AttemptContext attempt, String finalStatus) {
        var definitions = definitions(attempt);
        var rawResponses = storedResponses(attempt.id());
        var slots = grader.multipleAnswerSlots(definitions, rawResponses.stream()
                .collect(Collectors.toMap(StoredResponse::questionKey, StoredResponse::answer)));
        for (var question : definitions) {
            if (!slots.containsKey(question.questionKey())) continue;
            jdbc.update("""
                    insert into public.test_attempt_responses(attempt_id, question_key, question_type,
                      answer, normalized_answer, max_score, client_revision, answered_at, updated_at)
                    values (?, ?, ?, cast(? as jsonb), '[]'::jsonb, ?, 1, now(), now())
                    on conflict (attempt_id, question_key) do update set answer = excluded.answer
                    """, attempt.id(), question.questionKey(), question.typeFormat(),
                    json(Map.of("value", slots.get(question.questionKey()))), question.maxScore());
        }
        var responses = storedResponses(attempt.id());
        var byKey = responses.stream().collect(Collectors.toMap(StoredResponse::questionKey, value -> value));
        BigDecimal totalScore = BigDecimal.ZERO;
        BigDecimal maxScore = BigDecimal.ZERO;
        int correct = 0;
        int incorrect = 0;
        int unanswered = 0;

        for (var question : definitions) {
            maxScore = maxScore.add(question.maxScore());
            var response = byKey.get(question.questionKey());
            if (response == null || grader.normalizedValues(response.answer()).isEmpty()) {
                unanswered++;
                continue;
            }
            var evaluation = grader.evaluate(question, response.answer());
            totalScore = totalScore.add(evaluation.score());
            if (evaluation.correct()) {
                correct++;
            } else {
                incorrect++;
            }
            jdbc.update("""
                    update public.test_attempt_responses set normalized_answer = cast(? as jsonb),
                      is_correct = ?, auto_score = ?, max_score = ?, updated_at = now()
                    where id = ?
                    """, json(evaluation.normalizedAnswer()), evaluation.correct(), evaluation.score(),
                    question.maxScore(), response.id());
        }

        var metadata = Map.<String, Object>of("scoring", Map.of(
                "correctCount", correct,
                "incorrectCount", incorrect,
                "unansweredCount", unanswered,
                "maxScore", maxScore
        ));
        jdbc.update("""
                update public.test_attempts
                set status = cast(? as public.attempt_status), submitted_at = now(),
                  auto_score = ?, final_score = ?, metadata = coalesce(metadata, '{}'::jsonb) || cast(? as jsonb),
                  last_saved_at = now(), updated_at = now()
                where id = ?
                """, finalStatus, totalScore, totalScore, json(metadata), attempt.id());
    }

    private ReadingAttemptResultResponse result(AttemptContext attempt, boolean privileged) {
        var definitions = definitions(attempt);
        var responses = storedResponses(attempt.id()).stream()
                .collect(Collectors.toMap(StoredResponse::questionKey, value -> value));
        BigDecimal maxScore = definitions.stream().map(ReadingAutoGrader.QuestionDefinition::maxScore)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        var solutionsByQuestion = solutions(attempt.testVersionId());
        var evidenceByQuestion = evidenceSpans(attempt.testVersionId());
        boolean visible = privileged || attempt.showResultAfterSubmit();
        int correct = 0;
        int incorrect = 0;
        int unanswered = 0;
        var questions = new ArrayList<ReadingAttemptResultResponse.QuestionResult>();
        for (var definition : definitions) {
            var response = responses.get(definition.questionKey());
            boolean answered = response != null && !grader.normalizedValues(response.answer()).isEmpty();
            if (!answered) {
                unanswered++;
            } else if (Boolean.TRUE.equals(response.correct())) {
                correct++;
            } else {
                incorrect++;
            }
            var solutionDelivery = solutionsByQuestion.get(definition.questionKey());
            boolean solutionVisible = visible
                    && (privileged || solutionDelivery == null || solutionDelivery.visibleToStudent());
            var evidence = solutionVisible
                    ? evidenceByQuestion.getOrDefault(definition.questionKey(), List.of())
                    : List.<ReadingAttemptResultResponse.EvidenceSpan>of();
            questions.add(new ReadingAttemptResultResponse.QuestionResult(
                    definition.questionKey(), definition.questionNo(), response == null ? Map.of() : readMap(response.answer()), answered,
                    response == null ? null : response.correct(),
                    response == null ? BigDecimal.ZERO : response.autoScore(), definition.maxScore(),
                    visible ? definition.correctAnswers() : List.of(),
                    solutionVisible ? definition.explanation() : null,
                    solutionVisible && solutionDelivery != null ? solutionDelivery.solution() : null,
                    evidence,
                    solutionVisible ? legacyEvidenceSpan(evidence) : null
            ));
        }
        return new ReadingAttemptResultResponse(attempt.id(), attempt.status(), attempt.origin(), attempt.submittedAt(),
                attempt.expiresAt(), attempt.autoScore(), maxScore, correct, incorrect, unanswered,
                visible, visible ? questions : List.of(),
                "SELF_PRACTICE".equals(attempt.origin())
                        ? ReadingAttemptTiming.elapsedSeconds(fullDurationSeconds(attempt), attempt.expiresAt(),
                        attempt.submittedAt(), attempt.pausedRemainingSeconds()) : null);
    }

    private StudentReadingAttemptResponse attemptPayload(AttemptContext attempt) {
        return new StudentReadingAttemptResponse(
                attempt.id(), attempt.assignmentId(), attempt.courseId(), attempt.classActivityId(),
                attempt.origin(), attempt.testVersionId(), attempt.status(),
                attempt.startedAt(), attempt.expiresAt(), effectiveRemainingSeconds(attempt),
                attempt.mode(), Math.max(0, fullDurationSeconds(attempt) - effectiveRemainingSeconds(attempt)),
                attempt.title(), attempt.description(), attempt.showResultAfterSubmit(),
                selectedSections(attempt), savedResponseDtos(storedResponses(attempt.id())),
                annotations(attempt.id()),
                attempt.autoScore(), attempt.finalScore(),
                jdbc.queryForObject("select (metadata->>'listeningReviewSeconds')::integer from public.test_attempts where id = ?",
                        Integer.class, attempt.id()),
                Boolean.TRUE.equals(jdbc.queryForObject("select coalesce((metadata->>'listeningAudioFinished')::boolean, false) from public.test_attempts where id = ?", Boolean.class, attempt.id())),
                attempt.assignmentId() != null && attempt.courseId() == null,
                !selection(attempt.id()).isEmpty()
        );
    }

    private ReadingAnnotationResponse annotation(UUID attemptId, UUID annotationId) {
        var values = jdbc.query("""
                select id, section_key, annotation_type, color, start_offset, end_offset,
                  selected_text, prefix_text, suffix_text, note_text, created_at, updated_at
                from public.test_attempt_annotations where attempt_id = ? and id = ?
                """, this::mapAnnotation, attemptId, annotationId);
        if (values.isEmpty()) {
            throw new ResourceNotFoundException("Không tìm thấy ghi chú");
        }
        return values.getFirst();
    }

    private List<ReadingAnnotationResponse> annotations(UUID attemptId) {
        return jdbc.query("""
                select id, section_key, annotation_type, color, start_offset, end_offset,
                  selected_text, prefix_text, suffix_text, note_text, created_at, updated_at
                from public.test_attempt_annotations
                where attempt_id = ? order by section_key, start_offset, created_at
                """, this::mapAnnotation, attemptId);
    }

    private ReadingAnnotationResponse mapAnnotation(java.sql.ResultSet rs, int ignored) throws java.sql.SQLException {
        return new ReadingAnnotationResponse(
                rs.getObject("id", UUID.class), rs.getString("section_key"),
                rs.getString("annotation_type"), rs.getString("color"),
                rs.getInt("start_offset"), rs.getInt("end_offset"),
                rs.getString("selected_text"), rs.getString("prefix_text"),
                rs.getString("suffix_text"), rs.getString("note_text"),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class)
        );
    }

    private List<Map<String, Object>> studentSections(UUID versionId, boolean reviewVisible) {
        var sections = jdbc.query("""
                select id, section_key, section_no, title, content_html
                from public.test_version_sections where test_version_id = ? order by display_order
                """, (rs, ignored) -> section(rs), versionId);
        var sectionById = sections.stream().collect(Collectors.toMap(
                value -> (UUID) value.get("_id"), value -> value, (left, right) -> left, LinkedHashMap::new));
        var groupsById = new LinkedHashMap<UUID, Map<String, Object>>();
        jdbc.query("""
                select id, section_id, group_key, title, type_format, instructions, answer_config::text answer_config
                from public.test_version_question_groups where test_version_id = ? order by display_order
                """, rs -> {
            UUID id = rs.getObject("id", UUID.class);
            var group = new LinkedHashMap<String, Object>();
            group.put("_id", id);
            group.put("key", rs.getString("group_key"));
            group.put("title", rs.getString("title"));
            group.put("typeFormat", rs.getString("type_format"));
            group.put("instructions", rs.getString("instructions"));
            group.put("answerConfig", readMap(rs.getString("answer_config")));
            group.put("sharedOptions", new ArrayList<Map<String, Object>>());
            group.put("questions", new ArrayList<Map<String, Object>>());
            groupsById.put(id, group);
            var section = sectionById.get(rs.getObject("section_id", UUID.class));
            if (section != null) {
                list(section, "questionGroups").add(group);
            }
        }, versionId);

        var questionsById = new LinkedHashMap<UUID, Map<String, Object>>();
        jdbc.query("""
                select id, group_id, question_key, question_no, type_format, prompt, max_score
                from public.test_version_questions where test_version_id = ? order by question_no
                """, rs -> {
            UUID id = rs.getObject("id", UUID.class);
            var question = new LinkedHashMap<String, Object>();
            question.put("_id", id);
            question.put("key", rs.getString("question_key"));
            question.put("number", rs.getInt("question_no"));
            question.put("typeFormat", rs.getString("type_format"));
            question.put("prompt", rs.getString("prompt"));
            question.put("maxScore", rs.getBigDecimal("max_score"));
            question.put("options", new ArrayList<Map<String, Object>>());
            questionsById.put(id, question);
            var group = groupsById.get(rs.getObject("group_id", UUID.class));
            if (group != null) {
                list(group, "questions").add(question);
            }
        }, versionId);

        jdbc.query("""
                select group_id, question_id, option_key, option_code, content
                from public.test_version_question_options where test_version_id = ? order by display_order
                """, rs -> {
            var option = new LinkedHashMap<String, Object>();
            option.put("key", rs.getString("option_key"));
            option.put("code", rs.getString("option_code"));
            option.put("text", rs.getString("content"));
            UUID questionId = rs.getObject("question_id", UUID.class);
            if (questionId == null) {
                var group = groupsById.get(rs.getObject("group_id", UUID.class));
                if (group != null) list(group, "sharedOptions").add(option);
            } else {
                var question = questionsById.get(questionId);
                if (question != null) list(question, "options").add(option);
            }
        }, versionId);

        for (var group : groupsById.values()) {
            if ("MULTIPLE_ANSWERS".equals(group.get("typeFormat"))) {
                var groupQuestions = maps(group.get("questions"));
                List<Map<String, Object>> lastOptions = List.of();
                for (var q : groupQuestions) {
                    var qOpts = maps(q.get("options"));
                    if (!qOpts.isEmpty()) {
                        lastOptions = qOpts;
                    } else if (!lastOptions.isEmpty()) {
                        q.put("options", new ArrayList<>(lastOptions));
                    }
                }
            }
        }

        String rawBuilderContent = jdbc.query(
                "select builder_content::text from public.test_versions where id = ?",
                rs -> rs.next() ? rs.getString(1) : null,
                versionId
        );
        if (rawBuilderContent != null && !rawBuilderContent.isBlank()) {
            try {
                Map<String, Object> builderMap = readMap(rawBuilderContent);
                Object rawAudioMode = builderMap.get("audioMode");
                boolean isFullAudio = rawAudioMode != null && "FULL_AUDIO".equalsIgnoreCase(rawAudioMode.toString().trim());
                String fullAudioUrl = builderMap.get("fullAudioUrl") instanceof String s && !s.isBlank() ? s.trim() : null;
                String fullAudioFilename = builderMap.get("fullAudioFilename") instanceof String s && !s.isBlank() ? s.trim() : null;
                Object fullAudioDuration = builderMap.get("fullAudioDurationSeconds");

                List<Map<String, Object>> parts = builderMap.containsKey("parts") ? maps(builderMap.get("parts"))
                        : (builderMap.containsKey("listeningParts") ? maps(builderMap.get("listeningParts")) : List.of());
                var partByNo = new LinkedHashMap<Integer, Map<String, Object>>();
                for (var part : parts) {
                    int pNo = number(part.get("partNo"), 0);
                    if (pNo > 0) {
                        partByNo.put(pNo, part);
                    }
                }
                for (var sec : sections) {
                    int sNo = (int) sec.get("sectionNo");
                    var part = partByNo.get(sNo);
                    // Exam mode uses one continuous recording even when practice uses individual Parts.
                    if (fullAudioUrl != null) sec.put("examAudioUrl", fullAudioUrl);
                    if (isFullAudio && fullAudioUrl != null) {
                        sec.put("audioMode", "FULL_AUDIO");
                        sec.put("audioUrl", fullAudioUrl);
                        if (fullAudioFilename != null) sec.put("audioFilename", fullAudioFilename);
                        if (fullAudioDuration != null) sec.put("audioDurationSeconds", fullAudioDuration);
                    } else if (part != null) {
                        if (part.get("audioUrl") != null) {
                            sec.put("audioMode", "PER_PART");
                            sec.put("audioUrl", part.get("audioUrl"));
                        }
                        if (part.get("audioFilename") != null) sec.put("audioFilename", part.get("audioFilename"));
                        if (part.get("audioDurationSeconds") != null) sec.put("audioDurationSeconds", part.get("audioDurationSeconds"));
                    }
                    ListeningReviewMetadata.apply(sec, part, reviewVisible);
                }
            } catch (Exception ignored) {
            }
        }

        sections.forEach(this::removeInternalId);
        return sections;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> maps(Object value) {
        if (!(value instanceof List<?> list)) return List.of();
        return list.stream()
                .filter(item -> item instanceof Map)
                .map(item -> (Map<String, Object>) item)
                .toList();
    }

    private int number(Object value, int fallback) {
        if (value instanceof Number n) return n.intValue();
        if (value instanceof String s) {
            try { return Integer.parseInt(s.trim()); } catch (NumberFormatException ignored) {}
        }
        return fallback;
    }

    private Map<String, Object> section(java.sql.ResultSet rs) throws java.sql.SQLException {
        var result = new LinkedHashMap<String, Object>();
        result.put("_id", rs.getObject("id", UUID.class));
        result.put("key", rs.getString("section_key"));
        result.put("sectionNo", rs.getInt("section_no"));
        result.put("title", rs.getString("title"));
        result.put("contentHtml", rs.getString("content_html"));
        result.put("questionGroups", new ArrayList<Map<String, Object>>());
        return result;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> list(Map<String, Object> values, String key) {
        return (List<Map<String, Object>>) values.get(key);
    }

    private void removeInternalId(Map<String, Object> section) {
        section.remove("_id");
        for (var group : list(section, "questionGroups")) {
            group.remove("_id");
            for (var question : list(group, "questions")) {
                question.remove("_id");
            }
        }
    }

    private List<StudentReadingAttemptResponse.SavedReadingResponse> savedResponseDtos(List<StoredResponse> responses) {
        return responses.stream().map(response -> new StudentReadingAttemptResponse.SavedReadingResponse(
                response.questionKey(), readMap(response.answer()), response.clientRevision(), response.answeredAt()
        )).toList();
    }

    private List<ReadingAutoGrader.QuestionDefinition> definitions(UUID versionId) {
        var optionCodes = new LinkedHashMap<String, Map<String, String>>();
        jdbc.query("""
                select q.question_key, o.option_key,
                  case when q.type_format = 'MULTIPLE_ANSWERS'
                    then coalesce(nullif(o.option_code, ''), o.content)
                    else o.option_code end option_code
                from public.test_version_questions q
                join public.test_version_question_options o on o.test_version_id = q.test_version_id
                  and o.group_id = q.group_id
                  and (q.type_format = 'MULTIPLE_ANSWERS' or o.question_id = q.id or o.question_id is null)
                where q.test_version_id = ?
                  and (q.type_format = 'MULTIPLE_ANSWERS' or o.option_code is not null)
                """, rs -> {
            optionCodes.computeIfAbsent(rs.getString("question_key"), ignored -> new LinkedHashMap<>())
                    .put(rs.getString("option_key"), rs.getString("option_code"));
        }, versionId);
        return jdbc.query("""
                select question_key, group_id::text group_key, question_no, type_format, correct_answers::text correct_answers,
                  acceptable_answers::text acceptable_answers, explanation, max_score
                from public.test_version_questions where test_version_id = ? order by question_no
                """, (rs, ignored) -> new ReadingAutoGrader.QuestionDefinition(
                rs.getString("question_key"), rs.getString("group_key"), rs.getInt("question_no"), rs.getString("type_format"),
                readStrings(rs.getString("correct_answers")), readStrings(rs.getString("acceptable_answers")),
                rs.getString("explanation"), rs.getBigDecimal("max_score"),
                optionCodes.getOrDefault(rs.getString("question_key"), Map.of())
        ), versionId);
    }

    private Map<String, SolutionDelivery> solutions(UUID versionId) {
        var result = new LinkedHashMap<String, SolutionDelivery>();
        jdbc.query("""
                select question_key, explanation, reasoning_steps::text reasoning_steps,
                  trap_analysis, vocabulary_notes, related_lesson_url, solution_visibility
                from public.test_version_questions
                where test_version_id = ? order by question_no
                """, rs -> {
            var solution = new ReadingAttemptResultResponse.QuestionSolution(
                    rs.getString("explanation"), readStrings(rs.getString("reasoning_steps")),
                    rs.getString("trap_analysis"), rs.getString("vocabulary_notes"),
                    rs.getString("related_lesson_url")
            );
            result.put(rs.getString("question_key"), new SolutionDelivery(
                    hasSolution(solution) ? solution : null,
                    rs.getString("solution_visibility")
            ));
        }, versionId);
        return result;
    }

    private boolean hasSolution(ReadingAttemptResultResponse.QuestionSolution solution) {
        return !solution.reasoningSteps().isEmpty()
                || !blank(solution.explanation())
                || !blank(solution.trapAnalysis())
                || !blank(solution.vocabularyNotes())
                || !blank(solution.relatedLessonUrl());
    }

    /**
     * Query normalized evidence rows for all current versions. The fallback is
     * intentionally restricted to legacy question payloads without the new
     * {@code evidenceSpans} property, so new drafts can explicitly save an
     * empty evidence list without resurrecting an old {@code passageSpan}.
     */
    private Map<String, List<ReadingAttemptResultResponse.EvidenceSpan>> evidenceSpans(UUID versionId) {
        var result = new LinkedHashMap<String, List<ReadingAttemptResultResponse.EvidenceSpan>>();
        jdbc.query("""
                select question.question_key, evidence.id, evidence.start_offset, evidence.end_offset,
                  evidence.quote, evidence.prefix_text, evidence.suffix_text, evidence.paragraph_key,
                  evidence.label, evidence.evidence_mode
                from public.test_version_question_evidence evidence
                join public.test_version_questions question on question.id = evidence.question_id
                  and question.test_version_id = evidence.test_version_id
                where evidence.test_version_id = ?
                order by question.question_no, evidence.evidence_order
                """, rs -> {
            String questionKey = rs.getString("question_key");
            result.computeIfAbsent(questionKey, ignored -> new ArrayList<>()).add(
                    new ReadingAttemptResultResponse.EvidenceSpan(
                            rs.getObject("id", UUID.class), rs.getObject("start_offset", Integer.class),
                            rs.getObject("end_offset", Integer.class), rs.getString("quote"),
                            rs.getString("prefix_text"), rs.getString("suffix_text"),
                            rs.getString("paragraph_key"), rs.getString("label"),
                            ReadingEvidenceMode.valueOf(rs.getString("evidence_mode"))
                    ));
        }, versionId);
        loadLegacyEvidenceSpans(versionId, result);
        return result;
    }

    private ReadingAttemptResultResponse.EvidenceSpan legacyEvidenceSpan(
            List<ReadingAttemptResultResponse.EvidenceSpan> evidence) {
        return evidence.stream()
                .filter(item -> item.mode() != ReadingEvidenceMode.NO_DIRECT_EVIDENCE)
                .findFirst()
                .orElse(null);
    }

    private void loadLegacyEvidenceSpans(UUID versionId,
                                         Map<String, List<ReadingAttemptResultResponse.EvidenceSpan>> target) {
        var values = jdbc.query("select builder_content::text from public.test_versions where id = ?",
                (rs, ignored) -> rs.getString("builder_content"), versionId);
        if (values.isEmpty() || values.getFirst() == null) {
            return;
        }
        collectLegacyEvidence(readMap(values.getFirst()), target);
    }

    @SuppressWarnings("unchecked")
    private void collectLegacyEvidence(Object value,
                                       Map<String, List<ReadingAttemptResultResponse.EvidenceSpan>> target) {
        if (value instanceof Map<?, ?> rawMap) {
            var map = (Map<String, Object>) rawMap;
            Object questionId = map.get("id");
            Object rawSpan = map.get("passageSpan");
            if (questionId != null && !map.containsKey("evidenceSpans") && rawSpan instanceof Map<?, ?> spanMap) {
                var evidence = legacyEvidenceSpan(spanMap);
                if (evidence != null) {
                    target.putIfAbsent(String.valueOf(questionId), List.of(evidence));
                }
            }
            map.values().forEach(child -> collectLegacyEvidence(child, target));
        } else if (value instanceof Collection<?> values) {
            values.forEach(child -> collectLegacyEvidence(child, target));
        }
    }

    private ReadingAttemptResultResponse.EvidenceSpan legacyEvidenceSpan(Map<?, ?> source) {
        Integer start = integer(source.get("start"));
        Integer end = integer(source.get("end"));
        if (start == null || end == null || start < 0 || end <= start) {
            return null;
        }
        return new ReadingAttemptResultResponse.EvidenceSpan(
                uuidOrNull(source.get("id")), start, end, textOrNull(source.get("quote")),
                textOrNull(source.get("prefix")), textOrNull(source.get("suffix")),
                textOrNull(source.get("paragraphKey")), textOrNull(source.get("label")),
                ReadingEvidenceMode.DIRECT_QUOTE
        );
    }

    private Integer integer(Object value) {
        if (value instanceof Number number) return number.intValue();
        try {
            return value == null ? null : Integer.valueOf(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private String textOrNull(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private UUID uuidOrNull(Object value) {
        String text = textOrNull(value);
        if (text == null) {
            return null;
        }
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private List<StoredResponse> storedResponses(UUID attemptId) {
        return jdbc.query("""
                select id, question_key, answer::text answer, is_correct, auto_score, client_revision, answered_at
                from public.test_attempt_responses where attempt_id = ? order by answered_at
                """, (rs, ignored) -> new StoredResponse(
                rs.getObject("id", UUID.class), rs.getString("question_key"), readNode(rs.getString("answer")),
                rs.getObject("is_correct", Boolean.class), rs.getBigDecimal("auto_score"),
                rs.getInt("client_revision"), rs.getObject("answered_at", OffsetDateTime.class)
        ), attemptId);
    }

    private AttemptContext loadAttempt(UUID attemptId, UUID studentId, boolean lock) {
        var values = jdbc.query(attemptSql() + " where attempt.id = ?" + (lock ? " for update of attempt" : ""),
                this::mapAttempt, attemptId);
        if (values.isEmpty()) {
            throw new ResourceNotFoundException("Không tìm thấy lượt làm bài");
        }
        var attempt = values.getFirst();
        if (!attempt.studentId().equals(studentId)) {
            throw new ResourceNotFoundException("Không tìm thấy lượt làm bài");
        }
        assertReadingAssignment(attempt);
        if ("SELF_PRACTICE".equals(attempt.origin()) && "IN_PROGRESS".equals(attempt.status())) {
            practiceAccess.requireAccess(studentId);
        }
        if ("ASSIGNMENT".equals(attempt.origin()) && attempt.courseId() == null) {
            SystemTestAssignmentService.assertAccess(jdbc, attempt.assignmentId(), studentId);
        } else if ("ASSIGNMENT".equals(attempt.origin())
                && !memberships.hasActiveEnrollment(attempt.courseId(), studentId)) {
            throw new BusinessRuleException("Bạn không có ghi danh đang hoạt động trong khóa học này");
        }
        return attempt;
    }

    private AttemptContext loadAttemptForCourse(UUID attemptId, UUID courseId) {
        var values = jdbc.query(attemptSql() + " where attempt.id = ? and assignment.course_id = ?",
                this::mapAttempt, attemptId, courseId);
        if (values.isEmpty()) {
            throw new ResourceNotFoundException("Không tìm thấy lượt làm bài trong khóa học");
        }
        var attempt = values.getFirst();
        assertReadingAssignment(attempt);
        return attempt;
    }

    private AssignmentContext loadAssignment(UUID assignmentId, boolean lock) {
        var values = jdbc.query(assignmentSql() + " where assignment.id = ?" + (lock ? " for update of assignment" : ""),
                this::mapAssignment, assignmentId);
        if (values.isEmpty()) {
            throw new ResourceNotFoundException("Không tìm thấy bài kiểm tra được giao");
        }
        return values.getFirst();
    }

    private String assignmentSql() {
        return """
                select assignment.id assignment_id, assignment.test_version_id, assignment.course_id,
                  assignment.session_id,
                  assignment.opens_at, assignment.closes_at, assignment.max_attempts, case when assignment.audience='SYSTEM' then 'EXAM' else assignment.mode end mode,
                  assignment.duration_seconds, assignment.show_result_after_submit, assignment.archived_at,
                  version.title, version.description, version.duration_minutes, version.primary_skill
                from public.test_assignments assignment
                join public.test_versions version on version.id = assignment.test_version_id
                """;
    }

    private String attemptSql() {
        return """
                select attempt.id attempt_id, attempt.test_assignment_id, attempt.test_version_id, attempt.student_id,
                  attempt.attempt_origin,
                  attempt.status, attempt.started_at, attempt.submitted_at, attempt.expires_at,
                  attempt.paused_remaining_seconds,
                  attempt.auto_score, attempt.final_score, assignment.course_id,
                  activity.id class_activity_id,
                  assignment.opens_at, assignment.closes_at,
                  coalesce(assignment.max_attempts, 32767) max_attempts,
                  case when assignment.audience='SYSTEM' then 'EXAM' else coalesce(assignment.mode::text, attempt.metadata->>'timerMode', 'PRACTICE') end mode,
                  coalesce(assignment.duration_seconds, (attempt.metadata->>'adaptiveDurationSeconds')::integer, (attempt.metadata->>'listeningDurationSeconds')::integer, (attempt.metadata->>'practiceDurationSeconds')::integer) duration_seconds,
                  coalesce(assignment.show_result_after_submit, true) show_result_after_submit,
                  assignment.archived_at,
                  version.title, version.description, version.duration_minutes, version.primary_skill
                from public.test_attempts attempt
                left join public.test_assignments assignment on assignment.id = attempt.test_assignment_id
                left join public.course_activities activity on activity.test_assignment_id = assignment.id
                join public.test_versions version on version.id = attempt.test_version_id
                """;
    }

    private AssignmentContext mapAssignment(java.sql.ResultSet rs, int ignored) throws java.sql.SQLException {
        var assignment = new AssignmentContext(
                rs.getObject("assignment_id", UUID.class), rs.getObject("test_version_id", UUID.class),
                rs.getObject("course_id", UUID.class), rs.getObject("opens_at", OffsetDateTime.class),
                rs.getObject("closes_at", OffsetDateTime.class), rs.getShort("max_attempts"),
                rs.getString("mode"), rs.getObject("duration_seconds", Integer.class),
                rs.getBoolean("show_result_after_submit"), rs.getObject("archived_at", OffsetDateTime.class),
                rs.getString("title"), rs.getString("description"), rs.getInt("duration_minutes"),
                rs.getString("primary_skill")
        );
        assertReadingAssignment(assignment);
        return assignment;
    }

    private AttemptContext mapAttempt(java.sql.ResultSet rs, int ignored) throws java.sql.SQLException {
        var context = new AttemptContext(
                rs.getObject("attempt_id", UUID.class), rs.getObject("test_assignment_id", UUID.class),
                rs.getObject("test_version_id", UUID.class), rs.getObject("student_id", UUID.class),
                rs.getString("attempt_origin"), rs.getString("status"),
                rs.getObject("started_at", OffsetDateTime.class),
                rs.getObject("submitted_at", OffsetDateTime.class), rs.getObject("expires_at", OffsetDateTime.class),
                rs.getObject("paused_remaining_seconds", Long.class),
                rs.getBigDecimal("auto_score"), rs.getBigDecimal("final_score"),
                rs.getObject("course_id", UUID.class), rs.getObject("class_activity_id", UUID.class),
                rs.getObject("opens_at", OffsetDateTime.class),
                rs.getObject("closes_at", OffsetDateTime.class), rs.getShort("max_attempts"), rs.getString("mode"),
                rs.getObject("duration_seconds", Integer.class), rs.getBoolean("show_result_after_submit"),
                rs.getObject("archived_at", OffsetDateTime.class), rs.getString("title"),
                rs.getString("description"), rs.getInt("duration_minutes"), rs.getString("primary_skill")
        );
        assertReadingAssignment(context);
        return context;
    }

    private void assertStudentMayAccess(AssignmentContext assignment, UUID studentId) {
        assertReadingAssignment(assignment);
        if (assignment.archivedAt() != null) {
            throw new ResourceNotFoundException("Bài kiểm tra không còn khả dụng");
        }
        if (assignment.courseId() == null) {
            SystemTestAssignmentService.assertAccess(jdbc, assignment.id(), studentId);
        } else if (!memberships.hasActiveEnrollment(assignment.courseId(), studentId)) {
            throw new BusinessRuleException("Bạn không có ghi danh đang hoạt động trong khóa học này");
        }
    }

    private void assertReadingAssignment(AssignmentContextView assignment) {
        if (!"READING".equals(assignment.skill()) && !"LISTENING".equals(assignment.skill())) {
            throw new BusinessRuleException("Lượt làm này không phải đề Reading hoặc Listening");
        }
    }

    private void assertInProgress(AttemptContext attempt) {
        if (!"IN_PROGRESS".equals(attempt.status())) {
            throw new ConflictException("Bài làm này không còn ở trạng thái đang làm");
        }
    }

    private void assertWithinAssignmentWindow(AssignmentContext assignment, OffsetDateTime now) {
        if (assignment.opensAt() != null && now.isBefore(assignment.opensAt())) {
            throw new BusinessRuleException("Bài kiểm tra chưa đến thời gian mở");
        }
        if (assignment.closesAt() != null && !now.isBefore(assignment.closesAt())) {
            throw new BusinessRuleException("Bài kiểm tra đã đóng");
        }
    }

    private OffsetDateTime expiresAt(AssignmentContext assignment, OffsetDateTime startedAt) {
        long duration = assignment.durationSeconds() == null
                ? Math.max(1, assignment.durationMinutes()) * 60L
                : assignment.durationSeconds();
        var expiresAt = startedAt.plusSeconds(duration);
        if (assignment.closesAt() != null && assignment.closesAt().isBefore(expiresAt)) {
            return assignment.closesAt();
        }
        return expiresAt;
    }

    private long remainingSeconds(OffsetDateTime expiresAt) {
        if (expiresAt == null) {
            return 0;
        }
        return Math.max(0, expiresAt.toEpochSecond() - now().toEpochSecond());
    }

    private long pauseBudgetSeconds(AttemptContext attempt) {
        long remaining = remainingSeconds(attempt.expiresAt());
        return Math.min(fullDurationSeconds(attempt), remaining);
    }

    private long fullDurationSeconds(AttemptContext attempt) {
        return attempt.durationSeconds() != null && attempt.durationSeconds() > 0
                ? attempt.durationSeconds() : Math.max(1, attempt.durationMinutes()) * 60L;
    }

    private Long pausedRemainingSeconds(AttemptContext attempt) {
        return attempt.pausedRemainingSeconds();
    }

    private long effectiveRemainingSeconds(AttemptContext attempt) {
        var paused = pausedRemainingSeconds(attempt);
        long remaining = paused == null ? remainingSeconds(attempt.expiresAt()) : paused;
        if (paused == null && !"IN_PROGRESS".equals(attempt.status()) && attempt.submittedAt() != null) {
            var expiresAt = attempt.expiresAt();
            remaining = expiresAt == null ? 0
                    : Math.max(0, expiresAt.toEpochSecond() - attempt.submittedAt().toEpochSecond());
        }
        return Math.min(fullDurationSeconds(attempt), remaining);
    }

    private boolean isExpired(AttemptContext attempt) {
        var expiresAt = attempt.expiresAt();
        return pausedRemainingSeconds(attempt) == null && expiresAt != null && !now().isBefore(expiresAt);
    }

    private OffsetDateTime now() {
        return jdbc.queryForObject("select clock_timestamp()", OffsetDateTime.class);
    }

    private JsonNode readNode(String value) {
        try {
            return objectMapper.readTree(value);
        } catch (JsonProcessingException exception) {
            throw new BusinessRuleException("Không thể đọc đáp án đã lưu");
        }
    }

    private Map<String, Object> readMap(JsonNode value) {
        try {
            return objectMapper.convertValue(value, new TypeReference<>() {});
        } catch (IllegalArgumentException exception) {
            return Map.of();
        }
    }

    private Map<String, Object> readMap(String value) {
        return readMap(readNode(value));
    }

    private List<String> readStrings(String value) {
        try {
            return objectMapper.readValue(value, new TypeReference<>() {});
        } catch (JsonProcessingException exception) {
            throw new BusinessRuleException("Không thể đọc đáp án chuẩn hóa của đề");
        }
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new BusinessRuleException("Không thể lưu dữ liệu JSON");
        }
    }

    private record AssignmentContext(
            UUID id,
            UUID testVersionId,
            UUID courseId,
            OffsetDateTime opensAt,
            OffsetDateTime closesAt,
            short maxAttempts,
            String mode,
            Integer durationSeconds,
            boolean showResultAfterSubmit,
            OffsetDateTime archivedAt,
            String title,
            String description,
            int durationMinutes,
            String skill
    ) implements AssignmentContextView {
    }

    private record AttemptContext(
            UUID id,
            UUID assignmentId,
            UUID testVersionId,
            UUID studentId,
            String origin,
            String status,
            OffsetDateTime startedAt,
            OffsetDateTime submittedAt,
            OffsetDateTime expiresAt,
            Long pausedRemainingSeconds,
            BigDecimal autoScore,
            BigDecimal finalScore,
            UUID courseId,
            UUID classActivityId,
            OffsetDateTime opensAt,
            OffsetDateTime closesAt,
            short maxAttempts,
            String mode,
            Integer durationSeconds,
            boolean showResultAfterSubmit,
            OffsetDateTime archivedAt,
            String title,
            String description,
            int durationMinutes,
            String skill
    ) implements AssignmentContextView {
    }

    private record SelfPracticeVersion(
            UUID id,
            String title,
            String description,
            int durationMinutes,
            String skill,
            String builderContent
    ) {
    }

    private interface AssignmentContextView {
        UUID courseId();
        OffsetDateTime archivedAt();
        String skill();
    }

    private record StoredResponse(
            UUID id,
            String questionKey,
            JsonNode answer,
            Boolean correct,
            BigDecimal autoScore,
            int clientRevision,
            OffsetDateTime answeredAt
    ) {
    }

    private record SolutionDelivery(
            ReadingAttemptResultResponse.QuestionSolution solution,
            String visibility
    ) {
        boolean visibleToStudent() {
            return !"TEACHER_ONLY".equals(visibility);
        }
    }
}
