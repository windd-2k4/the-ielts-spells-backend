package com.theieltsspells.testing;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.shared.application.TutorLearningContext;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

/** Header-only student authorization for Adaptive's own provenance; never returns questions/answers. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, noRollbackFor = com.theieltsspells.shared.application.ResourceNotFoundException.class)
public class TutorAdaptiveResources {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public record Source(UUID attemptId, UUID versionId) { }

    public void requireSources(UUID owner, List<Source> sources) {
        if (sources.isEmpty()) return;
        if (sources.size() > 1000) throw new com.theieltsspells.shared.application.ConflictException("Hồ sơ có quá nhiều nguồn cần kiểm tra; chưa thể mở ngữ cảnh an toàn.");
        var requested = sources.stream().map(s -> Map.of("attempt_id",s.attemptId(),"version_id",s.versionId())).toList();
        Integer allowed = jdbc.queryForObject("""
                select count(*) from jsonb_to_recordset(cast(? as jsonb)) requested(attempt_id uuid,version_id uuid)
                join test_attempts a on a.id=requested.attempt_id and a.test_version_id=requested.version_id
                join test_versions v on v.id=a.test_version_id join tests t on t.id=v.test_id
                left join test_assignments x on x.id=a.test_assignment_id
                where a.student_id=? and v.primary_skill::text='READING'
                  and a.status::text in ('SUBMITTED','GRADED','EXPIRED') and a.submitted_at is not null
                  and t.status::text='PUBLISHED' and coalesce(x.show_result_after_submit,true)
                  and (x.id is null or x.archived_at is null)
                  and (x.id is null or x.audience='SYSTEM' or exists(select 1 from enrollments e
                    where e.course_id=x.course_id and e.student_id=a.student_id and e.status::text='ACTIVE'))
                  and not exists(select 1 from test_attempts live join test_versions lv on lv.id=live.test_version_id
                    where live.student_id=a.student_id and lv.test_id=v.test_id and live.status::text='IN_PROGRESS')
                """, Integer.class,encode(requested),owner);
        if (allowed == null || allowed != sources.size()) throw TutorLearningContext.unavailable();
    }

    public boolean planAvailable(UUID owner, AdaptiveReadingPractice.PracticePlan plan, UUID course) {
        if (plan == null || plan.versionId() == null || plan.questionKeys() == null || plan.questionKeys().isEmpty()
                || plan.questionKeys().size() > 100 || plan.groupKey() == null) return false;
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from test_versions v join tests t on t.id=v.test_id
                  where v.id=? and v.primary_skill::text='READING' and t.status::text='PUBLISHED'
                  and t.current_published_version_id=v.id
                  and (?::uuid is null or exists(select 1 from enrollments e where e.course_id=?
                    and e.student_id=? and e.status::text='ACTIVE'))
                  and not exists(select 1 from test_attempts live join test_versions lv on lv.id=live.test_version_id
                    where live.student_id=? and lv.test_id=v.test_id and live.status::text='IN_PROGRESS')
                  and (select count(*) from test_version_questions q join test_version_question_groups g on g.id=q.group_id
                    where q.test_version_id=v.id and g.group_key=? and q.question_key in
                      (select jsonb_array_elements_text(cast(? as jsonb))))=?
                  and (select count(*) from test_version_questions q join test_version_question_groups g on g.id=q.group_id
                    where q.test_version_id=v.id and g.group_key=?)=?)
                """,Boolean.class,plan.versionId(),course,course,owner,owner,plan.groupKey(),encode(plan.questionKeys()),
                plan.questionKeys().size(),plan.groupKey(),plan.questionKeys().size()));
    }
    private String encode(Object value) {
        try { return json.writeValueAsString(value); }
        catch (Exception invalid) { throw new IllegalStateException("Cannot encode authorization references"); }
    }
}
