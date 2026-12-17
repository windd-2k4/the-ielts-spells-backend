package com.theieltsspells.adaptivelearning.application;

import com.theieltsspells.adaptivelearning.application.dto.AdaptiveKnowledgeGraphResponse;
import com.theieltsspells.shared.web.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.*;

/** Academic reporting projection: learner-wide Reading evidence, restricted to a course roster. */
@Service @RequiredArgsConstructor @Transactional(readOnly=true)
public class AdaptiveClassroomService {
    private final JdbcTemplate jdbc;
    private final AssessmentPolicy assessment;
    private final AdaptiveLearningApplicationService adaptive;
    public record Classroom(UUID id,String code,String name) { }
    public record Learner(UUID id,String fullName,int weakCount,int provisionalCount,int assessedCount,List<String> reasons) { }
    public record Mistake(String componentCode,String componentName,int presented,int incorrect,int unanswered,BigDecimal unansweredRate) { }
    public record Overview(int learnerCount,List<Learner> attention,List<Mistake> commonMistakes,AdaptiveKnowledgeGraphResponse graph) { }
    public List<Classroom> courses(UUID learner) {
        return jdbc.query("""
                select c.id,c.code,c.name from courses c where c.skill_pair='LISTENING_READING'
                and (?::uuid is null or exists(select 1 from enrollments e where e.course_id=c.id and e.student_id=? and e.status='ACTIVE'))
                order by c.starts_on desc,c.id
                """,(rs,i)->new Classroom(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3)),learner,learner);
    }
    private static final String ROSTER="""
            from profiles p left join adaptive_learner_knowledge_states s on s.learner_id=p.id
            where exists(select 1 from enrollments e where e.course_id=? and e.student_id=p.id and e.status='ACTIVE')
             and lower(p.full_name) like lower(?)
            group by p.id,p.full_name
            """;
    private List<Learner> rows(UUID course,String query,int limit,long offset) {
        return jdbc.query("""
                select p.id,p.full_name,
                 count(*) filter(where s.evidence_count>=? and s.mastery_probability<0.75) weak,
                 count(*) filter(where s.evidence_count>=2 and s.evidence_count<?) preliminary,
                 count(*) filter(where s.evidence_count>=2) assessed
                """+ROSTER+" order by weak desc,preliminary desc,assessed,p.full_name,p.id limit ? offset ?",
                (rs,i)->{
                    int weak=rs.getInt(3),preliminary=rs.getInt(4),assessed=rs.getInt(5);
                    var reasons=new ArrayList<String>();if(weak>0)reasons.add("WEAK_KNOWLEDGE");if(preliminary>0)reasons.add("PROVISIONAL");if(assessed==0)reasons.add("INSUFFICIENT_EVIDENCE");
                    return new Learner(rs.getObject(1,UUID.class),rs.getString(2),weak,preliminary,assessed,List.copyOf(reasons));
                },assessment.confirmation(),assessment.confirmation(),course,"%"+Objects.toString(query,"")+"%",limit,offset);
    }
    private void requireReadingCourse(UUID course) {
        if(!Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from courses where id=? and skill_pair='LISTENING_READING')",Boolean.class,course)))
            throw new com.theieltsspells.shared.application.ResourceNotFoundException("Không tìm thấy khóa học Reading");
    }
    public PageResponse<Learner> learners(UUID course,String query,int page,int size) {
        requireReadingCourse(course);
        int current=Math.max(0,page),limit=Math.max(1,Math.min(50,size));
        long count=jdbc.queryForObject("select count(*) from (select p.id "+ROSTER+") roster",Long.class,course,"%"+Objects.toString(query,"")+"%");
        int pages=(int)Math.ceil(count/(double)limit);
        return new PageResponse<>(rows(course,query,limit,(long)current*limit),current,limit,count,pages,current==0,current+1>=pages);
    }
    public Overview overview(UUID course) {
        requireReadingCourse(course);
        int count=jdbc.queryForObject("select count(distinct student_id) from enrollments where course_id=? and status='ACTIVE'",Integer.class,course);
        var mistakes=jdbc.query("""
                select coalesce(c.code,'UNMAPPED'),coalesce(c.name,'Chưa phân loại kiến thức'),count(*) presented,
                 count(*) filter(where a->>'answered'='true' and a->>'correct'='false') incorrect,
                 count(*) filter(where a->>'answered'='false') unanswered,
                 count(*) filter(where a->>'answered'='false')::numeric/nullif(count(*),0) unanswered_rate
                from adaptive_learning_events ev cross join lateral jsonb_array_elements(ev.payload->'evidence') a
                left join adaptive_question_knowledge_mappings m on m.test_version_id=(ev.payload->>'testVersionId')::uuid
                 and m.question_key=a->>'questionKey' and m.primary_mapping
                left join adaptive_question_type_mappings f on f.question_type=a->>'questionType'
                left join adaptive_knowledge_components c on c.code=coalesce(m.component_code,f.component_code)
                where ev.processed_at is not null and exists(select 1 from enrollments en where en.course_id=? and en.student_id=ev.learner_id and en.status='ACTIVE')
                group by c.code,c.name order by incorrect desc,unanswered desc,c.code limit 20
                """,(rs,i)->new Mistake(rs.getString(1),rs.getString(2),rs.getInt(3),rs.getInt(4),rs.getInt(5),rs.getBigDecimal(6)),course);
        var counts=new HashMap<String,Integer>();
        jdbc.query("select s.component_code,count(distinct s.learner_id) from adaptive_learner_knowledge_states s where exists(select 1 from enrollments e where e.course_id=? and e.student_id=s.learner_id and e.status='ACTIVE') group by s.component_code",(org.springframework.jdbc.core.RowCallbackHandler)rs->counts.put(rs.getString(1),rs.getInt(2)),course);
        var global=adaptive.knowledgeGraph();
        var graph=new AdaptiveKnowledgeGraphResponse(global.enabled(),global.components().stream().map(c->new AdaptiveKnowledgeGraphResponse.Component(c.code(),c.name(),c.description(),c.skill(),c.active(),c.questionTypeMappings(),c.questionMappings(),c.contentMappings(),counts.getOrDefault(c.code(),0))).toList(),global.relations());
        return new Overview(count,rows(course,"",50,0).stream().filter(l->!l.reasons().isEmpty()).toList(),mistakes,graph);
    }
}
