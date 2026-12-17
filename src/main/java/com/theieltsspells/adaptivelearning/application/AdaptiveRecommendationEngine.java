package com.theieltsspells.adaptivelearning.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.adaptivelearning.application.dto.RecommendationReason;
import com.theieltsspells.adaptivelearning.domain.AssessmentRules;
import com.theieltsspells.adaptivelearning.domain.MasteryKernel;
import com.theieltsspells.adaptivelearning.domain.RecommendationPriority;
import com.theieltsspells.shared.application.ConflictException;
import com.theieltsspells.shared.application.ReadingAttemptGradedEvent;
import com.theieltsspells.testing.AdaptiveReadingPractice;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service @RequiredArgsConstructor @Transactional(readOnly=true)
public class AdaptiveRecommendationEngine {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final MasteryPolicies mastery;
    private final AdaptiveEvidenceProjection projection;
    private final AssessmentPolicy assessment;
    private final RecommendationPolicies policies;
    private final AdaptiveReadingPractice testing;
    private final com.theieltsspells.academic.application.AcademicMembershipService memberships;
    @org.springframework.beans.factory.annotation.Value("${app.adaptive-learning.enabled:true}")
    private boolean enabled;
    @org.springframework.beans.factory.annotation.Value("${app.adaptive-learning.override-max-days:30}")
    private int overrideMaxDays;
    private static final ZoneId ZONE=ZoneId.of("Asia/Ho_Chi_Minh");
    public record Selection(String status,String policyVersion,List<RecommendationReason.Skipped> skippedContent) { }
    private record Mapping(UUID id,String component,String title,String type,UUID target,String href) { }
    private record Ranked(String code,String name,MasteryKernel.State state,double support,int days,RecommendationPriority.Score score) { }
    /** Uses the automatic engine ranking, including reached knowledge for progress. */
    @Transactional
    public List<RecommendationReason> priorities(UUID learner) {
        return rank(learner,true).stream().map(r->reason(r,List.of(),null)).toList();
    }
    @Transactional
    public List<String> dueReview(UUID learner) {
        var policy=policies.active();
        return rank(learner,true).stream().filter(r->r.score().reviewBonus()>0 && r.days()>=policy.reviewAfterDays()).map(Ranked::code).toList();
    }
    public Selection selection(UUID learner) {
        if(!enabled) return new Selection("DISABLED",policies.version(),List.of());
        return jdbc.query("select status,policy_version,skipped::text from adaptive_recommendation_runs where learner_id=?",
                (rs,i)->new Selection(rs.getString(1),rs.getString(2),readSkips(rs.getString(3))),learner)
                .stream().findFirst().orElse(new Selection("NO_EVIDENCE",policies.version(),List.of()));
    }

    @Transactional
    public void refresh(UUID learner,UUID sourceAttempt,String source,UUID actor) {
        lock(learner);
        if(!enabled) { outcome(learner,"DISABLED",List.of()); return; }
        boolean locked=Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from adaptive_recommendation_overrides where learner_id=? and cancelled_at is null and locked_until>now())",Boolean.class,learner));
        if(locked) { outcome(learner,"LOCKED",List.of()); return; }
        if(Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from adaptive_recommendations where learner_id=? and status='ACTIVE' and practice_attempt_id is not null)",Boolean.class,learner))) {
            outcome(learner,"READY",List.of()); return;
        }
        String refreshKey=refreshKey(learner);
        if("AUTOMATIC".equals(source) && Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select 1 from adaptive_recommendation_runs where learner_id=? and refresh_key=? and status<>'LOCKED')",
                Boolean.class,learner,refreshKey))) return;
        var ranked=rank(learner);
        var skipped=new ArrayList<RecommendationReason.Skipped>();
        for(var candidate:ranked) {
            var mappings=mappings(candidate.code());
            if(mappings.isEmpty()) skipped.add(new RecommendationReason.Skipped(candidate.code(),null,"NO_ACTIVE_MAPPING"));
            for(var mapping:mappings) {
                var plan=plan(learner,mapping);
                if(plan==null) { skipped.add(new RecommendationReason.Skipped(candidate.code(),mapping.id(),"NO_PUBLISHED_MAPPED_GROUP")); continue; }
                var reason=reason(candidate,skipped,null);
                save(learner,sourceAttempt,mapping,plan,reason,source,actor);
                outcome(learner,"READY",skipped); return;
            }
        }
        supersede(learner);
        String status=ranked.isEmpty() ? evidenceCount(learner)==0 ? "NO_EVIDENCE" : "NO_PRIORITY" : "NO_CONTENT";
        outcome(learner,status,skipped);
    }

    private int evidenceCount(UUID learner) {
        return jdbc.queryForObject("select count(*) from adaptive_learning_events where learner_id=?",Integer.class,learner);
    }

    private List<Ranked> rank(UUID learner) { return rank(learner,false); }
    private List<Ranked> rank(UUID learner,boolean includeReached) {
        var policy=policies.active();
        var numeric=mastery.get("weighted-average-v2");
        var values=projection.states(learner);
        var names=new HashMap<String,String>();
        jdbc.query("select code,name from adaptive_knowledge_components where active and skill='READING'",(RowCallbackHandler)rs->names.put(rs.getString(1),rs.getString(2)));
        var result=new ArrayList<Ranked>();
        values.forEach(v->{
            String code=v.code();
            if(!names.containsKey(code) || v.state().count()<2) return;
            int days=(int)Math.max(0,ChronoUnit.DAYS.between(v.seen().atZoneSameInstant(ZONE).toLocalDate(),LocalDate.now(ZONE)));
            double impact=v.types().entrySet().stream().mapToDouble(e->policy.typeImpacts().getOrDefault(e.getKey(),policy.defaultImpact())*e.getValue()).sum()/v.types().values().stream().mapToInt(i->i).sum();
            var score=RecommendationPriority.score(policy,v.state().mastery().doubleValue(),v.state().count(),assessment.confirmation(),days,impact);
            if(includeReached || score.total()>0) result.add(new Ranked(code,names.get(code),v.state(),MasteryKernel.support(numeric,v.state()).doubleValue(),days,score));
        });
        result.sort(Comparator.comparingDouble((Ranked r)->r.score().total()).reversed().thenComparing(Ranked::code));
        return result;
    }

    private List<Mapping> mappings(String code) {
        return jdbc.query("select id,component_code,title,target_type,target_id,href from adaptive_content_mappings where component_code=? and active order by priority desc,created_at,id",
                (rs,i)->new Mapping(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),rs.getString(4),rs.getObject(5,UUID.class),rs.getString(6)),code);
    }

    private AdaptiveReadingPractice.PracticePlan plan(UUID learner,Mapping mapping) {
        if(!Set.of("PRACTICE_FILTER","TEST_VERSION").contains(mapping.type())) return null;
        List<UUID> versions;
        try { versions=testing.resolveVersions(learner,mapping.type(),mapping.target(),mapping.href()); }
        catch(ConflictException e) { return null; }
        for(UUID version:versions) {
            var explicit=new HashMap<String,String>();
            jdbc.query("select question_key,component_code from adaptive_question_knowledge_mappings where test_version_id=? and primary_mapping",(RowCallbackHandler)rs->explicit.put(rs.getString(1),rs.getString(2)),version);
            var fallback=new HashMap<String,String>();
            jdbc.query("select question_type,component_code from adaptive_question_type_mappings",(RowCallbackHandler)rs->fallback.put(rs.getString(1),rs.getString(2)));
            var keys=new HashSet<String>();
            for(var q:testing.questions(version)) if(mapping.component().equals(explicit.getOrDefault(q.key(),fallback.get(q.type())))) keys.add(q.key());
            var plan=testing.groupPlan(version,keys);
            if(plan!=null) return plan;
        }
        return null;
    }

    private RecommendationReason reason(Ranked r,List<RecommendationReason.Skipped> skipped,String teacherReason) {
        return new RecommendationReason(r.code(),r.name(),r.state().mastery(),java.math.BigDecimal.valueOf(r.support()),AssessmentRules.supportLevel(r.support()),
                r.state().count(),AssessmentRules.status(r.state().count(),assessment.confirmation()),r.days(),r.score().reviewBonus()>0 ? "REACHED_THRESHOLD_SPACED_REVIEW" : null,
                r.score().weakness(),r.score().impact(),r.score().reviewBonus(),r.score().explorationBonus(),r.score().total(),policies.version(),"weighted-average-v2",List.copyOf(skipped),teacherReason);
    }

    private UUID save(UUID learner,UUID attempt,Mapping mapping,AdaptiveReadingPractice.PracticePlan plan,RecommendationReason reason,String source,UUID actor) {
        var same=jdbc.queryForList("""
                select id from adaptive_recommendations where learner_id=? and status='ACTIVE' and content_mapping_id=?
                  and reason_details=cast(? as jsonb) and practice_plan=cast(? as jsonb) and decision_source=?
                """,UUID.class,learner,mapping.id(),json(reason),json(plan),source);
        if(!same.isEmpty()) return same.getFirst();
        supersede(learner);
        UUID id=UUID.randomUUID();
        jdbc.update("""
                insert into adaptive_recommendations(id,learner_id,component_code,content_mapping_id,source_attempt_id,title,href,reason,
                  duration_minutes,mastery_at_decision,confidence_at_decision,model_version,decision_source,created_by,
                  assessment_policy_version,confirmation_evidence_threshold,evidence_count_at_decision,reason_details,recommendation_policy_version,practice_plan)
                values(?,?,?,?,?,?,?,'',?,?,?,?,?,?,?,?,?,cast(? as jsonb),?,cast(? as jsonb))
                """,id,learner,mapping.component(),mapping.id(),attempt,mapping.title(),"/student/journey?view=practice",
                plan.durationMinutes(),reason.mastery(),reason.evidenceSupportScore(),reason.masteryVersion(),source,actor,
                assessment.version(),assessment.confirmation(),reason.evidenceCount(),json(reason),policies.version(),json(plan));
        return id;
    }

    @Transactional
    public UUID override(UUID learner,UUID mappingId,UUID course,UUID actor,String explanation,OffsetDateTime until) {
        lock(learner);
        if(!enabled) throw new ConflictException("Học tập thích ứng đang tạm tắt");
        if(course==null || !memberships.hasActiveEnrollment(course,learner)) throw new ConflictException("Học viên không thuộc khóa học đang hoạt động");
        if(explanation==null || explanation.isBlank()) throw new ConflictException("Cần lý do ghi đè");
        OffsetDateTime now=OffsetDateTime.now();
        if(overrideMaxDays<1) throw new IllegalStateException("override-max-days must be positive");
        if(until!=null && until.isAfter(now.plusDays(overrideMaxDays))) throw new ConflictException("Thời hạn khóa tối đa "+overrideMaxDays+" ngày");
        if(until==null || !until.isAfter(now)) throw new ConflictException("Thời hạn khóa phải ở tương lai");
        if(Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from adaptive_recommendation_overrides where learner_id=? and cancelled_at is null and locked_until>now())",Boolean.class,learner))) throw new ConflictException("Cần hủy ghi đè đang khóa trước khi tạo mới");
        Mapping mapping=jdbc.query("select id,component_code,title,target_type,target_id,href from adaptive_content_mappings where id=? and active",(rs,i)->new Mapping(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),rs.getString(4),rs.getObject(5,UUID.class),rs.getString(6)),mappingId).stream().findFirst().orElseThrow(()->new ConflictException("Học liệu không hoạt động"));
        var candidate=rank(learner,true).stream().filter(r->r.code().equals(mapping.component())).findFirst().orElseThrow(()->new ConflictException("Kiến thức cần ít nhất hai bằng chứng và ưu tiên luyện/ôn phù hợp"));
        var plan=plan(learner,mapping);
        if(plan==null) throw new ConflictException("Chưa có nhóm câu đã xuất bản và ánh xạ phù hợp");
        var source=jdbc.queryForList("select attempt_id from adaptive_learning_events where learner_id=? order by occurred_at desc,attempt_id desc limit 1",UUID.class,learner).getFirst();
        UUID recommendation=save(learner,source,mapping,plan,reason(candidate,List.of(),explanation.trim()),"MANUAL",actor);
        UUID id=UUID.randomUUID();
        jdbc.update("insert into adaptive_recommendation_overrides(id,learner_id,component_code,recommendation_id,course_id,created_by,reason,locked_until) values(?,?,?,?,?,?,?,?)",id,learner,mapping.component(),recommendation,course,actor,explanation.trim(),until);
        audit(actor,"OVERRIDE",id,explanation);
        outcome(learner,"LOCKED",List.of()); return id;
    }

    public List<Map<String,Object>> overrides(UUID learner,UUID course) {
        return jdbc.queryForList("select o.id,o.component_code,o.recommendation_id,o.created_by,o.created_at,o.reason,o.locked_until,o.cancelled_at,o.cancelled_by,o.cancellation_reason,creator.full_name creator_name,canceller.full_name canceller_name from adaptive_recommendation_overrides o left join profiles creator on creator.id=o.created_by left join profiles canceller on canceller.id=o.cancelled_by where o.learner_id=? and o.course_id=? order by o.created_at desc,o.id",learner,course);
    }

    @Transactional public void cancel(UUID learner,UUID course,UUID id,UUID actor,String reason) {
        lock(learner);
        int changed=jdbc.update("update adaptive_recommendation_overrides set cancelled_at=now(),cancelled_by=?,cancellation_reason=? where id=? and learner_id=? and course_id=? and cancelled_at is null and locked_until>now()",actor,reason.trim(),id,learner,course);
        if(changed==0) throw new ConflictException("Ghi đè không thuộc khóa này hoặc đã hết hiệu lực");
        audit(actor,"CANCEL_OVERRIDE",id,reason);
        // Cancel the still-active manual decision. A started attempt remains accessible and can finish.
        jdbc.update("update adaptive_recommendations set status='SUPERSEDED',updated_at=now() where id=(select recommendation_id from adaptive_recommendation_overrides where id=?) and status='ACTIVE'",id);
        var source=jdbc.queryForList("select attempt_id from adaptive_learning_events where learner_id=? order by occurred_at desc,attempt_id desc limit 1",UUID.class,learner);
        if(!source.isEmpty()) refresh(learner,source.getFirst(),"AUTOMATIC",null);
    }

    private void audit(UUID actor,String action,UUID id,String reason) {
        jdbc.update("insert into adaptive_model_audit(actor_id,action,object_type,object_key,summary) values(?,?,'OVERRIDE',?,?)",actor,action,id.toString(),reason.trim());
    }
    private void outcome(UUID learner,String status,List<RecommendationReason.Skipped> skipped) {
        jdbc.update("""
                insert into adaptive_recommendation_runs(learner_id,status,policy_version,skipped,refresh_key)
                values(?,?,?,cast(? as jsonb),?) on conflict(learner_id) do update set status=excluded.status,
                 policy_version=excluded.policy_version,skipped=excluded.skipped,refresh_key=excluded.refresh_key,evaluated_at=now()
                where (adaptive_recommendation_runs.status,adaptive_recommendation_runs.policy_version,adaptive_recommendation_runs.skipped,adaptive_recommendation_runs.refresh_key)
                 is distinct from (excluded.status,excluded.policy_version,excluded.skipped,excluded.refresh_key)
                """,learner,status,policies.version(),json(skipped),refreshKey(learner));
    }
    private String refreshKey(UUID learner) {
        String active=jdbc.queryForObject("select coalesce(max(id::text || ':' || coalesce(practice_attempt_id::text,'')),'') from adaptive_recommendations where learner_id=? and status='ACTIVE'",String.class,learner);
        return active+":"+projection.selectionKey(learner)+":"+policies.version()+":"+assessment.version()+":"+assessment.confirmation()+":"+LocalDate.now(ZONE);
    }
    public int overrideMaximumDays() { return overrideMaxDays; }
    private void supersede(UUID learner) { jdbc.update("update adaptive_recommendations set status='SUPERSEDED',updated_at=now() where learner_id=? and status='ACTIVE'",learner); }
    private void lock(UUID learner) { jdbc.query("select pg_advisory_xact_lock(hashtextextended(?,0))",(RowCallbackHandler)rs->{},learner.toString()); }
    private String json(Object v) { try { return mapper.writeValueAsString(v); } catch(Exception e) { throw new IllegalStateException(e); } }
    private <T> T read(String v,Class<T> type) { try { return mapper.readValue(v,type); } catch(Exception e) { throw new IllegalStateException(e); } }
    private List<RecommendationReason.Skipped> readSkips(String v) { try { return mapper.readValue(v,new com.fasterxml.jackson.core.type.TypeReference<>(){}); } catch(Exception e) { throw new IllegalStateException(e); } }
}
