package com.theieltsspells.testing.application;

import com.theieltsspells.shared.ai.*;
import com.theieltsspells.shared.application.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import static com.theieltsspells.shared.ai.AiBusinessAccess.*;

@Service
public class AssessmentAiJobService implements AiAssessmentJobs {
    private final JdbcTemplate jdbc;
    private final OfficialAiAssessmentBoundary official;
    public AssessmentAiJobService(JdbcTemplate jdbc,OfficialAiAssessmentBoundary official) {this.jdbc=jdbc;this.official=official;}
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void register(UUID evaluationId,UUID attemptId,UUID owner,Kind kind,boolean forceSystem) {
        var feature=classify(attemptId,owner,kind,forceSystem,true);
        jdbc.update("""
                insert into ai_assessment_jobs(evaluation_id,attempt_id,owner_id,kind,feature,force_system,business_request_id)
                values (?,?,?,?,?,?,?) on conflict(evaluation_id) do update set attempt_id=excluded.attempt_id,owner_id=excluded.owner_id,
                kind=excluded.kind,feature=excluded.feature,force_system=excluded.force_system,business_request_id=excluded.business_request_id,created_at=now()
                """,evaluationId,attemptId,owner,kind.name(),feature.name(),forceSystem,UUID.randomUUID());
    }
    public Execution load(UUID evaluationId,UUID sourceId,Kind kind) {
        var rows=jdbc.query("select * from ai_assessment_jobs where evaluation_id=? and kind=?",(r,i)->new Execution(
                evaluationId,r.getObject("attempt_id",UUID.class),r.getObject("owner_id",UUID.class),BusinessFeature.valueOf(r.getString("feature")),
                r.getObject("business_request_id",UUID.class),kind,r.getBoolean("force_system")),evaluationId,kind.name());
        Execution execution;
        UUID attempt=kind==Kind.WRITING?jdbc.queryForObject("select attempt_id from test_attempt_responses where id=?",UUID.class,sourceId):sourceId;
        if(rows.isEmpty()) {
            UUID owner=jdbc.queryForObject("select student_id from test_attempts where id=?",UUID.class,attempt);
            // Historical jobs have no Personal authorization. Preserve conservative System classification.
            execution=new Execution(evaluationId,attempt,owner,classify(attempt,owner,kind,true,false),UUID.randomUUID(),kind,true);
        } else execution=rows.getFirst();
        if(!execution.attemptId().equals(attempt))throw new ConflictException("Ngữ cảnh tác vụ AI đã thay đổi.");
        requireCurrent(execution,false);return execution;
    }
    public void requireCurrent(Execution e,boolean lock) {
        var current=classify(e.attemptId(),e.owner(),e.kind(),e.forceSystem(),lock);
        if(current!=e.feature())throw new ConflictException("Nguồn đánh giá đã thay đổi. Vui lòng yêu cầu chấm lại theo ngữ cảnh hiện tại.");
        var ids=jdbc.queryForList("select business_request_id from ai_assessment_jobs where evaluation_id=?",UUID.class,e.evaluationId());
        if(!ids.isEmpty()&&!ids.getFirst().equals(e.businessRequestId()))throw new ConflictException("Tác vụ chấm đã được thay thế.");
    }
    public Call call(Execution e) {
        return new Call(e.owner(),e.feature(),e.businessRequestId(),e.kind()==Kind.WRITING?AiTaskType.WRITING:AiTaskType.SPEAKING,null,
                e.kind()==Kind.WRITING?Set.of(Data.ESSAY):Set.of(Data.TRANSCRIPT,Data.AUDIO),()->requireCurrent(e,false));
    }
    public BusinessFeature describe(UUID attemptId,UUID owner,Kind kind) {return classify(attemptId,owner,kind,false,false);}
    private BusinessFeature classify(UUID attemptId,UUID owner,Kind kind,boolean force,boolean lock) {
        var rows=jdbc.queryForList("""
                select a.test_assignment_id,a.attempt_origin,a.metadata,v.primary_skill::text skill
                from test_attempts a join test_versions v on v.id=a.test_version_id
                where a.id=? and a.student_id=?
                """+(lock?" for update of a":""),attemptId,owner);
        if(rows.isEmpty())throw new ResourceNotFoundException("Không tìm thấy bài làm của học viên.");
        var row=rows.getFirst();
        if(!kind.name().equals(row.get("skill")))throw new ConflictException("Tác vụ không đúng kỹ năng của bài làm.");
        if(official.placement(attemptId,owner)||Objects.toString(row.get("metadata"),"").contains("\"PLACEMENT\""))return BusinessFeature.OFFICIAL_PLACEMENT;
        if(force||row.get("test_assignment_id")!=null||!"SELF_PRACTICE".equals(row.get("attempt_origin")))return BusinessFeature.ASSIGNMENT_EVALUATION;
        return kind==Kind.WRITING?BusinessFeature.WRITING_SELF:BusinessFeature.SPEAKING_SELF;
    }
}
