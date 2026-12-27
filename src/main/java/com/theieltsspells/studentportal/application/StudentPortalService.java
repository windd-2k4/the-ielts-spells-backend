package com.theieltsspells.studentportal.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.aimentor.StudentStreakService;
import com.theieltsspells.shared.application.BusinessRuleException;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import com.theieltsspells.studentportal.application.dto.StudentCourseResponse;
import com.theieltsspells.studentportal.application.dto.StudentCourseSessionResponse;
import com.theieltsspells.studentportal.application.dto.StudentExamPlanResponse;
import com.theieltsspells.studentportal.application.dto.StudentPortalOverviewResponse;
import com.theieltsspells.studentportal.application.dto.StudentPortfolioResponse;
import com.theieltsspells.studentportal.application.dto.StudentPreferencesResponse;
import com.theieltsspells.studentportal.application.dto.StudentTargetBandResponse;
import com.theieltsspells.studentportal.application.dto.UpdateStudentPreferencesRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StudentPortalService {

    private static final ZoneId BUSINESS_TIME_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    @Transactional
    public void recordVisit(UUID studentId) {
        jdbc.update("""
                insert into public.student_portal_visits(student_id)
                select student.user_id from public.student_profiles student
                join public.profiles profile on profile.id = student.user_id and profile.is_active
                where student.user_id = ?
                on conflict (student_id) do update set last_seen_at = excluded.last_seen_at
                where student_portal_visits.last_seen_at < excluded.last_seen_at - interval '1 minute'
                """, studentId);
    }

    public StudentPortalOverviewResponse overview(UUID studentId) {
        try {
            String payload = jdbc.queryForObject(overviewSql(), String.class, studentId);
            return objectMapper.readValue(payload, StudentPortalOverviewResponse.class);
        } catch (EmptyResultDataAccessException exception) {
            throw new ResourceNotFoundException("Không tìm thấy hồ sơ học viên đang hoạt động");
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Không thể đọc dữ liệu tổng quan học viên", exception);
        }
    }

    public StudentPreferencesResponse preferences(UUID studentId) {
        return jdbc.query("""
                select coalesce(preferences.headline, '') headline,
                  coalesce(preferences.biography, '') biography,
                  coalesce(preferences.language, 'vi') language,
                  coalesce(preferences.show_profile_to_class, true) show_profile_to_class,
                  coalesce(preferences.show_leaderboard_score, true) show_leaderboard_score,
                  coalesce(preferences.allow_teacher_feedback_share, true) allow_teacher_feedback_share,
                  coalesce(preferences.default_practice_skill, 'READING') default_practice_skill,
                  coalesce(preferences.exam_font_size, 'md') exam_font_size,
                  coalesce(preferences.auto_save_answers, true) auto_save_answers,
                  coalesce(preferences.countdown_warning, true) countdown_warning,
                  coalesce(preferences.focus_mode, false) focus_mode
                from public.student_profiles student
                left join public.student_portal_preferences preferences
                  on preferences.student_id = student.user_id
                where student.user_id = ?
                """, (rs, row) -> new StudentPreferencesResponse(
                rs.getString("headline"),
                rs.getString("biography"),
                rs.getString("language"),
                rs.getBoolean("show_profile_to_class"),
                rs.getBoolean("show_leaderboard_score"),
                rs.getBoolean("allow_teacher_feedback_share"),
                rs.getString("default_practice_skill"),
                rs.getString("exam_font_size"),
                rs.getBoolean("auto_save_answers"),
                rs.getBoolean("countdown_warning"),
                rs.getBoolean("focus_mode")
        ), studentId).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy học viên"));
    }

    @Transactional
    public StudentPreferencesResponse updatePreferences(UUID studentId, UpdateStudentPreferencesRequest request) {
        preferences(studentId);
        var saved = new StudentPreferencesResponse(
                request.headline() == null ? "" : request.headline().trim(),
                request.biography() == null ? "" : request.biography().trim(),
                request.language(),
                request.showProfileToClass(),
                request.showLeaderboardScore(),
                request.allowTeacherFeedbackShare(),
                request.defaultPracticeSkill(),
                request.examFontSize(),
                request.autoSaveAnswers(),
                request.countdownWarning(),
                request.focusMode()
        );
        jdbc.update("""
                insert into public.student_portal_preferences(
                  student_id, headline, biography, language, show_profile_to_class,
                  show_leaderboard_score, allow_teacher_feedback_share, default_practice_skill,
                  exam_font_size, auto_save_answers, countdown_warning, focus_mode, updated_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now())
                on conflict (student_id) do update set
                  headline = excluded.headline,
                  biography = excluded.biography,
                  language = excluded.language,
                  show_profile_to_class = excluded.show_profile_to_class,
                  show_leaderboard_score = excluded.show_leaderboard_score,
                  allow_teacher_feedback_share = excluded.allow_teacher_feedback_share,
                  default_practice_skill = excluded.default_practice_skill,
                  exam_font_size = excluded.exam_font_size,
                  auto_save_answers = excluded.auto_save_answers,
                  countdown_warning = excluded.countdown_warning,
                  focus_mode = excluded.focus_mode,
                  updated_at = now()
                """, studentId, saved.headline(), saved.biography(), saved.language(),
                saved.showProfileToClass(), saved.showLeaderboardScore(), saved.allowTeacherFeedbackShare(),
                saved.defaultPracticeSkill(), saved.examFontSize(), saved.autoSaveAnswers(),
                saved.countdownWarning(), saved.focusMode());
        return saved;
    }

    public List<StudentPortalOverviewResponse.DailyActivity> activity(UUID studentId, YearMonth month) {
        LocalDate monthStart = month.atDay(1);
        LocalDate nextMonthStart = month.plusMonths(1).atDay(1);
        return jdbc.query("""
                select (attempt.submitted_at at time zone 'Asia/Ho_Chi_Minh')::date activity_date,
                  count(*) filter (where version.primary_skill = 'READING')::integer reading,
                  count(*) filter (where version.primary_skill = 'LISTENING')::integer listening,
                  count(*) filter (where version.primary_skill = 'WRITING')::integer writing,
                  count(*) filter (where version.primary_skill = 'SPEAKING')::integer speaking,
                  count(*)::integer total_attempts,
                  coalesce(sum(least(
                    greatest(0, extract(epoch from (attempt.submitted_at - attempt.started_at))),
                    version.duration_minutes * 60
                  )), 0)::bigint duration_seconds
                from public.test_attempts attempt
                join public.test_versions version on version.id = attempt.test_version_id
                where attempt.student_id = ?
                  and attempt.submitted_at is not null
                  and (attempt.submitted_at at time zone 'Asia/Ho_Chi_Minh')::date >= ?
                  and (attempt.submitted_at at time zone 'Asia/Ho_Chi_Minh')::date < ?
                group by (attempt.submitted_at at time zone 'Asia/Ho_Chi_Minh')::date
                order by activity_date
                """, (rs, ignored) -> new StudentPortalOverviewResponse.DailyActivity(
                rs.getObject("activity_date", LocalDate.class),
                rs.getInt("reading"),
                rs.getInt("listening"),
                rs.getInt("writing"),
                rs.getInt("speaking"),
                rs.getInt("total_attempts"),
                rs.getLong("duration_seconds")
        ), studentId, monthStart, nextMonthStart);
    }

    /** Additive Mobile activity/XP logging endpoint; leaves Web test_attempts & GET /activity untouched. */
    @Transactional
    public Map<String, Object> recordMobileActivity(UUID studentId, Map<String, Object> payload) {
        String activityType = payload != null && payload.get("gameType") != null
                ? payload.get("gameType").toString().trim()
                : "MINI_GAME";
        if (activityType.isBlank()) activityType = "MINI_GAME";
        int score = payload != null && payload.get("score") instanceof Number n ? Math.max(0, n.intValue()) : 0;
        int maxCombo = payload != null && payload.get("maxCombo") instanceof Number n ? Math.max(0, n.intValue()) : 0;
        int durationSeconds = payload != null && payload.get("timeSpentSeconds") instanceof Number n
                ? Math.max(0, n.intValue())
                : 0;
        int xpEarned = payload != null && payload.get("xpEarned") instanceof Number n
                ? Math.max(0, Math.min(200, n.intValue()))
                : Math.max(10, 25 + (maxCombo * 2));

        String metaJson = "{}";
        try {
            if (payload != null) {
                metaJson = objectMapper.writeValueAsString(payload);
            }
        } catch (JsonProcessingException ignored) {}

        LocalDate today = LocalDate.now(BUSINESS_TIME_ZONE);
        LocalDate yesterday = today.minusDays(1);
        jdbc.update("""
                insert into public.student_wallets (student_id, gems)
                values (?, 30)
                on conflict (student_id) do nothing
                """, studentId);
        StudentStreakService.syncWithFreezeShields(jdbc, studentId, BUSINESS_TIME_ZONE);

        jdbc.update("""
                insert into public.student_mobile_activities
                  (student_id, activity_type, score, max_combo, duration_seconds, xp_earned, metadata)
                values (?, ?, ?, ?, ?, ?, ?::jsonb)
                """, studentId, activityType, score, maxCombo, durationSeconds, xpEarned, metaJson);

        jdbc.update("""
                update public.student_wallets
                set total_xp = greatest(0, total_xp + ?),
                    streak_days = case
                      when last_active_date = ? then streak_days
                      when last_active_date = ? then streak_days + 1
                      else 1
                    end,
                    longest_streak = greatest(
                      longest_streak,
                      case
                        when last_active_date = ? then streak_days
                        when last_active_date = ? then streak_days + 1
                        else 1
                      end
                    ),
                    last_active_date = ?,
                    updated_at = now()
                where student_id = ?
                """, xpEarned, today, yesterday, today, yesterday, today, studentId);

        return Map.of(
                "recorded", true,
                "activityType", activityType,
                "xpEarned", xpEarned,
                "isStreakUpdated", true
        );
    }

    public List<StudentCourseResponse> courses(UUID studentId) {
        return jdbc.query("""
                select course.id, course.code, course.name, course.description, course.level,
                  course.skill_pair::text skill_pair, course.target_band, course.total_sessions,
                  course.tuition_amount, course.capacity, course.starts_on, course.ends_on,
                  course.status::text course_status,
                  case when exists (
                    select 1 from public.enrollments enrollment
                    where enrollment.course_id = course.id and enrollment.student_id = ?
                      and enrollment.status <> 'WITHDRAWN'
                  ) then course.default_zoom_url else null end default_zoom_url,
                  course.cover_image_url, course.cover_image_alt_text
                from public.courses course
                where course.is_public = true and course.is_active = true
                order by course.starts_on, course.code
                """, (rs, ignored) -> new StudentCourseResponse(
                rs.getObject("id", UUID.class),
                rs.getString("code"),
                rs.getString("name"),
                rs.getString("description"),
                rs.getString("level"),
                rs.getString("skill_pair"),
                rs.getBigDecimal("target_band"),
                rs.getObject("total_sessions", Short.class),
                rs.getBigDecimal("tuition_amount"),
                rs.getObject("capacity", Short.class),
                rs.getObject("starts_on", LocalDate.class),
                rs.getObject("ends_on", LocalDate.class),
                rs.getString("course_status"),
                rs.getString("default_zoom_url"),
                rs.getString("cover_image_url"),
                rs.getString("cover_image_alt_text")
        ), studentId);
    }

    public List<StudentCourseSessionResponse> courseSessions(UUID studentId, UUID courseId) {
        Boolean enrolled = jdbc.queryForObject("""
                select exists (
                  select 1 from public.enrollments
                  where student_id = ? and course_id = ? and status <> 'WITHDRAWN'
                )
                """, Boolean.class, studentId, courseId);
        if (!Boolean.TRUE.equals(enrolled)) {
            throw new ResourceNotFoundException("Không tìm thấy khóa học trong danh sách ghi danh");
        }

        return jdbc.query("""
                select session.id, session.course_id, session.session_no, session.title,
                  session.starts_at, session.ends_at, session.status::text session_status,
                  session.phase_name, coalesce(session.zoom_url, course.default_zoom_url) zoom_url,
                  coalesce(session_teacher.full_name, primary_teacher.full_name) teacher_name
                from public.course_sessions session
                join public.courses course on course.id = session.course_id
                left join public.profiles session_teacher on session_teacher.id = session.teacher_id
                left join public.course_teachers primary_assignment
                  on primary_assignment.course_id = course.id and primary_assignment.is_primary = true
                left join public.profiles primary_teacher on primary_teacher.id = primary_assignment.teacher_id
                where session.course_id = ?
                order by session.session_no
                """, (rs, ignored) -> new StudentCourseSessionResponse(
                rs.getObject("id", UUID.class),
                rs.getObject("course_id", UUID.class),
                rs.getObject("session_no", Short.class),
                rs.getString("title"),
                rs.getObject("starts_at", OffsetDateTime.class),
                rs.getObject("ends_at", OffsetDateTime.class),
                rs.getString("zoom_url"),
                rs.getString("session_status"),
                rs.getString("phase_name"),
                rs.getString("teacher_name")
        ), courseId);
    }

    public StudentPortfolioResponse portfolio(UUID studentId, UUID courseId) {
        Boolean enrolled = jdbc.queryForObject("""
                select exists (
                  select 1 from public.enrollments
                  where student_id = ? and course_id = ? and status in ('ACTIVE', 'PAUSED', 'COMPLETED')
                )
                """, Boolean.class, studentId, courseId);
        if (!Boolean.TRUE.equals(enrolled)) {
            throw new ResourceNotFoundException("Không tìm thấy quyền truy cập portfolio của khóa học");
        }
        var course = jdbc.query("""
                select id, code, name, skill_pair::text skill_pair
                from public.courses
                where id = ?
                """, (rs, ignored) -> new PortfolioCourse(
                rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name"),
                rs.getString("skill_pair")), courseId);
        if (course.isEmpty()) throw new ResourceNotFoundException("Không tìm thấy khóa học");

        var rows = jdbc.query("""
                select assignment.id assignment_id, activity.id class_activity_id,
                  submission.id submission_id, attempt.id attempt_id, submission.attempt_no,
                  session.session_no, coalesce(session.title, 'Session ' || session.session_no) session_title,
                  assignment.title assignment_title, learning_activity.skill::text skill,
                  submission.status::text submission_status, attempt.status::text attempt_status,
                  attempt.review_status::text review_status, submission.submitted_at,
                  submission.score, assignment.max_score, submission.is_late late,
                  case
                    when submission.extension_due_at is null then student_extension.extension_due_at
                    when student_extension.extension_due_at is null then submission.extension_due_at
                    when submission.extension_due_at > student_extension.extension_due_at then submission.extension_due_at
                    else student_extension.extension_due_at
                  end extension_due_at,
                  attempt.reflection,
                  review.id review_id, review.feedback, review.reviewed_at,
                  coalesce(review.reflection_due_at, assignment.reflection_due_at) reflection_due_at,
                  exists (select 1 from public.submission_files audio
                          where audio.submission_id = submission.id
                            and lower(audio.mime_type) like 'audio/%') audio_submitted
                from public.course_activities activity
                join public.assignments assignment on assignment.id = activity.assignment_id
                join public.course_sessions session on session.id = activity.session_id
                join public.learning_activities learning_activity on learning_activity.id = activity.activity_id
                join public.submissions submission on submission.assignment_id = assignment.id
                  and submission.student_id = ?
                join public.student_activity_attempts attempt on attempt.submission_id = submission.id
                left join public.assignment_student_extensions student_extension
                  on student_extension.assignment_id = assignment.id and student_extension.student_id = submission.student_id
                left join lateral (
                  select teacher_review.id, teacher_review.feedback, teacher_review.reviewed_at,
                    teacher_review.reflection_due_at
                  from public.teacher_activity_reviews teacher_review
                  where teacher_review.attempt_id = attempt.id
                  order by teacher_review.reviewed_at desc nulls last
                  limit 1
                ) review on true
                where activity.course_id = ?
                  and activity.is_published = true
                  and assignment.status = 'PUBLISHED'
                order by coalesce(submission.submitted_at, submission.updated_at, submission.created_at) desc,
                  submission.attempt_no desc
                """, (rs, ignored) -> new PortfolioEntryRow(
                rs.getObject("assignment_id", UUID.class),
                rs.getObject("class_activity_id", UUID.class),
                rs.getObject("submission_id", UUID.class),
                rs.getObject("attempt_id", UUID.class),
                rs.getShort("attempt_no"),
                rs.getInt("session_no"),
                rs.getString("session_title"),
                rs.getString("assignment_title"),
                upper(rs.getString("skill")),
                upper(rs.getString("submission_status")),
                upper(rs.getString("attempt_status")),
                upper(rs.getString("review_status")),
                rs.getObject("submitted_at", OffsetDateTime.class),
                rs.getBigDecimal("score"),
                rs.getBigDecimal("max_score"),
                rs.getBoolean("late"),
                rs.getObject("extension_due_at", OffsetDateTime.class),
                rs.getObject("reflection", String.class),
                rs.getObject("review_id", UUID.class),
                rs.getString("feedback"),
                rs.getObject("reviewed_at", OffsetDateTime.class),
                rs.getObject("reflection_due_at", OffsetDateTime.class),
                rs.getBoolean("audio_submitted")
        ), studentId, courseId);

        var timeline = rows.stream().map(row -> new StudentPortfolioResponse.TimelineEntry(
                row.assignmentId(), row.classActivityId(), row.submissionId(), row.attemptId(), row.attemptNo(),
                row.sessionNo(), row.sessionTitle(), row.assignmentTitle(), row.skill(), row.submissionStatus(),
                row.attemptStatus(), row.reviewStatus(), row.submittedAt(), row.score(), row.maxScore(), row.late(),
                row.extensionDueAt(), row.feedback(), row.reviewedAt(), row.reflection(), row.reflectionDueAt(),
                row.audioSubmitted(), rubric(row.reviewId()), annotations(row.reviewId())
        )).toList();

        var criterionRows = jdbc.query("""
                select learning_activity.skill::text skill, criterion.criterion, criterion.score,
                  review.reviewed_at
                from public.course_activities activity
                join public.assignments assignment on assignment.id = activity.assignment_id
                join public.learning_activities learning_activity on learning_activity.id = activity.activity_id
                join public.submissions submission on submission.assignment_id = assignment.id
                  and submission.student_id = ?
                join public.student_activity_attempts attempt on attempt.submission_id = submission.id
                join public.teacher_activity_reviews review on review.attempt_id = attempt.id
                join public.teacher_review_criteria criterion on criterion.review_id = review.id
                where activity.course_id = ? and activity.is_published = true
                  and criterion.score is not null
                order by learning_activity.skill, criterion.criterion, review.reviewed_at nulls first
                """, (rs, ignored) -> new CriterionRow(
                upper(rs.getString("skill")), rs.getString("criterion"),
                rs.getBigDecimal("score"), rs.getObject("reviewed_at", OffsetDateTime.class)
        ), studentId, courseId);
        var progress = new LinkedHashMap<String, CriterionAccumulator>();
        criterionRows.forEach(row -> progress.computeIfAbsent(row.skill() + ":" + row.criterion(), ignored ->
                new CriterionAccumulator(row.skill(), row.criterion())).add(row.score()));
        var criterionProgress = progress.values().stream()
                .map(item -> item.response(rubricLabel(item.criterion)))
                .toList();

        var latestByAssignment = new LinkedHashMap<UUID, StudentPortfolioResponse.TimelineEntry>();
        timeline.forEach(item -> latestByAssignment.putIfAbsent(item.assignmentId(), item));
        int totalAssignments = jdbc.queryForObject("""
                select count(*) from public.course_activities activity
                join public.assignments assignment on assignment.id = activity.assignment_id
                where activity.course_id = ? and activity.is_published = true and assignment.status = 'PUBLISHED'
                """, Integer.class, courseId);
        int completedAssignments = (int) latestByAssignment.values().stream()
                .filter(item -> "COMPLETED".equals(item.attemptStatus()) || "VERIFIED".equals(item.reviewStatus()))
                .count();
        int gradedSubmissions = (int) timeline.stream().filter(item -> item.reviewedAt() != null).count();
        int revisionRequests = (int) timeline.stream().filter(item ->
                "REVISION_REQUESTED".equals(item.reviewStatus()) || "REJECTED".equals(item.reviewStatus())).count();
        int reflections = (int) timeline.stream().filter(item -> item.reflection() != null && !item.reflection().isBlank()).count();
        return new StudentPortfolioResponse(
                course.getFirst().id(), course.getFirst().code(), course.getFirst().name(), course.getFirst().skillPair(),
                OffsetDateTime.now(),
                new StudentPortfolioResponse.Summary(totalAssignments, completedAssignments, timeline.size(),
                        gradedSubmissions, revisionRequests, reflections),
                criterionProgress, timeline);
    }

    private List<StudentPortfolioResponse.Criterion> rubric(UUID reviewId) {
        if (reviewId == null) return List.of();
        return jdbc.query("""
                select criterion, score, feedback, sort_order
                from public.teacher_review_criteria
                where review_id = ?
                order by sort_order, criterion
                """, (rs, ignored) -> new StudentPortfolioResponse.Criterion(
                rs.getString("criterion"), rubricLabel(rs.getString("criterion")),
                rs.getBigDecimal("score"), rs.getString("feedback"), rs.getInt("sort_order")), reviewId);
    }

    private List<StudentPortfolioResponse.Annotation> annotations(UUID reviewId) {
        if (reviewId == null) return List.of();
        return jdbc.query("""
                select id, start_offset, end_offset, quoted_text, comment, suggestion, sort_order
                from public.teacher_review_annotations
                where review_id = ?
                order by sort_order, start_offset
                """, (rs, ignored) -> new StudentPortfolioResponse.Annotation(
                rs.getObject("id", UUID.class), rs.getInt("start_offset"), rs.getInt("end_offset"),
                rs.getString("quoted_text"), rs.getString("comment"), rs.getString("suggestion"),
                rs.getInt("sort_order")), reviewId);
    }

    private String rubricLabel(String criterion) {
        return switch (criterion == null ? "" : criterion.toUpperCase()) {
            case "TASK_ACHIEVEMENT" -> "Task Achievement";
            case "TASK_RESPONSE" -> "Task Achievement / Response";
            case "COHERENCE_COHESION" -> "Coherence & Cohesion";
            case "LEXICAL_RESOURCE" -> "Lexical Resource";
            case "GRAMMATICAL_RANGE_ACCURACY" -> "Grammatical Range & Accuracy";
            case "FLUENCY_COHERENCE" -> "Fluency & Coherence";
            case "PRONUNCIATION" -> "Pronunciation";
            default -> criterion;
        };
    }

    private String upper(String value) {
        return value == null ? null : value.toUpperCase();
    }

    private String overviewSql() {
        return """
                with params as (
                  select cast(? as uuid) student_id
                ), portal_profile as (
                  select profile.id, student.student_code, profile.full_name, profile.email,
                    profile.phone, profile.avatar_path, student.current_band, student.target_band,
                    student.target_listening_band, student.target_reading_band,
                    student.target_writing_band, student.target_speaking_band,
                    student.joined_at, student.planned_exam_date, student.exam_plan_status,
                    student.learning_setup_completed_at
                  from public.student_profiles student
                  join public.profiles profile on profile.id = student.user_id
                  join params on params.student_id = student.user_id
                  where profile.is_active = true
                ), enrollment_items as (
                  select enrollment.id enrollment_id, enrollment.status::text enrollment_status,
                    course.id course_id, course.code course_code, course.name course_name,
                    course.description, course.level, course.skill_pair::text skill_pair,
                    course.target_band, course.starts_on, course.ends_on,
                    enrollment.planned_exam_month, enrollment.actual_exam_date,
                    enrollment.exam_registration_status,
                    course.cover_image_url, course.cover_image_alt_text,
                    count(session.id) filter (where session.status = 'COMPLETED') completed_sessions,
                    course.total_sessions,
                    (select teacher_profile.full_name
                       from public.course_teachers teacher
                       join public.profiles teacher_profile on teacher_profile.id = teacher.teacher_id
                      where teacher.course_id = course.id and teacher.is_primary = true
                      limit 1) primary_teacher_name,
                    min(session.starts_at) filter (
                      where session.status = 'SCHEDULED' and session.starts_at >= now()
                    ) next_session_at
                  from public.enrollments enrollment
                  join params on params.student_id = enrollment.student_id
                  join public.courses course on course.id = enrollment.course_id
                  left join public.course_sessions session on session.course_id = course.id
                  where enrollment.status <> 'WITHDRAWN'
                  group by enrollment.id, enrollment.status, course.id,
                    enrollment.planned_exam_month, enrollment.actual_exam_date,
                    enrollment.exam_registration_status,
                    course.cover_image_url, course.cover_image_alt_text
                ), upcoming_session_items as (
                  select session.id session_id, course.id course_id, course.code course_code,
                    course.name course_name, session.session_no, session.title, session.phase_name,
                    session.starts_at, session.ends_at, session.status::text session_status,
                    coalesce(session_teacher.full_name, primary_teacher.full_name) teacher_name,
                    coalesce(session.zoom_url, course.default_zoom_url) zoom_url
                  from public.course_sessions session
                  join public.courses course on course.id = session.course_id
                  join public.enrollments enrollment on enrollment.course_id = course.id
                  join params on params.student_id = enrollment.student_id
                  left join public.profiles session_teacher on session_teacher.id = session.teacher_id
                  left join public.course_teachers primary_assignment
                    on primary_assignment.course_id = course.id and primary_assignment.is_primary = true
                  left join public.profiles primary_teacher on primary_teacher.id = primary_assignment.teacher_id
                  where enrollment.status = 'ACTIVE'
                    and session.status = 'SCHEDULED' and session.ends_at >= now()
                  order by session.starts_at
                  limit 8
                ), recent_attempt_items as (
                  select attempt.id attempt_id, assignment.id assignment_id, version.title,
                    version.primary_skill::text skill, attempt.status::text attempt_status,
                    attempt.started_at, attempt.submitted_at,
                    coalesce(attempt.final_score, attempt.auto_score) score,
                    coalesce(sum(question.max_score), 0) max_score,
                    count(response.id) filter (where response.is_correct = true) correct_count,
                    count(question.id) total_questions,
                    coalesce(attempt.submitted_at, attempt.last_saved_at, attempt.started_at) activity_at
                  from public.test_attempts attempt
                  join params on params.student_id = attempt.student_id
                  left join public.test_assignments assignment on assignment.id = attempt.test_assignment_id
                  join public.test_versions version on version.id = attempt.test_version_id
                  left join public.test_version_questions question on question.test_version_id = version.id and (attempt.adaptive_recommendation_id is null or exists (select 1 from public.test_attempt_question_selections selected where selected.attempt_id=attempt.id and selected.question_key=question.question_key))
                  left join public.test_attempt_responses response
                    on response.attempt_id = attempt.id and response.question_key = question.question_key
                  group by attempt.id, assignment.id, version.title, version.primary_skill
                  order by activity_at desc
                  limit 8
                ), assignment_items as (
                  select assignment.id assignment_id, assignment.test_version_id, version.title,
                    version.version_label, assignment.course_id, course.name course_name,
                    assignment.mode, assignment.opens_at, assignment.closes_at,
                    assignment.max_attempts, assignment.duration_seconds,
                    (select count(*) from public.test_attempts attempt
                      join params on params.student_id = attempt.student_id
                      where attempt.test_assignment_id = assignment.id) attempts_used,
                    (select count(*) from public.test_attempts attempt
                      join params on params.student_id = attempt.student_id
                      where attempt.test_assignment_id = assignment.id
                        and attempt.status in ('SUBMITTED', 'GRADED', 'EXPIRED')) completed_attempts_used,
                    (select max(attempt.expires_at) from public.test_attempts attempt
                      join params on params.student_id = attempt.student_id
                      where attempt.test_assignment_id = assignment.id
                        and attempt.status = 'IN_PROGRESS') active_attempt_expires_at
                  from public.test_assignments assignment
                  join public.test_versions version on version.id = assignment.test_version_id
                  join public.courses course on course.id = assignment.course_id
                  join public.enrollments enrollment on enrollment.course_id = assignment.course_id
                  join params on params.student_id = enrollment.student_id
                  where enrollment.status = 'ACTIVE'
                    and version.primary_skill = 'READING'
                    and assignment.archived_at is null
                  order by coalesce(assignment.opens_at, assignment.created_at) desc
                ), course_assignment_items as (
                  select assignment.id assignment_id, activity.id class_activity_id,
                    course.id course_id, course.code course_code, course.name course_name,
                    session.session_no, session.title session_title, assignment.title,
                    learning_activity.skill::text skill, assignment.due_at,
                    assignment.late_policy, assignment.late_grace_minutes,
                    assignment.allow_resubmission,
                    case
                      when latest.extension_due_at is null then student_extension.extension_due_at
                      when student_extension.extension_due_at is null then latest.extension_due_at
                      when latest.extension_due_at > student_extension.extension_due_at then latest.extension_due_at
                      else student_extension.extension_due_at
                    end extension_due_at,
                    greatest(
                      assignment.due_at + make_interval(mins => coalesce(assignment.late_grace_minutes, 0)),
                      latest.extension_due_at,
                      student_extension.extension_due_at
                    ) effective_due_at,
                    latest.submission_status, latest.review_status, latest.attempt_status,
                    latest.score, assignment.max_score,
                    case
                      when latest.attempt_id is null then 'NOT_STARTED'
                      when latest.review_status in ('REVISION_REQUESTED', 'REJECTED')
                        or latest.attempt_status = 'NEEDS_REVISION' then 'NEEDS_REVISION'
                      when latest.attempt_status = 'COMPLETED'
                        or latest.submission_status = 'GRADED' then 'COMPLETED'
                      when latest.attempt_status = 'WAITING_REVIEW'
                        or latest.submission_status in ('SUBMITTED', 'LATE') then 'WAITING_REVIEW'
                      else 'IN_PROGRESS'
                    end status
                  from public.course_activities activity
                  join public.assignments assignment on assignment.id = activity.assignment_id
                  join public.courses course on course.id = activity.course_id
                  left join public.course_sessions session on session.id = activity.session_id
                  join public.learning_activities learning_activity on learning_activity.id = activity.activity_id
                  join public.enrollments enrollment on enrollment.course_id = activity.course_id
                  join params on params.student_id = enrollment.student_id
                  left join public.assignment_student_extensions student_extension
                    on student_extension.assignment_id = assignment.id and student_extension.student_id = params.student_id
                  left join lateral (
                    select attempt.id attempt_id, submission.status::text submission_status,
                      attempt.review_status::text review_status, attempt.status::text attempt_status,
                      submission.score, submission.extension_due_at
                    from public.student_activity_attempts attempt
                    join public.submissions submission on submission.id = attempt.submission_id
                    where attempt.class_activity_id = activity.id and attempt.student_id = params.student_id
                    order by attempt.attempt_no desc
                    limit 1
                  ) latest on true
                  where enrollment.status = 'ACTIVE'
                    and activity.is_published = true
                    and assignment.status = 'PUBLISHED'
                    and (assignment.opens_at is null or assignment.opens_at <= now())
                ), activity_days as (
                  select distinct (coalesce(attempt.submitted_at, attempt.last_saved_at, attempt.started_at)
                    at time zone 'Asia/Ho_Chi_Minh')::date activity_date
                  from public.test_attempts attempt
                  join params on params.student_id = attempt.student_id
                ), activity_summary_items as (
                  select (attempt.submitted_at at time zone 'Asia/Ho_Chi_Minh')::date activity_date,
                    count(*) filter (where version.primary_skill = 'READING')::integer reading,
                    count(*) filter (where version.primary_skill = 'LISTENING')::integer listening,
                    count(*) filter (where version.primary_skill = 'WRITING')::integer writing,
                    count(*) filter (where version.primary_skill = 'SPEAKING')::integer speaking,
                    count(*)::integer total_attempts,
                    coalesce(sum(least(
                      greatest(0, extract(epoch from (attempt.submitted_at - attempt.started_at))),
                      version.duration_minutes * 60
                    )), 0)::bigint duration_seconds
                  from public.test_attempts attempt
                  join params on params.student_id = attempt.student_id
                  join public.test_versions version on version.id = attempt.test_version_id
                  where attempt.submitted_at is not null
                    and (attempt.submitted_at at time zone 'Asia/Ho_Chi_Minh')::date
                      >= (now() at time zone 'Asia/Ho_Chi_Minh')::date - 41
                  group by (attempt.submitted_at at time zone 'Asia/Ho_Chi_Minh')::date
                ), activity_ranked as (
                  select activity_date, (row_number() over (order by activity_date desc) - 1)::integer day_offset
                  from activity_days
                ), activity_anchor as (
                  select max(activity_date) last_date from activity_days
                ), activity_streak as (
                  select case
                    when anchor.last_date is null
                      or anchor.last_date < (now() at time zone 'Asia/Ho_Chi_Minh')::date - 1 then 0
                    else count(*) filter (
                      where ranked.activity_date = anchor.last_date - ranked.day_offset
                    )
                  end current_streak_days
                  from activity_anchor anchor
                  left join activity_ranked ranked on true
                  group by anchor.last_date
                ), recommendation_items as (
                  select course.id course_id, course.code, course.name, course.description, course.level,
                    course.skill_pair::text skill_pair, course.target_band, course.starts_on, course.ends_on,
                    case
                      when profile.target_band is null then 'Khóa học đang mở tuyển sinh'
                      when course.target_band is null then 'Phù hợp để bổ sung nền tảng cho mục tiêu của bạn'
                      when course.target_band <= profile.target_band
                        then 'Gần với mục tiêu IELTS ' || trim(trailing '.0' from profile.target_band::text)
                      else 'Bước tiếp theo sau khi củng cố nền tảng hiện tại'
                    end reason
                  from public.courses course
                  cross join portal_profile profile
                  where course.is_public = true and course.is_active = true
                    and course.status in ('PLANNED', 'OPEN')
                    and not exists (
                      select 1 from public.enrollments enrollment
                      join params on params.student_id = enrollment.student_id
                      where enrollment.course_id = course.id and enrollment.status <> 'WITHDRAWN'
                    )
                  order by case
                      when coalesce(profile.target_band, profile.current_band) is null
                        or course.target_band is null then 1 else 0 end,
                    abs(coalesce(course.target_band, coalesce(profile.target_band, profile.current_band))
                      - coalesce(profile.target_band, profile.current_band)),
                    course.starts_on
                  limit 6
                )
                select jsonb_build_object(
                  'profile', jsonb_build_object(
                    'id', profile.id,
                    'studentCode', profile.student_code,
                    'fullName', profile.full_name,
                    'email', profile.email,
                    'phone', profile.phone,
                    'avatarPath', profile.avatar_path,
                    'currentBand', profile.current_band,
                    'targetBand', profile.target_band,
                    'listeningTarget', profile.target_listening_band,
                    'readingTarget', profile.target_reading_band,
                    'writingTarget', profile.target_writing_band,
                    'speakingTarget', profile.target_speaking_band,
                    'joinedAt', profile.joined_at,
                    'plannedExamDate', profile.planned_exam_date,
                    'examPlanStatus', profile.exam_plan_status,
                    'learningSetupComplete', profile.learning_setup_completed_at is not null
                  ),
                  'metrics', jsonb_build_object(
                    'assignedTests', (select count(*) from assignment_items),
                    'pendingTests', (select count(*) from assignment_items assignment
                      where (assignment.opens_at is null or assignment.opens_at <= now())
                        and (assignment.closes_at is null or assignment.closes_at > now())
                        and assignment.completed_attempts_used < assignment.max_attempts),
                    'pendingCourseAssignments', (select count(*) from course_assignment_items assignment
                      where assignment.status not in ('COMPLETED', 'WAITING_REVIEW')),
                    'completedAttempts', (select count(*) from public.test_attempts attempt
                      join params on params.student_id = attempt.student_id
                      where attempt.status in ('SUBMITTED', 'GRADED', 'EXPIRED')),
                    'currentStreakDays', (select current_streak_days from activity_streak),
                    'lastActivityAt', (select max(coalesce(attempt.submitted_at,
                      attempt.last_saved_at, attempt.started_at)) from public.test_attempts attempt
                      join params on params.student_id = attempt.student_id)
                  ),
                  'enrollments', coalesce((select jsonb_agg(jsonb_build_object(
                    'enrollmentId', item.enrollment_id,
                    'status', upper(item.enrollment_status),
                    'courseId', item.course_id,
                    'courseCode', item.course_code,
                    'courseName', item.course_name,
                    'description', item.description,
                    'level', item.level,
                    'skillPair', item.skill_pair,
                    'courseTargetBand', item.target_band,
                    'startsOn', item.starts_on,
                    'endsOn', item.ends_on,
                    'completedSessions', item.completed_sessions,
                    'totalSessions', item.total_sessions,
                    'primaryTeacherName', item.primary_teacher_name,
                    'nextSessionAt', item.next_session_at,
                    'plannedExamMonth', item.planned_exam_month,
                    'actualExamDate', item.actual_exam_date,
                    'examRegistrationStatus', item.exam_registration_status,
                    'coverImageUrl', item.cover_image_url,
                    'coverImageAltText', item.cover_image_alt_text
                  ) order by case item.enrollment_status
                    when 'ACTIVE' then 0 when 'PENDING' then 1 when 'PAUSED' then 2 else 3 end,
                    item.starts_on desc) from enrollment_items item), '[]'::jsonb),
                  'upcomingSessions', coalesce((select jsonb_agg(jsonb_build_object(
                    'sessionId', item.session_id,
                    'courseId', item.course_id,
                    'courseCode', item.course_code,
                    'courseName', item.course_name,
                    'sessionNo', item.session_no,
                    'title', item.title,
                    'phaseName', item.phase_name,
                    'startsAt', item.starts_at,
                    'endsAt', item.ends_at,
                    'status', upper(item.session_status),
                    'teacherName', item.teacher_name,
                    'zoomUrl', item.zoom_url
                  ) order by item.starts_at) from upcoming_session_items item), '[]'::jsonb),
                  'recentAttempts', coalesce((select jsonb_agg(jsonb_build_object(
                    'attemptId', item.attempt_id,
                    'assignmentId', item.assignment_id,
                    'title', item.title,
                    'skill', item.skill,
                    'status', upper(item.attempt_status),
                    'startedAt', item.started_at,
                    'submittedAt', item.submitted_at,
                    'score', item.score,
                    'maxScore', item.max_score,
                    'correctCount', case when item.submitted_at is null then null else item.correct_count end,
                    'totalQuestions', item.total_questions
                  ) order by item.activity_at desc) from recent_attempt_items item), '[]'::jsonb),
                  'activityCalendar', coalesce((select jsonb_agg(jsonb_build_object(
                    'activityDate', item.activity_date,
                    'reading', item.reading,
                    'listening', item.listening,
                    'writing', item.writing,
                    'speaking', item.speaking,
                    'totalAttempts', item.total_attempts,
                    'durationSeconds', item.duration_seconds
                  ) order by item.activity_date) from activity_summary_items item), '[]'::jsonb),
                  'readingAssignments', coalesce((select jsonb_agg(jsonb_build_object(
                    'assignmentId', item.assignment_id,
                    'testVersionId', item.test_version_id,
                    'title', item.title,
                    'versionLabel', item.version_label,
                    'courseId', item.course_id,
                    'courseName', item.course_name,
                    'mode', item.mode,
                    'opensAt', item.opens_at,
                    'closesAt', item.closes_at,
                    'maxAttempts', item.max_attempts,
                    'attemptsUsed', item.attempts_used,
                    'durationSeconds', item.duration_seconds,
                    'activeAttemptExpiresAt', item.active_attempt_expires_at
                  ) order by coalesce(item.opens_at, '-infinity'::timestamptz) desc)
                    from assignment_items item), '[]'::jsonb),
                  'courseAssignments', coalesce((select jsonb_agg(jsonb_build_object(
                    'assignmentId', item.assignment_id,
                    'classActivityId', item.class_activity_id,
                    'courseId', item.course_id,
                    'courseCode', item.course_code,
                    'courseName', item.course_name,
                    'sessionNo', item.session_no,
                    'sessionTitle', item.session_title,
                    'title', item.title,
                    'skill', item.skill,
                    'dueAt', item.due_at,
                    'effectiveDueAt', item.effective_due_at,
                    'extensionDueAt', item.extension_due_at,
                    'latePolicy', item.late_policy,
                    'lateGraceMinutes', item.late_grace_minutes,
                    'canEdit', case
                      when item.status in ('COMPLETED', 'WAITING_REVIEW') then false
                      when item.status = 'NEEDS_REVISION' and not item.allow_resubmission then false
                      when item.effective_due_at < now() and item.late_policy = 'BLOCK' then false
                      else true
                    end,
                    'canSubmit', case
                      when item.status in ('COMPLETED', 'WAITING_REVIEW') then false
                      when item.status = 'NEEDS_REVISION' and not item.allow_resubmission then false
                      when item.effective_due_at < now() and item.late_policy = 'BLOCK' then false
                      else true
                    end,
                    'lockReason', case
                      when item.status in ('COMPLETED', 'WAITING_REVIEW') then 'Bài đã nộp và đang chờ giáo viên xử lý.'
                      when item.status = 'NEEDS_REVISION' and not item.allow_resubmission then 'Assignment không cho phép nộp lại.'
                      when item.effective_due_at < now() and item.late_policy = 'BLOCK' then 'Đã quá hạn nộp bài.'
                      else null
                    end,
                    'status', item.status,
                    'reviewStatus', item.review_status,
                    'score', item.score,
                    'maxScore', item.max_score
                  ) order by case item.status
                    when 'NEEDS_REVISION' then 0 when 'NOT_STARTED' then 1
                    when 'IN_PROGRESS' then 2 else 3 end,
                    coalesce(item.due_at, 'infinity'::timestamptz))
                    from course_assignment_items item), '[]'::jsonb),
                  'recommendedCourses', coalesce((select jsonb_agg(jsonb_build_object(
                    'courseId', item.course_id,
                    'code', item.code,
                    'name', item.name,
                    'description', item.description,
                    'level', item.level,
                    'skillPair', item.skill_pair,
                    'targetBand', item.target_band,
                    'startsOn', item.starts_on,
                    'endsOn', item.ends_on,
                    'reason', item.reason
                  )) from recommendation_items item), '[]'::jsonb),
                  'aiStatus', 'DEVELOPMENT'
                )::text
                from portal_profile profile
                """;
    }

    @Transactional
    public StudentTargetBandResponse updateTargetBand(
            UUID studentId,
            BigDecimal targetBand,
            BigDecimal listeningTarget,
            BigDecimal readingTarget,
            BigDecimal writingTarget,
            BigDecimal speakingTarget
    ) {
        validateBandStep(targetBand, "Band mục tiêu");
        validateOptionalBandStep(listeningTarget, "Listening");
        validateOptionalBandStep(readingTarget, "Reading");
        validateOptionalBandStep(writingTarget, "Writing");
        validateOptionalBandStep(speakingTarget, "Speaking");
        var currentBands = jdbc.query("""
                select current_band from public.student_profiles where user_id = ?
                """, (rs, ignored) -> rs.getBigDecimal("current_band"), studentId);
        if (currentBands.isEmpty()) {
            throw new ResourceNotFoundException("Không tìm thấy hồ sơ học viên");
        }
        var currentBand = currentBands.getFirst();
        if (currentBand != null && targetBand.compareTo(currentBand) < 0) {
            throw new BusinessRuleException("Band mục tiêu không được thấp hơn Band hiện tại");
        }
        jdbc.update("""
                update public.student_profiles
                   set target_band = ?,
                       target_listening_band = coalesce(?, target_listening_band),
                       target_reading_band = coalesce(?, target_reading_band),
                       target_writing_band = coalesce(?, target_writing_band),
                       target_speaking_band = coalesce(?, target_speaking_band)
                 where user_id = ?
                """, targetBand, listeningTarget, readingTarget, writingTarget, speakingTarget, studentId);
        return new StudentTargetBandResponse(
                currentBand, targetBand, listeningTarget, readingTarget, writingTarget, speakingTarget);
    }

    private void validateBandStep(BigDecimal band, String label) {
        if (band == null || band.remainder(new BigDecimal("0.5")).compareTo(BigDecimal.ZERO) != 0) {
            throw new BusinessRuleException(label + " phải theo bước 0.5");
        }
    }

    private void validateOptionalBandStep(BigDecimal band, String label) {
        if (band != null) validateBandStep(band, "Mục tiêu " + label);
    }

    @Transactional
    public StudentExamPlanResponse updateExamPlan(UUID studentId, boolean noExamPlan, LocalDate plannedExamDate) {
        if (noExamPlan && plannedExamDate != null) {
            throw new BusinessRuleException("Không nhập ngày thi khi chọn chưa có dự định thi");
        }
        if (!noExamPlan && plannedExamDate == null) {
            throw new BusinessRuleException("Vui lòng chọn ngày dự định thi");
        }
        if (plannedExamDate != null && plannedExamDate.isBefore(LocalDate.now(BUSINESS_TIME_ZONE))) {
            throw new BusinessRuleException("Ngày dự định thi không được ở trong quá khứ");
        }
        var updated = jdbc.update("""
                update public.student_profiles
                   set planned_exam_date = ?,
                       exam_plan_status = ?,
                       learning_setup_completed_at = case
                         when target_band is not null
                           and target_listening_band is not null
                           and target_reading_band is not null
                           and target_writing_band is not null
                           and target_speaking_band is not null
                         then coalesce(learning_setup_completed_at, now())
                         else learning_setup_completed_at
                       end
                 where user_id = ?
                """, noExamPlan ? null : plannedExamDate, noExamPlan ? "NONE" : "PLANNED", studentId);
        if (updated == 0) {
            throw new ResourceNotFoundException("Không tìm thấy hồ sơ học viên");
        }
        var completed = Boolean.TRUE.equals(jdbc.queryForObject("""
                select learning_setup_completed_at is not null
                  from public.student_profiles
                 where user_id = ?
                """, Boolean.class, studentId));
        return new StudentExamPlanResponse(noExamPlan, noExamPlan ? null : plannedExamDate, completed);
    }

    private StudentPortalOverviewResponse.Profile profile(UUID studentId) {
        var values = jdbc.query("""
                select profile.id, student.student_code, profile.full_name, profile.email,
                  profile.phone, profile.avatar_path, student.current_band, student.target_band, student.joined_at,
                  student.target_listening_band, student.target_reading_band,
                  student.target_writing_band, student.target_speaking_band,
                  student.planned_exam_date, student.exam_plan_status, student.learning_setup_completed_at
                from public.student_profiles student
                join public.profiles profile on profile.id = student.user_id
                where student.user_id = ? and profile.is_active = true
                """, (rs, ignored) -> new StudentPortalOverviewResponse.Profile(
                rs.getObject("id", UUID.class),
                rs.getString("student_code"),
                rs.getString("full_name"),
                rs.getString("email"),
                rs.getString("phone"),
                rs.getString("avatar_path"),
                rs.getBigDecimal("current_band"),
                rs.getBigDecimal("target_band"),
                rs.getBigDecimal("target_listening_band"),
                rs.getBigDecimal("target_reading_band"),
                rs.getBigDecimal("target_writing_band"),
                rs.getBigDecimal("target_speaking_band"),
                rs.getObject("joined_at", LocalDate.class),
                rs.getObject("planned_exam_date", LocalDate.class),
                rs.getString("exam_plan_status"),
                rs.getObject("learning_setup_completed_at", OffsetDateTime.class) != null
        ), studentId);
        if (values.isEmpty()) {
            throw new ResourceNotFoundException("Không tìm thấy hồ sơ học viên đang hoạt động");
        }
        return values.getFirst();
    }

    private List<StudentPortalOverviewResponse.Enrollment> enrollments(UUID studentId) {
        return jdbc.query("""
                select enrollment.id enrollment_id, enrollment.status::text enrollment_status,
                  course.id course_id, course.code course_code, course.name course_name,
                  course.description, course.level, course.skill_pair::text skill_pair,
                  course.target_band, course.starts_on, course.ends_on,
                  enrollment.planned_exam_month, enrollment.actual_exam_date,
                  enrollment.exam_registration_status,
                  count(session.id) filter (where session.status = 'COMPLETED') completed_sessions,
                  course.total_sessions,
                  (select teacher_profile.full_name
                     from public.course_teachers teacher
                     join public.profiles teacher_profile on teacher_profile.id = teacher.teacher_id
                    where teacher.course_id = course.id and teacher.is_primary = true
                    limit 1) primary_teacher_name,
                  min(session.starts_at) filter (
                    where session.status = 'SCHEDULED' and session.starts_at >= now()
                  ) next_session_at
                from public.enrollments enrollment
                join public.courses course on course.id = enrollment.course_id
                left join public.course_sessions session on session.course_id = course.id
                where enrollment.student_id = ? and enrollment.status <> 'WITHDRAWN'
                group by enrollment.id, enrollment.status, course.id,
                  enrollment.planned_exam_month, enrollment.actual_exam_date,
                  enrollment.exam_registration_status,
                  course.cover_image_url, course.cover_image_alt_text
                order by case enrollment.status
                  when 'ACTIVE' then 0 when 'PENDING' then 1 when 'PAUSED' then 2 else 3 end,
                  course.starts_on desc
                """, (rs, ignored) -> new StudentPortalOverviewResponse.Enrollment(
                rs.getObject("enrollment_id", UUID.class),
                rs.getString("enrollment_status").toUpperCase(),
                rs.getObject("course_id", UUID.class),
                rs.getString("course_code"),
                rs.getString("course_name"),
                rs.getString("description"),
                rs.getString("level"),
                rs.getString("skill_pair"),
                rs.getBigDecimal("target_band"),
                rs.getObject("starts_on", LocalDate.class),
                rs.getObject("ends_on", LocalDate.class),
                rs.getInt("completed_sessions"),
                rs.getInt("total_sessions"),
                rs.getString("primary_teacher_name"),
                rs.getObject("next_session_at", OffsetDateTime.class),
                rs.getObject("planned_exam_month", LocalDate.class),
                rs.getObject("actual_exam_date", LocalDate.class),
                rs.getString("exam_registration_status"),
                rs.getString("cover_image_url"),
                rs.getString("cover_image_alt_text")
        ), studentId);
    }

    private List<StudentPortalOverviewResponse.UpcomingSession> upcomingSessions(UUID studentId) {
        return jdbc.query("""
                select session.id session_id, course.id course_id, course.code course_code,
                  course.name course_name, session.session_no, session.title, session.phase_name,
                  session.starts_at, session.ends_at, session.status::text session_status,
                  coalesce(session_teacher.full_name, primary_teacher.full_name) teacher_name,
                  coalesce(session.zoom_url, course.default_zoom_url) zoom_url
                from public.course_sessions session
                join public.courses course on course.id = session.course_id
                join public.enrollments enrollment on enrollment.course_id = course.id
                  and enrollment.student_id = ? and enrollment.status = 'ACTIVE'
                left join public.profiles session_teacher on session_teacher.id = session.teacher_id
                left join public.course_teachers primary_assignment
                  on primary_assignment.course_id = course.id and primary_assignment.is_primary = true
                left join public.profiles primary_teacher on primary_teacher.id = primary_assignment.teacher_id
                where session.status = 'SCHEDULED' and session.ends_at >= now()
                order by session.starts_at
                limit 8
                """, (rs, ignored) -> new StudentPortalOverviewResponse.UpcomingSession(
                rs.getObject("session_id", UUID.class),
                rs.getObject("course_id", UUID.class),
                rs.getString("course_code"),
                rs.getString("course_name"),
                rs.getInt("session_no"),
                rs.getString("title"),
                rs.getString("phase_name"),
                rs.getObject("starts_at", OffsetDateTime.class),
                rs.getObject("ends_at", OffsetDateTime.class),
                rs.getString("session_status").toUpperCase(),
                rs.getString("teacher_name"),
                rs.getString("zoom_url")
        ), studentId);
    }

    public List<StudentPortalOverviewResponse.RecentAttempt> attemptHistory(UUID studentId) {
        return jdbc.query("""
                select attempt.id attempt_id, assignment.id assignment_id, attempt.attempt_origin,
                  version.title, version.builder_content::text builder_content,
                  version.primary_skill, attempt.status::text attempt_status,
                  attempt.started_at, attempt.submitted_at,
                  coalesce(attempt.final_score, attempt.auto_score) score,
                  coalesce(sum(question.max_score), 0) max_score,
                  count(response.id) filter (where response.is_correct = true) correct_count,
                  count(question.id) total_questions
                from public.test_attempts attempt
                left join public.test_assignments assignment on assignment.id = attempt.test_assignment_id
                join public.test_versions version on version.id = attempt.test_version_id
                left join public.test_version_questions question on question.test_version_id = version.id and (attempt.adaptive_recommendation_id is null or exists (select 1 from public.test_attempt_question_selections selected where selected.attempt_id=attempt.id and selected.question_key=question.question_key))
                left join public.test_attempt_responses response
                  on response.attempt_id = attempt.id and response.question_key = question.question_key
                where attempt.student_id = ?
                group by attempt.id, assignment.id, attempt.attempt_origin, version.id
                order by coalesce(attempt.submitted_at, attempt.last_saved_at, attempt.started_at) desc
                """, (rs, ignored) -> {
            var score = rs.getBigDecimal("score");
            var submittedAt = rs.getObject("submitted_at", OffsetDateTime.class);
            return new StudentPortalOverviewResponse.RecentAttempt(
                    rs.getObject("attempt_id", UUID.class),
                    rs.getObject("assignment_id", UUID.class),
                    rs.getString("attempt_origin"),
                    rs.getString("title"),
                    rs.getString("primary_skill"),
                    rs.getString("attempt_status").toUpperCase(),
                    rs.getObject("started_at", OffsetDateTime.class),
                    submittedAt,
                    score,
                    rs.getBigDecimal("max_score"),
                    submittedAt == null ? null : rs.getInt("correct_count"),
                    rs.getInt("total_questions"),
                    attemptCover(rs.getString("primary_skill"), rs.getString("builder_content"))
            );
        }, studentId);
    }

    private java.util.Map<String, Object> attemptCover(String skill, String content) {
        if (content == null) return java.util.Map.of();
        try {
            return com.theieltsspells.testing.PublishedTestCover.resolve(
                    com.theieltsspells.shared.persistence.enums.SkillType.valueOf(skill),
                    objectMapper.readValue(content, new com.fasterxml.jackson.core.type.TypeReference<java.util.Map<String, Object>>() { }));
        } catch (JsonProcessingException exception) {
            throw new BusinessRuleException("Không thể đọc ảnh minh họa của đề đã xuất bản");
        }
    }

    private StudentPortalOverviewResponse.Metrics metrics(UUID studentId) {
        var row = jdbc.query("""
                select
                  (select count(*)
                     from public.test_assignments assignment
                     join public.test_versions version on version.id = assignment.test_version_id
                    where assignment.archived_at is null and version.primary_skill = 'READING'
                      and exists (select 1 from public.enrollments enrollment
                                   where enrollment.course_id = assignment.course_id
                                     and enrollment.student_id = ? and enrollment.status = 'ACTIVE')) assigned_tests,
                  (select count(*) from public.test_attempts attempt
                    where attempt.student_id = ? and attempt.status in ('SUBMITTED', 'GRADED', 'EXPIRED')) completed_attempts,
                  (select max(coalesce(attempt.submitted_at, attempt.last_saved_at, attempt.started_at))
                     from public.test_attempts attempt where attempt.student_id = ?) last_activity_at
                """, (rs, ignored) -> new MetricsRow(
                rs.getInt("assigned_tests"),
                rs.getInt("completed_attempts"),
                rs.getObject("last_activity_at", OffsetDateTime.class)
        ), studentId, studentId, studentId).getFirst();
        int pending = jdbc.queryForObject("""
                select count(*)
                from public.test_assignments assignment
                join public.test_versions version on version.id = assignment.test_version_id
                where assignment.archived_at is null and version.primary_skill = 'READING'
                  and (assignment.opens_at is null or assignment.opens_at <= now())
                  and (assignment.closes_at is null or assignment.closes_at > now())
                  and exists (select 1 from public.enrollments enrollment
                               where enrollment.course_id = assignment.course_id
                                 and enrollment.student_id = ? and enrollment.status = 'ACTIVE')
                  and (select count(*) from public.test_attempts attempt
                        where attempt.test_assignment_id = assignment.id and attempt.student_id = ?
                          and attempt.status in ('SUBMITTED', 'GRADED', 'EXPIRED')) < assignment.max_attempts
                """, Integer.class, studentId, studentId);
        var activityDates = jdbc.query("""
                select distinct (coalesce(submitted_at, last_saved_at, started_at)
                  at time zone 'Asia/Ho_Chi_Minh')::date activity_date
                from public.test_attempts
                where student_id = ?
                order by activity_date desc
                limit 366
                """, (rs, ignored) -> rs.getObject("activity_date", LocalDate.class), studentId);
        int pendingCourseAssignments = jdbc.queryForObject("""
                select count(*)
                from public.course_activities activity
                join public.assignments assignment on assignment.id = activity.assignment_id
                where activity.is_published = true and assignment.status = 'PUBLISHED'
                  and (assignment.opens_at is null or assignment.opens_at <= now())
                  and exists (select 1 from public.enrollments enrollment
                              where enrollment.course_id = activity.course_id
                                and enrollment.student_id = ? and enrollment.status = 'ACTIVE')
                  and not exists (
                    select 1 from public.student_activity_attempts attempt
                    where attempt.class_activity_id = activity.id and attempt.student_id = ?
                      and attempt.attempt_no = (
                        select max(newer.attempt_no) from public.student_activity_attempts newer
                        where newer.class_activity_id = activity.id and newer.student_id = ?
                      )
                      and attempt.status in ('COMPLETED', 'WAITING_REVIEW')
                  )
                """, Integer.class, studentId, studentId, studentId);
        return new StudentPortalOverviewResponse.Metrics(
                row.assignedTests(),
                pending,
                pendingCourseAssignments,
                row.completedAttempts(),
                streak(activityDates),
                row.lastActivityAt()
        );
    }

    private int streak(List<LocalDate> activityDates) {
        if (activityDates.isEmpty()) {
            return 0;
        }
        var today = LocalDate.now(BUSINESS_TIME_ZONE);
        var cursor = activityDates.getFirst();
        if (cursor.isBefore(today.minusDays(1))) {
            return 0;
        }
        int streak = 1;
        for (int index = 1; index < activityDates.size(); index++) {
            if (!activityDates.get(index).equals(cursor.minusDays(1))) {
                break;
            }
            cursor = activityDates.get(index);
            streak++;
        }
        return streak;
    }

    private List<StudentPortalOverviewResponse.CourseRecommendation> recommendedCourses(
            UUID studentId,
            BigDecimal currentBand,
            BigDecimal targetBand
    ) {
        var referenceBand = targetBand != null ? targetBand : currentBand;
        return jdbc.query("""
                select course.id, course.code, course.name, course.description, course.level,
                  course.skill_pair::text skill_pair, course.target_band, course.starts_on, course.ends_on
                from public.courses course
                where course.is_public = true and course.is_active = true
                  and course.status in ('PLANNED', 'OPEN')
                  and not exists (select 1 from public.enrollments enrollment
                                  where enrollment.course_id = course.id and enrollment.student_id = ?
                                    and enrollment.status <> 'WITHDRAWN')
                order by case when ?::numeric is null or course.target_band is null then 1 else 0 end,
                  abs(coalesce(course.target_band, ?::numeric) - ?::numeric), course.starts_on
                limit 6
                """, (rs, ignored) -> {
            var courseTarget = rs.getBigDecimal("target_band");
            String reason;
            if (targetBand == null) {
                reason = "Khóa học đang mở tuyển sinh";
            } else if (courseTarget == null) {
                reason = "Phù hợp để bổ sung nền tảng cho mục tiêu của bạn";
            } else if (courseTarget.compareTo(targetBand) <= 0) {
                reason = "Gần với mục tiêu IELTS " + targetBand.stripTrailingZeros().toPlainString();
            } else {
                reason = "Bước tiếp theo sau khi củng cố nền tảng hiện tại";
            }
            return new StudentPortalOverviewResponse.CourseRecommendation(
                    rs.getObject("id", UUID.class),
                    rs.getString("code"),
                    rs.getString("name"),
                    rs.getString("description"),
                    rs.getString("level"),
                    rs.getString("skill_pair"),
                    courseTarget,
                    rs.getObject("starts_on", LocalDate.class),
                    rs.getObject("ends_on", LocalDate.class),
                    reason
            );
        }, studentId, referenceBand, referenceBand, referenceBand);
    }

    private record PortfolioCourse(UUID id, String code, String name, String skillPair) {}

    private record PortfolioEntryRow(
            UUID assignmentId, UUID classActivityId, UUID submissionId, UUID attemptId, short attemptNo,
            int sessionNo, String sessionTitle, String assignmentTitle, String skill,
            String submissionStatus, String attemptStatus, String reviewStatus, OffsetDateTime submittedAt,
            BigDecimal score, BigDecimal maxScore, boolean late, OffsetDateTime extensionDueAt,
            String reflection, UUID reviewId, String feedback, OffsetDateTime reviewedAt,
            OffsetDateTime reflectionDueAt, boolean audioSubmitted
    ) {}

    private record CriterionRow(String skill, String criterion, BigDecimal score, OffsetDateTime reviewedAt) {}

    private static final class CriterionAccumulator {
        private final String skill;
        private final String criterion;
        private BigDecimal total = BigDecimal.ZERO;
        private BigDecimal latestScore;
        private int gradedCount;

        private CriterionAccumulator(String skill, String criterion) {
            this.skill = skill;
            this.criterion = criterion;
        }

        private void add(BigDecimal score) {
            if (score == null) return;
            total = total.add(score);
            latestScore = score;
            gradedCount++;
        }

        private StudentPortfolioResponse.CriterionProgress response(String label) {
            return new StudentPortfolioResponse.CriterionProgress(skill, criterion, label,
                    total.divide(BigDecimal.valueOf(gradedCount), 2, RoundingMode.HALF_UP),
                    latestScore, gradedCount);
        }
    }

    private record MetricsRow(int assignedTests, int completedAttempts, OffsetDateTime lastActivityAt) {
    }
}
