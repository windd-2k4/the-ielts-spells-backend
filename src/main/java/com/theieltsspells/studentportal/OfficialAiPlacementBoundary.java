package com.theieltsspells.studentportal;

import com.theieltsspells.shared.ai.OfficialAiAssessmentBoundary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.UUID;

@Service
public class OfficialAiPlacementBoundary implements OfficialAiAssessmentBoundary {
    private final JdbcTemplate jdbc;
    public OfficialAiPlacementBoundary(JdbcTemplate jdbc) {this.jdbc=jdbc;}
    @Override public boolean placement(UUID attemptId,UUID owner) {
        return jdbc.queryForObject("""
                select exists(select 1 from ai_official_placement_bindings where owner_id=? and attempt_id=?)
                or exists(select 1 from student_placement_tests where student_id=?
                and (? in (writing_t1_attempt_id,writing_t2_attempt_id,speaking_attempt_id)))
                """,Boolean.class,owner,attemptId,owner,attemptId);
    }
}
