package com.theieltsspells.reporting.application;

import com.theieltsspells.reporting.application.dto.StudentStudyActivityResponse;
import com.theieltsspells.reporting.application.dto.StudentStudyActivityResponse.Card;
import com.theieltsspells.reporting.application.dto.StudentStudyActivityResponse.Day;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import com.theieltsspells.shared.web.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StudentStudyActivityService {
    private final JdbcTemplate jdbc;

    public StudentStudyActivityResponse get(UUID studentId, int page, int size) {
        Boolean exists = jdbc.queryForObject(
                "select exists(select 1 from public.student_profiles where user_id = ?)",
                Boolean.class, studentId);
        if (!Boolean.TRUE.equals(exists)) throw new ResourceNotFoundException("Không tìm thấy học viên");

        List<Day> days = jdbc.query("""
                with calendar as (
                  select generate_series(
                    (now() at time zone 'Asia/Ho_Chi_Minh')::date - 29,
                    (now() at time zone 'Asia/Ho_Chi_Minh')::date,
                    interval '1 day')::date activity_date
                ), events as (
                  select (started_at at time zone 'Asia/Ho_Chi_Minh')::date activity_date,
                    1 test_attempts, 0 flashcard_reviews, 0 vocabulary_added
                  from public.test_attempts
                  where student_id = ? and started_at >= now() - interval '31 days'
                  union all
                  select (reviewed_at at time zone 'Asia/Ho_Chi_Minh')::date, 0, 1, 0
                  from public.student_vocabulary_reviews
                  where student_id = ? and reviewed_at >= now() - interval '31 days'
                  union all
                  select (created_at at time zone 'Asia/Ho_Chi_Minh')::date, 0, 0, 1
                  from public.student_vocabulary
                  where student_id = ? and created_at >= now() - interval '31 days'
                )
                select calendar.activity_date,
                  coalesce(sum(events.test_attempts), 0)::int test_attempts,
                  coalesce(sum(events.flashcard_reviews), 0)::int flashcard_reviews,
                  coalesce(sum(events.vocabulary_added), 0)::int vocabulary_added
                from calendar left join events on events.activity_date = calendar.activity_date
                group by calendar.activity_date order by calendar.activity_date
                """, (rs, ignored) -> new Day(
                rs.getObject("activity_date", LocalDate.class),
                rs.getInt("test_attempts"), rs.getInt("flashcard_reviews"),
                rs.getInt("vocabulary_added")), studentId, studentId, studentId);

        int[] vocabulary = jdbc.queryForObject("""
                select count(*)::int total,
                  count(*) filter (where mastery_level >= 3 and mastery_level < 5)::int familiar,
                  count(*) filter (where mastery_level >= 5)::int mastered
                from public.student_vocabulary where student_id = ?
                """, (rs, ignored) -> new int[]{
                rs.getInt("total"), rs.getInt("familiar"), rs.getInt("mastered")}, studentId);
        int total = vocabulary == null ? 0 : vocabulary[0];
        List<Card> cards = jdbc.query("""
                select vocabulary.id, topic.name topic, vocabulary.term, vocabulary.meaning,
                  vocabulary.example_sentence, vocabulary.part_of_speech, vocabulary.note,
                  vocabulary.source_label, vocabulary.mastery_level, vocabulary.created_at,
                  vocabulary.last_reviewed_at
                from public.student_vocabulary vocabulary
                left join public.student_vocabulary_topics topic on topic.id = vocabulary.topic_id
                where vocabulary.student_id = ?
                order by vocabulary.created_at desc, vocabulary.id desc
                limit ? offset ?
                """, (rs, ignored) -> new Card(
                rs.getObject("id", UUID.class), rs.getString("topic"), rs.getString("term"),
                rs.getString("meaning"), rs.getString("example_sentence"),
                rs.getString("part_of_speech"), rs.getString("note"),
                rs.getString("source_label"),
                masteryStatus(rs.getShort("mastery_level")),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("last_reviewed_at", OffsetDateTime.class)
        ), studentId, size, (long) page * size);

        int active30 = (int) days.stream().filter(StudentStudyActivityService::active).count();
        int active7 = (int) days.stream().skip(Math.max(0, days.size() - 7))
                .filter(StudentStudyActivityService::active).count();
        int totalPages = (int) Math.ceil((double) total / size);
        return new StudentStudyActivityResponse(active7, active30, total,
                vocabulary == null ? 0 : vocabulary[1], vocabulary == null ? 0 : vocabulary[2],
                days, new PageResponse<>(cards, page, size, total, totalPages,
                page == 0, page >= totalPages - 1));
    }

    private static boolean active(Day day) {
        return day.testAttempts() + day.flashcardReviews() + day.vocabularyAdded() > 0;
    }

    static String masteryStatus(short level) {
        if (level >= 5) return "MASTERED";
        if (level >= 3) return "FAMILIAR";
        return "NOT_LEARNED";
    }
}
