package com.theieltsspells.reporting;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.shared.application.TutorLearningContext.*;
import com.theieltsspells.testing.TutorLearningSources;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;

import static com.theieltsspells.shared.application.TutorLearningContext.unavailable;

/** Reporting-owned cross-module, read-only student projection. No administrative insights or finance. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TutorLearningAnalysis {
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final int LIMIT = 1000;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final TutorLearningSources testing;

    public record Accuracy(long correct, long incorrect, long unknown, BigDecimal percent) { }
    public record Skill(String skill, int attempts, Accuracy accuracy) { }
    public record QuestionType(String skill, String type, Accuracy accuracy) { }
    public record Day(LocalDate date, int attempts) { }
    public record RecordedTime(Long seconds, long attempts) { }
    public record Source(UUID attemptId, String skill, LocalDate date, String href) { }
    public record Assessment(UUID attemptId, String skill, String scope, String source, BigDecimal band, String href) { }
    public record Course(UUID courseId, String skillPair, int completedSessions, int totalSessions, String href) { }
    public record AssignmentProgress(long available, long submitted, String href) { }
    public record Vocabulary(long total, long scheduled, Long due, long reviewsInWindow, String href) { }
    public record Goals(BigDecimal overall, BigDecimal listening, BigDecimal reading, BigDecimal writing,
                        BigDecimal speaking, String href) { }
    public record Analysis(LocalDate from, LocalDate toExclusive, String timezone, String snapshotScope,
                           int attemptCount, int attemptLimit, boolean truncated, RecordedTime recordedTime, List<Skill> skills,
                           List<QuestionType> questionTypes, List<Day> completions, List<Source> sources,
                           List<Assessment> assessments, List<Course> courses, AssignmentProgress assignments,
                           Vocabulary vocabulary, Goals goals, List<String> provenance, List<String> limitations) { }
    private record Attempt(UUID id, UUID version, String skill, LocalDate date) { }
    private record Counts(UUID attempt, String skill, String type, long correct, long incorrect, long unknown) { }

    public Context resolve(UUID owner, Ref input) {
        if (input.resourceId() != null && !owner.equals(input.resourceId())) throw unavailable();
        if (input.testVersionId() != null) throw unavailable();
        String range = input.questionKey() == null ? "DAYS_30" : input.questionKey();
        int days = switch (range) { case "DAYS_7" -> 7; case "DAYS_30" -> 30; case "DAYS_90" -> 90; default -> throw unavailable(); };
        LocalDate end = LocalDate.now(ZONE).plusDays(1), start = end.minusDays(days);
        var analysis = analyze(owner, start, end);
        Map<String, Object> data = Map.of("analysis", json.convertValue(analysis, new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() { }));
        try {
            return new Context(1, new Ref(Type.LEARNING_ANALYSIS, owner, range, null),
                    "Phân tích học tập · " + days + " ngày", "AUTHORIZED", analysis.attemptCount() == 0 ? "PARTIAL" : "AVAILABLE",
                    json.writeValueAsBytes(data).length, "/student/ai-tutor", data, List.of(), analysis.limitations());
        } catch (java.io.IOException invalid) { throw new IllegalStateException("Cannot encode learning analysis"); }
    }

    public Analysis analyze(UUID owner, LocalDate start, LocalDate end) {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from student_profiles where user_id=?)", Boolean.class, owner))) throw unavailable();
        // No answer/feedback content is selected before this complete release/ownership/exam gate.
        var candidates = jdbc.query("""
                select a.id,a.test_version_id,v.primary_skill::text skill,
                  (a.submitted_at at time zone 'Asia/Ho_Chi_Minh')::date submitted_day
                from test_attempts a join test_versions v on v.id=a.test_version_id join tests t on t.id=v.test_id
                left join test_assignments x on x.id=a.test_assignment_id
                where a.student_id=? and a.status::text in ('SUBMITTED','GRADED','EXPIRED')
                  and a.submitted_at>=? and a.submitted_at<?
                  and coalesce(x.show_result_after_submit,true) and (x.id is null or x.archived_at is null)
                  and t.status::text='PUBLISHED'
                  and (x.id is null or x.audience='SYSTEM' or exists(select 1 from enrollments e
                    where e.course_id=x.course_id and e.student_id=a.student_id and e.status::text='ACTIVE'))
                  and not exists(select 1 from test_attempts live join test_versions lv on lv.id=live.test_version_id
                    where live.student_id=a.student_id and lv.test_id=v.test_id and live.status::text='IN_PROGRESS')
                order by a.submitted_at desc,a.id limit ?
                """, (rs, row) -> new Attempt(rs.getObject("id", UUID.class), rs.getObject("test_version_id", UUID.class),
                rs.getString("skill"), rs.getObject("submitted_day", LocalDate.class)), owner,
                start.atStartOfDay(ZONE).toOffsetDateTime(), end.atStartOfDay(ZONE).toOffsetDateTime(), LIMIT + 1);
        boolean truncated = candidates.size() > LIMIT;
        var attempts = candidates.stream().limit(LIMIT).toList();
        var counts = questionCounts(owner, attempts);
        var skills = List.of("READING", "LISTENING", "WRITING", "SPEAKING").stream().map(skill -> new Skill(skill,
                (int) attempts.stream().filter(a -> a.skill().equals(skill)).count(),
                accuracy(counts.stream().filter(c -> c.skill().equals(skill)).toList()))).toList();
        var grouped = new TreeMap<String, List<Counts>>();
        counts.forEach(c -> grouped.computeIfAbsent(c.skill() + "/" + c.type(), k -> new ArrayList<>()).add(c));
        var types = grouped.values().stream().map(g -> new QuestionType(g.getFirst().skill(), g.getFirst().type(), accuracy(g))).toList();
        var completions = start.datesUntil(end).map(day -> new Day(day, (int) attempts.stream().filter(a -> a.date().equals(day)).count())).toList();
        var sources = attempts.stream().limit(20).map(a -> new Source(a.id(), a.skill(), a.date(), href(a))).toList();
        var assessments = new ArrayList<Assessment>();
        for (var a : attempts.stream().filter(a -> a.skill().equals("WRITING") || a.skill().equals("SPEAKING")).limit(10).toList()) {
            Type type = a.skill().equals("WRITING") ? Type.WRITING_SUBMISSION : Type.SPEAKING_SESSION;
            for (var score : testing.analysisAssessments(owner, new Ref(type, a.id(), null, a.version())))
                assessments.add(new Assessment(a.id(), a.skill(), score.scope(), score.source(), score.band(), href(a)));
        }
        var limitations = new ArrayList<>(List.of(
                "Chỉ tính lượt hoàn tất đã được phép xem trong cửa sổ ngày, theo ngày nộp (Asia/Ho_Chi_Minh). Không gồm bài đang làm, bài ẩn kết quả hoặc nguồn đã thu hồi.",
                "Accuracy chỉ áp dụng Reading/Listening: đúng / (đúng + sai). Câu chưa có kết quả chấm được ghi riêng; không coi là sai. Lượt làm lặp vẫn được tính riêng.",
                "Biểu đồ đếm lượt hoàn tất, không suy ra xu hướng năng lực hoặc band IELTS từ các đề khác nhau. Thời lượng chỉ lấy bản ghi làm bài trên web gắn với lượt được phép xem; không suy ra thời gian từ giờ mở/nộp bài hoặc cộng thời gian tự khai.",
                "Mục tiêu, tiến độ khóa/bài tập và lịch ôn là ảnh chụp trạng thái hiện tại; không phải lịch sử của cửa sổ bài làm. Số buổi đã kết thúc không đồng nghĩa đã tham dự hoặc thành thạo.",
                "Tiến độ bài tập khóa học chỉ gồm bài tập nộp bài đã mở; kiểm tra được giao được tính riêng trong lượt làm nếu kết quả đã được phép xem.",
                "Hiện tối đa 20 liên kết bài làm và band hiện có từ 10 lượt Writing/Speaking gần nhất; band giữ nguyên nguồn/phạm vi, không tính band tổng hay đánh giá mới.",
                "Gợi ý luyện tập của AI là đề xuất từ số liệu, chưa phải khuyến nghị Adaptive. Mọi biểu đồ và số liệu chuẩn nằm trong thẻ Backend; nội dung AI cần đối chiếu các thẻ này."));
        if (truncated) limitations.add("Mẫu bị giới hạn ở " + LIMIT + " lượt gần nhất; mọi biểu đồ/accuracy chỉ phản ánh mẫu này.");
        if (attempts.isEmpty()) limitations.add("Chưa có lượt làm đủ điều kiện trong cửa sổ; accuracy chưa có dữ liệu, không phải 0%.");
        var courses = courses(owner);
        return new Analysis(start, end, ZONE.getId(), "CURRENT_STATE", attempts.size(), LIMIT, truncated, recordedTime(owner, attempts), skills, types,
                completions, sources, List.copyOf(assessments), courses, assignments(owner), vocabulary(owner, start, end), goals(owner),
                List.of("Bài làm của bạn: phiên bản đề đã phát hành, kết quả được phép xem và câu hỏi thuộc lượt làm",
                        "Writing/Speaking: kết quả hiện có được phép xem; band giáo viên chỉ lấy bản đã công bố",
                        "Khóa học/bài tập: ghi danh đang hoạt động, lịch buổi học và bài tập đã mở",
                        "Sổ từ cá nhân, lịch ôn FSRS và lịch sử ôn đã ghi nhận", "Mục tiêu: band bạn đã lưu trong hồ sơ"), List.copyOf(limitations));
    }

    private List<Counts> questionCounts(UUID owner, List<Attempt> attempts) {
        if (attempts.isEmpty()) return List.of();
        String placeholders = String.join(",", Collections.nCopies(attempts.size(), "?"));
        var args = new ArrayList<Object>(); args.add(owner); attempts.forEach(a -> args.add(a.id()));
        return jdbc.query("""
                select a.id,v.primary_skill::text skill,q.type_format,
                  count(*) filter(where r.is_correct=true)::bigint correct,
                  count(*) filter(where r.is_correct=false)::bigint incorrect,
                  count(*) filter(where r.is_correct is null)::bigint unknown
                from test_attempts a join test_versions v on v.id=a.test_version_id
                join test_version_questions q on q.test_version_id=v.id
                left join test_attempt_responses r on r.attempt_id=a.id and r.question_key=q.question_key
                where a.student_id=? and v.primary_skill::text in ('READING','LISTENING') and a.id in (
                """ + placeholders + """
                ) and (a.adaptive_recommendation_id is null or exists(select 1 from test_attempt_question_selections s
                  where s.attempt_id=a.id and s.question_key=q.question_key))
                group by a.id,v.primary_skill,q.type_format order by a.id,q.type_format
                """, (rs, row) -> new Counts(rs.getObject("id", UUID.class), rs.getString("skill"), rs.getString("type_format"),
                rs.getLong("correct"), rs.getLong("incorrect"), rs.getLong("unknown")), args.toArray());
    }
    private Accuracy accuracy(List<Counts> rows) {
        long correct = rows.stream().mapToLong(Counts::correct).sum(), incorrect = rows.stream().mapToLong(Counts::incorrect).sum();
        long unknown = rows.stream().mapToLong(Counts::unknown).sum();
        return new Accuracy(correct, incorrect, unknown, correct + incorrect == 0 ? null :
                BigDecimal.valueOf(correct * 100).divide(BigDecimal.valueOf(correct + incorrect), 1, RoundingMode.HALF_UP));
    }
    private RecordedTime recordedTime(UUID owner, List<Attempt> attempts) {
        if (attempts.isEmpty()) return new RecordedTime(null, 0);
        String placeholders = String.join(",", Collections.nCopies(attempts.size(), "?"));
        var args = new ArrayList<Object>(); args.add(owner); attempts.forEach(a -> args.add(a.id()));
        return jdbc.queryForObject("""
                select sum(duration_seconds)::bigint seconds,count(*)::bigint attempts from (
                  select test_attempt_id,max(duration_seconds) duration_seconds from student_activity_attempts
                  where student_id=? and source::text='WEB' and duration_seconds is not null and test_attempt_id in (
                """ + placeholders + ") group by test_attempt_id) recorded",
                (rs, row) -> new RecordedTime(rs.getObject("seconds",Long.class),rs.getLong("attempts")),args.toArray());
    }
    private String href(Attempt attempt) { return "/student/" + attempt.skill().toLowerCase(Locale.ROOT) + "/attempts/" + attempt.id() + "/result"; }

    public Goals goals(UUID owner) {
        return jdbc.queryForObject("""
                select target_band,target_listening_band,target_reading_band,target_writing_band,target_speaking_band
                from student_profiles where user_id=?
                """, (rs, row) -> new Goals(rs.getBigDecimal(1),rs.getBigDecimal(2),rs.getBigDecimal(3),rs.getBigDecimal(4),rs.getBigDecimal(5),"/student/settings"), owner);
    }
    private List<Course> courses(UUID owner) {
        return jdbc.query("""
                select c.id,c.skill_pair::text,count(s.id) filter(where s.ends_at<=now())::int completed,count(s.id)::int total
                from courses c join enrollments e on e.course_id=c.id and e.student_id=? and e.status::text='ACTIVE'
                left join course_sessions s on s.course_id=c.id and s.status::text<>'CANCELLED'
                group by c.id,c.skill_pair order by c.id
                """, (rs, row) -> new Course(rs.getObject(1,UUID.class),rs.getString(2),rs.getInt(3),rs.getInt(4),"/student/courses/"+rs.getObject(1)), owner);
    }
    private AssignmentProgress assignments(UUID owner) {
        return jdbc.queryForObject("""
                select count(*)::bigint available,count(*) filter(where exists(select 1 from student_activity_attempts s
                  where s.student_id=? and s.class_activity_id=ca.id and s.submitted_at is not null))::bigint submitted
                from course_activities ca join assignments a on a.id=ca.assignment_id
                where ca.is_published and a.status::text='PUBLISHED' and (a.opens_at is null or a.opens_at<=now())
                  and exists(select 1 from enrollments e where e.course_id=ca.course_id and e.student_id=? and e.status::text='ACTIVE')
                """, (rs, row) -> new AssignmentProgress(rs.getLong(1),rs.getLong(2),"/student/assignments"), owner,owner);
    }
    private Vocabulary vocabulary(UUID owner, LocalDate start, LocalDate end) {
        return jdbc.queryForObject("""
                select count(*)::bigint total,count(m.card_id)::bigint scheduled,
                  count(m.card_id) filter(where m.due_at<=now())::bigint due,
                  (select count(*) from student_vocabulary_reviews r join student_vocabulary card on card.id=r.card_id
                    where r.student_id=? and card.student_id=? and r.reviewed_at>=? and r.reviewed_at<?)::bigint reviews
                from student_vocabulary v left join student_vocabulary_memory m on m.card_id=v.id where v.student_id=?
                """, (rs, row) -> new Vocabulary(rs.getLong(1),rs.getLong(2),rs.getLong(2)==0?null:rs.getLong(3),rs.getLong(4),"/student/flashcards"),
                owner,owner,start.atStartOfDay(ZONE).toOffsetDateTime(),end.atStartOfDay(ZONE).toOffsetDateTime(),owner);
    }
}
