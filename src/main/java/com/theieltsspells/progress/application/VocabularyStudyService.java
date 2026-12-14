package com.theieltsspells.progress.application;

import com.theieltsspells.progress.application.dto.ReviewVocabularyCardRequest;
import com.theieltsspells.progress.application.dto.VocabularyReviewRating;
import com.theieltsspells.progress.application.dto.VocabularyStudyResponse;
import com.theieltsspells.progress.application.dto.VocabularyStudyResponse.StudyCard;
import com.theieltsspells.progress.application.dto.VocabularyStudyResponse.ReviewOption;
import com.theieltsspells.progress.application.dto.VocabularyNotebookResponse;
import com.theieltsspells.shared.application.BusinessRuleException;
import com.theieltsspells.shared.application.ConflictException;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import io.github.openspacedrepetition.Card;
import io.github.openspacedrepetition.State;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class VocabularyStudyService {
    public static final int DAILY_NEW_LIMIT = 20;
    private static final String SELECT_CARD = """
            select v.*, m.state, m.learning_step, m.stability, m.difficulty, m.due_at,
                   m.last_review_at, coalesce(m.review_count, 0) review_count, coalesce(m.lapse_count, 0) lapse_count
            from public.student_vocabulary v
            left join public.student_vocabulary_memory m on m.card_id = v.id
            """;
    private final JdbcTemplate jdbc;
    private final VocabularyFsrsScheduler scheduler;

    @Transactional(readOnly = true)
    public VocabularyStudyResponse study(UUID studentId, UUID topicId) {
        if (topicId != null && !Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select 1 from student_vocabulary_topics where id=? and student_id=?)",
                Boolean.class, topicId, studentId))) throw new ResourceNotFoundException("Không tìm thấy chủ đề từ vựng.");
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        int remaining = remainingNew(studentId, now.toInstant());
        var counts = jdbc.queryForMap("""
                select count(*) filter (where nullif(btrim(v.meaning), '') is not null and m.due_at <= ?) due_count,
                       count(*) filter (where nullif(btrim(v.meaning), '') is not null and m.card_id is null) new_count,
                       count(*) filter (where nullif(btrim(v.meaning), '') is null) missing_count,
                       min(m.due_at) filter (where nullif(btrim(v.meaning), '') is not null and m.due_at > ?) next_due
                from student_vocabulary v left join student_vocabulary_memory m on m.card_id=v.id
                where v.student_id=? and (?::uuid is null or v.topic_id=?::uuid)
                """, now, now, studentId, topicId, topicId);
        // Mature/relearning cards first; new cards consume one shared daily allowance across topics.
        List<Entry> entries = jdbc.query(SELECT_CARD + """
                where v.student_id=? and (?::uuid is null or v.topic_id=?::uuid)
                  and nullif(btrim(v.meaning), '') is not null
                  and (m.due_at <= ? or (m.card_id is null and ? > 0))
                order by case when m.card_id is null then 1 else 0 end, m.due_at nulls last, v.created_at, v.id
                limit 50
                """, (rs, row) -> entry(rs), studentId, topicId, topicId, now, remaining);
        int newTaken = 0;
        var cards = new java.util.ArrayList<StudyCard>();
        for (Entry entry : entries) {
            if (entry.reviewCount() == 0 && newTaken++ >= remaining) continue;
            cards.add(view(entry, now.toInstant()));
        }
        return new VocabularyStudyResponse(VocabularyFsrsScheduler.DESIRED_RETENTION, DAILY_NEW_LIMIT, remaining,
                ((Number) counts.get("due_count")).intValue(), ((Number) counts.get("new_count")).intValue(),
                ((Number) counts.get("missing_count")).intValue(),
                counts.get("next_due") == null ? null : ((java.sql.Timestamp) counts.get("next_due")).toInstant().atOffset(ZoneOffset.UTC),
                now, cards);
    }

    @Transactional
    public StudyCard review(UUID studentId, UUID cardId, ReviewVocabularyCardRequest request) {
        // Serializes this student's reviews (including different cards/tabs) and daily new-card quota.
        if (jdbc.queryForList("select user_id from student_profiles where user_id=? for update", UUID.class, studentId).isEmpty()) {
            throw new ResourceNotFoundException("Không tìm thấy hồ sơ học viên.");
        }
        List<Entry> entries = jdbc.query(SELECT_CARD + " where v.id=? and v.student_id=? for update of v",
                (rs, row) -> entry(rs), cardId, studentId);
        if (entries.isEmpty()) throw new ResourceNotFoundException("Không tìm thấy từ vựng.");
        Entry before = entries.getFirst();
        Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        var previous = jdbc.queryForList("select card_id, student_id, rating, previous_review_count from student_vocabulary_reviews where id=?", request.reviewId());
        if (!previous.isEmpty()) {
            var log = previous.getFirst();
            if (!cardId.equals(log.get("card_id")) || !studentId.equals(log.get("student_id"))
                    || !request.rating().name().equals(log.get("rating"))
                    || request.expectedReviewCount() != ((Number) log.get("previous_review_count")).intValue()) {
                throw new ConflictException("Mã lượt ôn đã được dùng. Hãy tải lại phiên học.");
            }
            return view(before, now); // Network retry never schedules or logs a second time.
        }
        if (before.reviewCount() != request.expectedReviewCount()) {
            throw new ConflictException("Thẻ đã được ôn ở phiên khác. Hãy tải lại phiên học.");
        }
        if (before.card().meaning() == null || before.card().meaning().isBlank()) {
            throw new BusinessRuleException("Bổ sung nghĩa cho từ trước khi học flashcard.");
        }
        if (before.memory() != null && before.memory().getDue().isAfter(now)) {
            throw new ConflictException("Thẻ này chưa đến hạn ôn. Hãy tải lại phiên học.");
        }
        if (before.memory() == null && remainingNew(studentId, now) == 0) {
            throw new BusinessRuleException("Bạn đã học đủ 20 từ mới hôm nay. Các thẻ đến hạn vẫn có thể ôn.");
        }
        Card memory = memory(before, now);
        Double retrievability = scheduler.retrievability(memory, now);
        Card after = scheduler.review(memory, request.rating(), now);
        int lapses = before.lapseCount() + (memory.getState() == State.REVIEW && request.rating() == VocabularyReviewRating.AGAIN ? 1 : 0);
        jdbc.update("""
                insert into student_vocabulary_memory
                    (card_id, state, learning_step, stability, difficulty, due_at, last_review_at,
                     review_count, lapse_count, algorithm_version, desired_retention)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (card_id) do update set state=excluded.state, learning_step=excluded.learning_step,
                    stability=excluded.stability, difficulty=excluded.difficulty, due_at=excluded.due_at,
                    last_review_at=excluded.last_review_at, review_count=excluded.review_count,
                    lapse_count=excluded.lapse_count, algorithm_version=excluded.algorithm_version,
                    desired_retention=excluded.desired_retention
                """, cardId, after.getState().name(), after.getStep(), after.getStability(), after.getDifficulty(),
                utc(after.getDue()), utc(now), before.reviewCount() + 1, lapses,
                VocabularyFsrsScheduler.VERSION, VocabularyFsrsScheduler.DESIRED_RETENTION);
        jdbc.update("""
                insert into student_vocabulary_reviews
                    (id, card_id, student_id, rating, previous_review_count, reviewed_at,
                     previous_state, previous_stability, previous_difficulty, retrievability,
                     next_state, next_stability, next_difficulty, next_due_at, desired_retention, algorithm_version)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, request.reviewId(), cardId, studentId, request.rating().name(), before.reviewCount(), utc(now),
                before.memory() == null ? null : memory.getState().name(), memory.getStability(), memory.getDifficulty(), retrievability,
                after.getState().name(), after.getStability(), after.getDifficulty(), utc(after.getDue()),
                VocabularyFsrsScheduler.DESIRED_RETENTION, VocabularyFsrsScheduler.VERSION);
        // Legacy mastery and last_reviewed_at remain intact; FSRS has its own state/history.
        return view(new Entry(before.card(), after, before.reviewCount() + 1, lapses), now);
    }

    private int remainingNew(UUID studentId, Instant now) {
        var dayStart = now.atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate()
                .atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toOffsetDateTime();
        Integer used = jdbc.queryForObject("""
                select count(*) from student_vocabulary_reviews
                where student_id=? and previous_review_count=0 and reviewed_at>=?
                """, Integer.class, studentId, dayStart);
        return Math.max(0, DAILY_NEW_LIMIT - used);
    }

    private Entry entry(ResultSet rs) throws SQLException {
        String state = rs.getString("state");
        Card memory = state == null ? null : Card.builder().cardId(0).state(State.valueOf(state))
                .step((Integer) rs.getObject("learning_step")).stability(rs.getDouble("stability"))
                .difficulty(rs.getDouble("difficulty")).due(rs.getObject("due_at", OffsetDateTime.class).toInstant())
                .lastReview(rs.getObject("last_review_at", OffsetDateTime.class).toInstant()).build();
        return new Entry(StudentVocabularyApplicationService.card(rs), memory, rs.getInt("review_count"), rs.getInt("lapse_count"));
    }

    private StudyCard view(Entry entry, Instant now) {
        Card memory = memory(entry, now);
        var options = Arrays.stream(VocabularyReviewRating.values()).map(rating ->
                new ReviewOption(rating, utc(scheduler.review(memory, rating, now).getDue()))).toList();
        return new StudyCard(entry.card(), entry.memory() == null ? "NEW" : memory.getState().name(),
                entry.reviewCount(), memory.getStability(), memory.getDifficulty(), scheduler.retrievability(memory, now),
                entry.memory() == null ? null : utc(memory.getDue()), options);
    }

    private Card memory(Entry entry, Instant now) {
        return entry.memory() == null ? Card.builder().cardId(0).due(now).build() : entry.memory();
    }

    private OffsetDateTime utc(Instant time) { return time.atOffset(ZoneOffset.UTC); }
    private record Entry(VocabularyNotebookResponse.Card card, Card memory, int reviewCount, int lapseCount) {}
}
