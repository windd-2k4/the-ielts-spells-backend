package com.theieltsspells.studentportal.application;

import com.theieltsspells.adaptivelearning.ReadingGoalKnowledge;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
@RequiredArgsConstructor
public class StudentLearningGapService {
    private final JdbcTemplate jdbc;
    private final ReadingGoalKnowledge adaptive;
    public record Knowledge(String code, String name, String status, BigDecimal mastery, int evidenceCount) {}
    public record Gap(String bandStatus, String bandSource, UUID attemptId, BigDecimal readingBand,
                      String targetType, BigDecimal targetBand, BigDecimal gap,
                      LocalDate examDate, Long daysRemaining, String timeZone, List<Knowledge> weakestKnowledge) {}

    @Transactional(readOnly=true)
    public Gap get(UUID student) {
        var goal = jdbc.query("""
                select target_reading_band, planned_exam_date from public.student_profiles where user_id=?
                """, (rs,i) -> new Goal(rs.getBigDecimal(1), rs.getObject(2, LocalDate.class)), student)
                .stream().findFirst().orElse(new Goal(null,null));
        var verified = jdbc.query("""
                select attempt_id,reading_band from public.verified_placement_reading
                where student_id=? order by linked_at desc,placement_id desc limit 1
                """, (rs,i) -> new Band(rs.getObject(1, UUID.class),rs.getBigDecimal(2)), student)
                .stream().findFirst().orElse(new Band(null,null));
        var states = adaptive.forStudent(student).stream()
                .sorted(Comparator.comparing(s -> s.masteryProbability(),Comparator.nullsLast(Comparator.naturalOrder())))
                .map(s -> new Knowledge(s.componentCode(),s.componentName(),s.assessmentStatus(),
                        s.masteryProbability(),s.evidenceCount())).toList();
        return new Gap(verified.band == null ? "UNVERIFIED" : "VERIFIED",
                verified.band == null ? null : "BACKEND_VERIFIED_PLACEMENT_READING", verified.attempt,
                verified.band, "READING", goal.target,
                verified.band == null || goal.target == null ? null : goal.target.subtract(verified.band).max(BigDecimal.ZERO),
                goal.date, daysRemaining(goal.date, Clock.systemUTC()), "Asia/Ho_Chi_Minh", states);
    }
    static Long daysRemaining(LocalDate date, Clock clock) {
        return date == null ? null : Math.max(0,ChronoUnit.DAYS.between(
                LocalDate.now(clock.withZone(ZoneId.of("Asia/Ho_Chi_Minh"))),date));
    }
    private record Goal(BigDecimal target,LocalDate date) {}
    private record Band(UUID attempt,BigDecimal band) {}
}
