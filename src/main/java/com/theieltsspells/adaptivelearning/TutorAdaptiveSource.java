package com.theieltsspells.adaptivelearning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.adaptivelearning.application.*;
import com.theieltsspells.adaptivelearning.application.dto.AdaptiveLearnerProfileResponse.KnowledgeState;
import com.theieltsspells.shared.application.TutorLearningContext.*;
import com.theieltsspells.testing.AdaptiveReadingPractice;
import com.theieltsspells.testing.TutorAdaptiveResources;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;
import static com.theieltsspells.shared.application.TutorLearningContext.unavailable;

/** Adaptive owns these reads and all numerical policies. No refresh, synchronize, accept or start calls. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, noRollbackFor = com.theieltsspells.shared.application.ResourceNotFoundException.class)
public class TutorAdaptiveSource {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final AdaptiveLearningApplicationService service;
    private final TutorAdaptiveResources resources;
    private final MasteryPolicies mastery;
    private final AssessmentPolicy assessment;
    private final RecommendationPolicies recommendations;
    @org.springframework.beans.factory.annotation.Value("${app.adaptive-learning.enabled:true}") private boolean enabled;

    public record Component(String code,String name,String description,BigDecimal mastery,String assessmentStatus,
                            int evidenceCount,int correctCount,BigDecimal evidenceSupport,String supportKind,
                            String supportLevel,boolean thresholdReached,int confirmationThreshold,String modelVersion,
                            OffsetDateTime assessedAt,List<String> questionTypeMappings) { }
    public record Relation(String from,String to,String type) { }
    public record Recommendation(UUID id,String componentCode,String title,String status,String decisionSource,
                                 BigDecimal masteryAtDecision,int evidenceAtDecision,Double priority,
                                 Map<String,Double> factors,String policyVersion,String modelVersion,String officialReason,
                                 String teacherReason,OffsetDateTime createdAt,int questions,Integer suggestedMinutes,String href) { }
    public record Adaptive(boolean enabled,String skill,String selectedComponent,int componentTotal,boolean componentsTruncated,
                           List<Component> components,int sourceAttempts,OffsetDateTime lastEvidenceAt,
                           List<Relation> relationships,boolean relationshipsTruncated,String graphRole,
                           Recommendation recommendation,String recommendationStatus,String revision,
                           Map<String,Object> numericPolicy,List<String> provenance,List<String> limitations) { }
    private record Header(String code,String name,String description) { }

    public static boolean supports(Ref ref) { return ref!=null&&Set.of(Type.ADAPTIVE_PROFILE,Type.KNOWLEDGE_COMPONENT,Type.ADAPTIVE_RECOMMENDATION).contains(ref.type()); }
    public List<Option> options(UUID owner) {
        var result=new ArrayList<Option>();result.add(new Option(new Ref(Type.ADAPTIVE_PROFILE,owner,null,null),"Học tập thích ứng · Reading"));
        return result;
    }
    public List<Option> components(UUID owner) {
        requireOwner(owner);
        return jdbc.query("select code,name from adaptive_knowledge_components where active and skill::text='READING' order by code limit 100",
                (rs,i)->new Option(new Ref(Type.KNOWLEDGE_COMPONENT,owner,rs.getString(1),null),rs.getString(2)),new Object[]{});
    }
    private void requireOwner(UUID owner) {
        if(!Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from student_profiles where user_id=?)",Boolean.class,owner))) throw unavailable();
    }
    private void reference(UUID owner,Ref ref) {
        requireOwner(owner);
        if(ref.testVersionId()!=null) throw unavailable();
        if(ref.type()!=Type.ADAPTIVE_RECOMMENDATION&&ref.resourceId()!=null&&!ref.resourceId().equals(owner)) throw unavailable();
        if(ref.type()==Type.ADAPTIVE_PROFILE&&ref.questionKey()!=null&&!ref.questionKey().equals("READING")) throw unavailable();
        if(ref.type()==Type.KNOWLEDGE_COMPONENT&&jdbc.queryForObject("select count(*) from adaptive_knowledge_components where code=? and active and skill::text='READING'",Integer.class,ref.questionKey())!=1) throw unavailable();
        if(ref.type()==Type.ADAPTIVE_RECOMMENDATION&&jdbc.queryForObject("select count(*) from adaptive_recommendations r join adaptive_knowledge_components c on c.code=r.component_code where r.id=? and r.learner_id=? and r.status='ACTIVE' and c.active and c.skill::text='READING' and (?::text is null or r.component_code=?)",Integer.class,ref.resourceId(),owner,ref.questionKey(),ref.questionKey())!=1) throw unavailable();
    }
    /** Batch authorization + revision are used for live checks; no mastery/graph DTO construction. */
    public void authorize(UUID owner,Ref ref) {
        reference(owner,ref);
        var sources=jdbc.query("select distinct attempt_id,(payload->>'testVersionId')::uuid version_id from adaptive_learning_events where learner_id=? order by attempt_id,version_id limit 1001",
                (rs,i)->new TutorAdaptiveResources.Source(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class)),owner);
        if(sources.size()>1000) throw new com.theieltsspells.shared.application.CodedApiException(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY,"CONTEXT_TOO_LARGE","Hồ sơ vượt giới hạn 1.000 nguồn cần xác minh; chưa thể mở ngữ cảnh an toàn.");
        if(sources.stream().anyMatch(s->s.attemptId()==null||s.versionId()==null))throw unavailable();
        if(sources.isEmpty()&&Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from adaptive_learner_knowledge_states where learner_id=? and evidence_count>0)",Boolean.class,owner)))throw unavailable();
        resources.requireSources(owner,sources);
        if(ref.type()==Type.ADAPTIVE_RECOMMENDATION&&!available(owner,ref.resourceId())) throw unavailable();
    }
    public String revision(UUID owner) {
        return revision(owner,new Ref(Type.ADAPTIVE_PROFILE,owner,null,null));
    }
    /** Read the validated existing decision plan; do not refresh, accept, rank or start it here. */
    public AdaptiveReadingPractice.PracticePlan practicePlan(UUID owner,UUID recommendation) {
        authorize(owner,new Ref(Type.ADAPTIVE_RECOMMENDATION,recommendation,null,null));
        var value=jdbc.queryForObject("select practice_plan::text from adaptive_recommendations where id=? and learner_id=? and status='ACTIVE'",String.class,recommendation,owner);
        var result=plan(value);if(result==null)throw unavailable();return result;
    }
    public String revision(UUID owner,Ref ref) {
        String scope=ref.type()==Type.ADAPTIVE_PROFILE?null:ref.questionKey();
        // Scalar fingerprint; PostgreSQL returns no graph, learner history, questions or answer text.
        return jdbc.queryForObject("""
                with scope as (select c.code from adaptive_knowledge_components c
                  left join adaptive_learner_knowledge_states s on s.component_code=c.code and s.learner_id=?
                  where c.active and c.skill::text='READING' and (?::text is null or c.code=?)
                  order by case when s.evidence_count>0 then 0 else 1 end,c.code limit 6)
                select encode(sha256(convert_to(concat_ws('|',
                  (select string_agg((to_jsonb(s)-'updated_at')::text,'|' order by component_code) from adaptive_learner_knowledge_states s where learner_id=? and component_code in (select code from scope)),
                  (select string_agg(e.id::text||(e.processed_at is not null)::text||e.payload::text,'|' order by e.id) from adaptive_learning_events e where learner_id=?),
                  (select string_agg((to_jsonb(r)-'updated_at'-'accepted_at')::text,'|' order by id) from adaptive_recommendations r where learner_id=? and status='ACTIVE'),
                  (select string_agg(c::text,'|' order by code) from adaptive_knowledge_components c where code in (select code from scope)),
                  (select count(*)::text from adaptive_knowledge_components where active and skill::text='READING'),
                  (select string_agg(k::text,'|' order by prerequisite_code,target_code,relation_type) from
                    (select r.* from adaptive_knowledge_relations r
                      join adaptive_knowledge_components a on a.code=r.prerequisite_code and a.active and a.skill::text='READING'
                      join adaptive_knowledge_components b on b.code=r.target_code and b.active and b.skill::text='READING'
                      where ?::text is not null and (r.prerequisite_code=? or r.target_code=?) order by 1,2,3 limit 9) k),
                  (select string_agg(m::text,'|' order by id) from adaptive_content_mappings m where id in
                    (select content_mapping_id from adaptive_recommendations where learner_id=? and status='ACTIVE')),
                  (select string_agg(m::text,'|' order by question_type) from adaptive_question_type_mappings m where component_code in (select code from scope)),
                  (select status||policy_version from adaptive_recommendation_runs where learner_id=?),?,?,?,?),'UTF8')),'hex')
                """,String.class,owner,scope,scope,owner,owner,owner,scope,scope,scope,owner,owner,mastery.activeVersion(),assessment.version(),recommendations.version(),enabled);
    }
    public Context resolve(UUID owner,Ref input) {
        authorize(owner,input);
        String selected=input.type()==Type.KNOWLEDGE_COMPONENT?input.questionKey():null;
        if(input.type()==Type.ADAPTIVE_RECOMMENDATION) selected=jdbc.queryForObject("select component_code from adaptive_recommendations where id=? and learner_id=?",String.class,input.resourceId(),owner);
        var headers=jdbc.query("select code,name,coalesce(description,'') from adaptive_knowledge_components where active and skill::text='READING' order by code",(rs,i)->new Header(rs.getString(1),rs.getString(2),rs.getString(3)));
        final String scope=selected;
        var states=enabled?service.readingGoalKnowledge(owner):List.<KnowledgeState>of();
        var components=new ArrayList<Component>();
        for(var h:headers.stream().filter(h->scope==null||h.code().equals(scope)).sorted(Comparator.comparingInt((Header h)->states.stream().anyMatch(s->s.componentCode().equals(h.code())&&s.evidenceCount()>0)?0:1).thenComparing(Header::code)).limit(scope==null?6:1).toList()) {
            var s=states.stream().filter(v->v.componentCode().equals(h.code())).findFirst().orElse(null);
            var mappings=jdbc.queryForList("select question_type from adaptive_question_type_mappings where component_code=? order by question_type limit 8",String.class,h.code());
            components.add(new Component(h.code(),h.name(),h.description(),s==null?null:s.masteryProbability(),s==null?"UNASSESSED":s.assessmentStatus(),
                    s==null?0:s.evidenceCount(),s==null?0:s.correctCount(),s==null?null:s.confidence(),"EVIDENCE_SUPPORT_NOT_CALIBRATED",
                    s==null?"LOW":s.evidenceSupportLevel(),s!=null&&s.thresholdReached(),assessment.confirmation(),s==null?null:s.modelVersion(),s==null?null:s.lastEvidenceAt(),mappings));
        }
        List<Relation> relations=scope==null?List.of():jdbc.query("""
                select r.prerequisite_code,r.target_code,r.relation_type from adaptive_knowledge_relations r
                join adaptive_knowledge_components a on a.code=r.prerequisite_code and a.active and a.skill::text='READING'
                join adaptive_knowledge_components b on b.code=r.target_code and b.active and b.skill::text='READING'
                where r.prerequisite_code=? or r.target_code=? order by 1,2,3 limit 9
                """,(rs,i)->new Relation(rs.getString(1),rs.getString(2),rs.getString(3)),scope,scope);
        var rec=enabled?service.currentRecommendation(owner).orElse(null):null;
        Recommendation recommendation=null;String recStatus=enabled?service.selection(owner).status():"DISABLED";
        if(rec!=null&&(scope==null||rec.componentCode().equals(scope))) {
            boolean valid=available(owner,rec.id());recStatus=valid?"READY":"UNAVAILABLE";
            if(valid) {
                var meta=jdbc.queryForMap("select decision_source,practice_plan::text plan from adaptive_recommendations where id=? and learner_id=?",rec.id(),owner);
                var plan=plan((String)meta.get("plan"));var reason=rec.reasonDetails();
                recommendation=new Recommendation(rec.id(),rec.componentCode(),rec.title(),"ACTIVE",Objects.toString(meta.get("decision_source"),"AUTOMATIC"),rec.masteryProbability(),rec.evidenceCount(),
                        reason==null?null:reason.priorityScore(),reason==null?Map.of():Map.of("weakness",reason.weakness(),"impact",reason.impactWeight(),"review",reason.reviewBonus(),"exploration",reason.explorationBonus()),
                        reason==null?null:reason.policyVersion(),reason==null?null:reason.masteryVersion(),Objects.toString(rec.reason(),""),reason==null?null:reason.teacherReason(),rec.createdAt(),plan.questionKeys().size(),plan.durationMinutes(),"/student/journey?view=practice");
            }
        } else if(rec!=null) recStatus="NO_RECOMMENDATION_FOR_COMPONENT";
        int sourceCount=jdbc.queryForObject("select count(distinct attempt_id) from adaptive_learning_events where learner_id=?",Integer.class,owner);
        var last=jdbc.queryForObject("select max(occurred_at) from adaptive_learning_events where learner_id=?",OffsetDateTime.class,owner);
        var limits=List.of("Hiện chỉ hỗ trợ Reading. Thiếu bằng chứng không đồng nghĩa năng lực yếu; mastery không phải accuracy hoặc band IELTS.",
                "Evidence support là thước đo hỗ trợ bằng chứng chưa hiệu chuẩn, không phải xác suất đúng hay độ tin cậy thống kê.",
                "Số nguồn/thời điểm là phạm vi hồ sơ Reading; số evidence từng KC lấy từ trạng thái do Adaptive sở hữu. Chưa suy diễn độ bao phủ cả kỹ năng.",
                "Quan hệ kiến thức chỉ có vai trò mô tả; hiện không khóa bài hoặc ảnh hưởng thứ tự recommendation.",
                "Tối đa 6 KC tổng quan, một KC chi tiết, 8 quan hệ và một recommendation. Hãy chọn KC để xem phạm vi nhỏ hơn.",
                "Mapping dạng câu là cấu hình hiện tại, không đồng nhất KC với thống kê dạng câu của báo cáo cá nhân.",
                "Lý do/priority lấy từ quyết định đã lưu; dữ liệu mastery hiện tại có thể mới hơn thời điểm quyết định. Không xếp hạng lại bằng AI.",
                "Thời lượng kế hoạch là gợi ý của bài luyện, không phải thời gian đo được. AI có thể gợi ý kế hoạch bằng văn bản; không tự lưu, giao bài hoặc tạo phiên luyện.");
        Map<String,Object> policy=Map.of("masteryVersion",mastery.activeVersion(),"parameters",mastery.active(),"assessmentVersion",assessment.version(),"recommendationVersion",recommendations.version());
        Ref ref=new Ref(input.type(),input.type()==Type.ADAPTIVE_RECOMMENDATION?input.resourceId():owner,selected,null);
        var dto=new Adaptive(enabled,"READING",selected,headers.size(),scope==null&&headers.size()>6,List.copyOf(components),sourceCount,last,relations.stream().limit(8).toList(),relations.size()>8,
                "DESCRIPTIVE_ONLY_NOT_USED_IN_RANKING",recommendation,recStatus,revision(owner,ref),policy,List.of("Adaptive: hồ sơ năng lực và sổ bằng chứng của chính bạn","Lý do, phiên bản và kế hoạch của quyết định đề xuất đã lưu","Nguồn bài làm và quyền mở tài nguyên được kiểm tra hiện tại"),limits);
        Map<String,Object> data=Map.of("adaptive",json.convertValue(dto,new com.fasterxml.jackson.core.type.TypeReference<Map<String,Object>>(){}));
        try {return new Context(1,ref,selected==null?"Học tập thích ứng · Reading":"Kiến thức Reading · "+selected,"AUTHORIZED",enabled?"AVAILABLE":"PARTIAL",json.writeValueAsBytes(data).length,"/student/journey",data,List.of(),limits);}
        catch(Exception invalid){throw new IllegalStateException("Cannot encode adaptive context");}
    }
    private boolean available(UUID owner,UUID id) {
        var rows=jdbc.queryForList("""
                select r.practice_plan::text plan,(select o.course_id from adaptive_recommendation_overrides o
                  where o.recommendation_id=r.id and o.learner_id=r.learner_id order by o.created_at desc limit 1) course
                from adaptive_recommendations r join adaptive_knowledge_components c on c.code=r.component_code
                join adaptive_content_mappings m on m.id=r.content_mapping_id and m.active
                where r.id=? and r.learner_id=? and r.status='ACTIVE' and c.active and c.skill::text='READING'
                """,id,owner);
        return !rows.isEmpty()&&resources.planAvailable(owner,plan((String)rows.getFirst().get("plan")),(UUID)rows.getFirst().get("course"));
    }
    private AdaptiveReadingPractice.PracticePlan plan(String value) {
        if(value==null)return null;
        try{return json.readValue(value,AdaptiveReadingPractice.PracticePlan.class);}catch(Exception invalid){return null;}
    }
}
