package com.theieltsspells.testing;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.shared.application.ConflictException;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import com.theieltsspells.shared.application.TutorLearningContext.*;
import com.theieltsspells.testing.application.StudentReadingDeliveryService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

/** Student-safe published group selection. No answer keys, draft JSON or unvalidated LLM selections. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly=true,noRollbackFor=ResourceNotFoundException.class)
public class TutorPracticeActions {
    private final JdbcTemplate jdbc;
    private final AdaptiveReadingPractice practice;
    private final StudentReadingDeliveryService delivery;
    private final TutorLearningSources sources;
    private final TutorAdaptiveResources resources;
    private final ObjectMapper json;
    public record Candidate(UUID versionId,String groupKey,String title,String questionType,int questions) { }
    public record Plan(UUID versionId,String groupKey,List<String> questionKeys,int minutes,String title,int requested,
                       String kind,Ref source,String revision) { }

    public List<Candidate> search(UUID owner,String questionType,UUID version,String group) {
        requireOwner(owner);
        return jdbc.query("""
                select v.id,g.group_key,v.title,min(q.type_format) question_type,count(*)::integer questions
                from tests t join test_versions v on v.id=t.current_published_version_id
                join test_version_question_groups g on g.test_version_id=v.id
                join test_version_questions q on q.group_id=g.id and q.test_version_id=v.id
                where t.status='PUBLISHED' and v.primary_skill='READING'
                  and (?::uuid is null or v.id=?) and (?::text is null or g.group_key=?)
                  and not exists(select 1 from test_attempts a join test_versions av on av.id=a.test_version_id
                    where a.student_id=? and a.status='IN_PROGRESS' and av.test_id=t.id)
                  and not exists(select 1 from test_assignments x where x.test_id=t.id and x.audience='SYSTEM' and x.archived_at is null)
                group by v.id,g.group_key,g.display_order,v.title,v.published_at
                having count(*) between 1 and 40 and (?::text is null or bool_or(q.type_format=?))
                order by v.published_at desc,v.id,g.display_order,g.group_key limit 5
                """,(rs,i)->new Candidate(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),rs.getString(4),rs.getInt(5)),
                version,version,group,group,owner,questionType,questionType);
    }
    public Plan prepare(UUID owner,UUID version,String group,String type,int requested,UUID mistakeAttempt,String mistakeKey) {
        requireOwner(owner);
        Ref source=null;
        String kind="PRACTICE";
        if(mistakeAttempt!=null) {
            if(mistakeKey==null||mistakeKey.isBlank())throw new ConflictException("Chọn câu sai cần ôn lại.");
            var context=sources.resolve(owner,new Ref(Type.MISTAKE_ITEM,mistakeAttempt,mistakeKey,null));
            var header=jdbc.queryForList("select a.test_version_id,q.group_id from test_attempts a join test_version_questions q on q.test_version_id=a.test_version_id and q.question_key=? join test_attempt_responses r on r.attempt_id=a.id and r.question_key=q.question_key where a.id=? and a.student_id=? and r.is_correct=false",mistakeKey,mistakeAttempt,owner);
            if(header.isEmpty())throw unavailable();
            version=(UUID)header.getFirst().get("test_version_id");
            group=jdbc.queryForObject("select group_key from test_version_question_groups where id=?",String.class,header.getFirst().get("group_id"));
            source=context.reference();kind="MISTAKE_REVIEW";
        }
        var choices=search(owner,type,version,group);
        if(choices.isEmpty())throw unavailable();
        var selected=choices.getFirst();
        var keys=jdbc.query("select q.question_key from test_version_questions q join test_version_question_groups g on g.id=q.group_id where q.test_version_id=? and g.group_key=? order by q.question_no",(rs,i)->rs.getString(1),selected.versionId(),selected.groupKey());
        var target=practice.groupPlan(selected.versionId(),new HashSet<>(keys));
        if(target==null||!target.groupKey().equals(selected.groupKey())||!resources.planAvailable(owner,target,null))throw unavailable();
        var basis=new LinkedHashMap<String,Object>();basis.put("candidate",selected);basis.put("plan",target);basis.put("source",source);
        return new Plan(target.versionId(),target.groupKey(),target.questionKeys(),target.durationMinutes(),selected.title(),requested,kind,source,hash(basis));
    }
    public void requirePlan(UUID owner,Plan expected) {
        var current=prepare(owner,expected.versionId(),expected.groupKey(),null,expected.requested(),
                expected.source()==null?null:expected.source().resourceId(),expected.source()==null?null:expected.source().questionKey());
        if(!current.revision().equals(expected.revision()))throw new ConflictException("Bài luyện đã thay đổi; hãy xem lại đề xuất.");
    }
    @Transactional
    public UUID start(UUID owner,UUID proposal,Plan plan) {
        requirePlan(owner,plan);
        return delivery.startTutorPractice(plan.versionId(),owner,proposal,plan.groupKey(),plan.questionKeys(),plan.minutes(),plan.kind());
    }
    private void requireOwner(UUID owner) {if(!Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from student_profiles s join profiles p on p.id=s.user_id where s.user_id=? and p.is_active)",Boolean.class,owner)))throw unavailable();}
    private String hash(Object data) {try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(json.copy().configure(com.fasterxml.jackson.databind.SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS,true).writeValueAsBytes(data)));}catch(Exception invalid){throw new IllegalStateException("Cannot encode practice source");}}
    private ResourceNotFoundException unavailable() {return new ResourceNotFoundException("Chưa có nhóm câu Reading đã xuất bản, đủ quyền và phù hợp để tạo bài luyện.");}
}
