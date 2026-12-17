package com.theieltsspells.adaptivelearning.application;

import com.theieltsspells.adaptivelearning.application.dto.AdaptiveJourneyDtos.*;
import com.theieltsspells.adaptivelearning.application.dto.AdaptiveKnowledgeGraphResponse;
import com.theieltsspells.adaptivelearning.domain.MasteryUpdatePolicy;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import com.theieltsspells.shared.web.PageResponse;
import com.theieltsspells.testing.AdaptiveReadingPractice;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.OffsetDateTime;
import java.util.*;

/** Student-owned projections; no admin counts, model editing, or alternative practice engine. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdaptiveJourneyService {
    private final JdbcTemplate jdbc;
    private final MasteryPolicies policies;
    private final AdaptiveLearningApplicationService adaptive;
    private final AdaptiveReadingPractice testing;
    private final AdaptiveRecommendationEngine engine;

    @Transactional
    public Journey refresh(UUID learner) {
        var profile = adaptive.synchronize(learner);
        var components = jdbc.query("""
                select component.code,component.name,component.description,component.skill::text,component.active
                from adaptive_knowledge_components component
                where component.skill='READING' and (component.active or exists(
                  select 1 from adaptive_learner_knowledge_states state where state.learner_id=? and state.component_code=component.code))
                order by component.name
                """, (rs, ignored) -> new Skill(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getBoolean(5)), learner);
        var relations = List.<AdaptiveKnowledgeGraphResponse.Relation>of();
        return new Journey(profile, adaptive.currentRecommendation(learner).orElse(null),
                new Graph(components, relations, MasteryUpdatePolicy.MASTERY_THRESHOLD, policies.activeVersion()),
                engine.priorities(learner),engine.dueReview(learner),weeklyProgress(learner));
    }

    private WeeklyProgress weeklyProgress(UUID learner) {
        var zone=java.time.ZoneId.of("Asia/Ho_Chi_Minh");
        var start=java.time.LocalDate.now(zone).with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY));
        var from=start.atStartOfDay(zone).toOffsetDateTime();
        var until=start.plusDays(7).atStartOfDay(zone).toOffsetDateTime();
        int graded=jdbc.queryForObject("select count(distinct attempt_id) from adaptive_learning_events where learner_id=? and occurred_at>=? and occurred_at<?",Integer.class,learner,from,until);
        int micro=jdbc.queryForObject("select count(*) from adaptive_recommendations where learner_id=? and status='COMPLETED' and completed_at>=? and completed_at<?",Integer.class,learner,from,until);
        return new WeeklyProgress(start,start.plusDays(6),graded,micro,zone.getId());
    }

    private static final String MISTAKES = """
            from adaptive_learning_events event
            cross join lateral jsonb_array_elements(event.payload->'evidence') evidence
            left join adaptive_question_knowledge_mappings explicit on explicit.test_version_id=(event.payload->>'testVersionId')::uuid
              and explicit.question_key=evidence->>'questionKey' and explicit.primary_mapping
            left join adaptive_question_type_mappings fallback on fallback.question_type=evidence->>'questionType'
            left join adaptive_knowledge_components component on component.code=coalesce(explicit.component_code,fallback.component_code)
            where event.learner_id=? and event.processed_at is not null
              and evidence->>'answered'='true' and evidence->>'correct'='false'
            """;

    public PageResponse<MistakeGroup> groups(UUID learner, String groupBy, int page, int size) {
        String key = groupExpression(groupBy);
        String label = switch (groupBy) {
            case "QUESTION_TYPE", "RECENT", "SKILL" -> key;
            case "ATTEMPT" -> "max(event.payload->>'title')";
            default -> "coalesce(max(component.name),'Chưa phân loại kiến thức')";
        };
        return page("select " + key + " group_key," + label + " label,count(*) mistake_count,max(event.occurred_at) latest_at "
                + MISTAKES + " group by " + key + " order by latest_at desc,group_key", List.of(learner), page, size,
                (rs, ignored) -> new MistakeGroup(rs.getString("group_key"), rs.getString("label"), rs.getLong("mistake_count"), rs.getObject("latest_at", OffsetDateTime.class)));
    }

    public PageResponse<Mistake> mistakes(UUID learner, String groupBy, String key, int page, int size) {
        return page("""
                select event.attempt_id,evidence->>'questionKey' question_key,evidence->>'questionType' question_type,
                  coalesce(explicit.component_code,fallback.component_code) component_code,component.name component_name,
                  event.payload->>'title' title,event.occurred_at
                """ + MISTAKES + " and " + groupExpression(groupBy) + "=? order by event.occurred_at desc,event.attempt_id,evidence->>'questionKey'",
                List.of(learner, key), page, size, (rs, ignored) -> new Mistake(rs.getObject("attempt_id", UUID.class), rs.getString("question_key"),
                        rs.getString("question_type"), rs.getString("component_code"), rs.getString("component_name"), rs.getString("title"), rs.getObject("occurred_at", OffsetDateTime.class)));
    }

    public AdaptiveReadingPractice.QuestionReview review(UUID learner, UUID attempt, String questionKey) {
        Integer count = jdbc.queryForObject("select count(*) " + MISTAKES + " and event.attempt_id=? and evidence->>'questionKey'=?", Integer.class, learner, attempt, questionKey);
        if (count == null || count == 0) throw new ResourceNotFoundException("Không tìm thấy lỗi sai trong bằng chứng của bạn");
        // Testing rechecks current ownership, enrollment, and result/solution visibility.
        return testing.review(attempt, learner, questionKey);
    }

    private String groupExpression(String groupBy) {
        return switch (groupBy) {
            case "QUESTION_TYPE" -> "evidence->>'questionType'";
            case "ATTEMPT" -> "event.attempt_id::text";
            case "RECENT" -> "(event.occurred_at at time zone 'Asia/Ho_Chi_Minh')::date::text";
            case "SKILL" -> "coalesce(component.skill::text,'READING')";
            default -> "coalesce(component.code,'UNMAPPED')";
        };
    }

    private <T> PageResponse<T> page(String sql, List<Object> args, int page, int size, RowMapper<T> mapper) {
        int current = Math.max(0, page), limit = Math.max(1, Math.min(size, 50));
        Long count = jdbc.queryForObject("select count(*) from (" + sql + ") journey_rows", Long.class, args.toArray());
        long total = count == null ? 0 : count; int pages = (int) Math.ceil((double) total / limit);
        var values = new ArrayList<>(args); values.add(limit); values.add((long) current * limit);
        return new PageResponse<>(jdbc.query(sql + " limit ? offset ?", mapper, values.toArray()), current, limit, total, pages, current == 0, current + 1 >= pages);
    }
}
