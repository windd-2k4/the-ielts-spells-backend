package com.theieltsspells.testing;

import com.theieltsspells.shared.application.TutorLearningContext;
import com.theieltsspells.shared.application.TutorLearningContext.*;
import com.theieltsspells.testing.application.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.theieltsspells.shared.application.TutorLearningContext.*;

/** Public Testing query facade. Never exposes admin delivery or writes evaluation/attempt data. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly=true,noRollbackFor=com.theieltsspells.shared.application.ResourceNotFoundException.class)
public class TutorLearningSources {
    private final JdbcTemplate jdbc;
    private final StudentReadingDeliveryService reading;
    private final StudentWritingDeliveryService writing;
    private final StudentSpeakingDeliveryService speaking;
    private final ObjectMapper json;

    public record Assessment(String scope, String source, java.math.BigDecimal band) { }

    /** Reuses the exact student result projection, including partial Speaking overall-band policy. */
    public List<Assessment> analysisAssessments(UUID owner, Ref ref) {
        authorize(owner, ref);
        var result = new ArrayList<Assessment>();
        if (ref.type() == Type.WRITING_SUBMISSION) {
            var released = writing.getResult(ref.resourceId(), owner);
            if (!released.resultVisible()) throw unavailable();
            for (var evaluation : released.evaluations()) {
                if ("AI_COMPLETED".equals(evaluation.aiStatus()) && evaluation.overallBandAi() != null)
                    result.add(new Assessment(evaluation.taskKey(), "EXISTING_AI", evaluation.overallBandAi()));
                if ("PUBLISHED".equals(evaluation.teacherStatus()) && evaluation.overallBandTeacher() != null)
                    result.add(new Assessment(evaluation.taskKey(), "PUBLISHED_TEACHER", evaluation.overallBandTeacher()));
            }
        } else if (ref.type() == Type.SPEAKING_SESSION) {
            var released = speaking.getResult(ref.resourceId(), owner);
            if (!released.resultVisible()) throw unavailable();
            for (var evaluation : released.evaluations()) {
                if ("AI_COMPLETED".equals(evaluation.status()) && evaluation.overallBandAvailable() && evaluation.overallBand() != null)
                    result.add(new Assessment(evaluation.questionKey(), "EXISTING_AI", evaluation.overallBand()));
                if ("PUBLISHED".equals(evaluation.teacherStatus()) && evaluation.overallBandTeacher() != null)
                    result.add(new Assessment(evaluation.questionKey(), "PUBLISHED_TEACHER", evaluation.overallBandTeacher()));
            }
        }
        return List.copyOf(result);
    }

    private String encode(Object value) {
        try{return json.writeValueAsString(value);}catch(java.io.IOException invalid){throw new IllegalStateException("Cannot encode released attempt references");}
    }
    /** Batch gate for the raw attempt references exposed by learning-analysis tools. */
    public void requireReleasedAttempts(UUID owner,List<UUID> ids) {
        if(ids.isEmpty())return;
        if(ids.size()>20)throw unavailable();
        Integer allowed=jdbc.queryForObject("""
                select count(*) from test_attempts a join test_versions v on v.id=a.test_version_id join tests t on t.id=v.test_id
                left join test_assignments x on x.id=a.test_assignment_id
                where a.id in (select value::uuid from jsonb_array_elements_text(cast(? as jsonb))) and a.student_id=?
                  and a.status::text in ('SUBMITTED','GRADED','EXPIRED') and a.submitted_at is not null
                  and t.status::text='PUBLISHED' and coalesce(x.show_result_after_submit,true) and (x.id is null or x.archived_at is null)
                  and (x.id is null or x.audience='SYSTEM' or exists(select 1 from enrollments e where e.course_id=x.course_id and e.student_id=a.student_id and e.status::text='ACTIVE'))
                  and not exists(select 1 from test_attempts live join test_versions lv on lv.id=live.test_version_id where live.student_id=a.student_id and lv.test_id=v.test_id and live.status::text='IN_PROGRESS')
                """,Integer.class,encode(ids),owner);
        if(allowed==null||allowed!=ids.size())throw unavailable();
    }
    /** Determine the question skill from an owned attempt; the normal release gate still applies. */
    public Ref questionReference(UUID owner, UUID attemptId, String questionKey) {
        var skills=jdbc.queryForList("select v.primary_skill from test_attempts a join test_versions v on v.id=a.test_version_id where a.id=? and a.student_id=?",String.class,attemptId,owner);
        if(skills.isEmpty())throw unavailable();
        Type type=switch(skills.getFirst()){case "READING"->Type.READING_QUESTION;case "LISTENING"->Type.LISTENING_QUESTION;default->throw unavailable();};
        var ref=new Ref(type,attemptId,questionKey,null);authorize(owner,ref);return ref;
    }
    private Map<String,Object> authorize(UUID owner,Ref ref) {
        // Header-only gate BEFORE retrieving answers, explanations, transcripts or builder content.
        var rows=jdbc.queryForList("""
                select a.test_version_id,v.primary_skill,v.title from test_attempts a
                join test_versions v on v.id=a.test_version_id join tests t on t.id=v.test_id
                left join test_assignments x on x.id=a.test_assignment_id
                where a.id=? and a.student_id=? and a.status::text in ('SUBMITTED','GRADED','EXPIRED')
                and a.submitted_at is not null and coalesce(x.show_result_after_submit,true)
                and (x.id is null or x.archived_at is null) and t.status::text='PUBLISHED'
                and not exists(select 1 from test_attempts live join test_versions live_version on live_version.id=live.test_version_id where live.student_id=a.student_id and live_version.test_id=v.test_id and live.status::text='IN_PROGRESS')
                and (x.id is null or x.audience='SYSTEM' or exists (
                    select 1 from enrollments e where e.course_id=x.course_id and e.student_id=a.student_id
                    and e.status::text='ACTIVE'))
                """,ref.resourceId(),owner);
        if(rows.isEmpty())throw unavailable();
        var row=rows.getFirst();
        if(ref.testVersionId()!=null&&!ref.testVersionId().equals(row.get("test_version_id")))throw unavailable();
        String skill=Objects.toString(row.get("primary_skill"));
        String expected=switch(ref.type()) {case READING_QUESTION,MISTAKE_ITEM->"READING";case LISTENING_QUESTION->"LISTENING";case WRITING_SUBMISSION->"WRITING";case SPEAKING_SESSION->"SPEAKING";default->"";};
        if(!skill.equals(expected))throw unavailable();
        return row;
    }
    public List<Option> options(UUID owner) {
        // Only identifiers/display labels. Resolver rechecks every selected resource.
        return jdbc.query("""
                select a.id,a.test_version_id,v.title,v.primary_skill from test_attempts a
                join test_versions v on v.id=a.test_version_id join tests t on t.id=v.test_id
                left join test_assignments x on x.id=a.test_assignment_id
                where a.student_id=? and a.submitted_at is not null and a.status::text in ('SUBMITTED','GRADED','EXPIRED')
                and coalesce(x.show_result_after_submit,true) and (x.id is null or x.archived_at is null)
                and t.status::text='PUBLISHED' and (x.id is null or x.audience='SYSTEM' or exists(
                    select 1 from enrollments e where e.course_id=x.course_id and e.student_id=a.student_id and e.status::text='ACTIVE'))
                order by a.submitted_at desc limit 60
                """,(rs,i)->new Option(new Ref(switch(rs.getString("primary_skill")){case "READING"->Type.READING_QUESTION;case "LISTENING"->Type.LISTENING_QUESTION;case "WRITING"->Type.WRITING_SUBMISSION;default->Type.SPEAKING_SESSION;},rs.getObject("id",UUID.class),null,rs.getObject("test_version_id",UUID.class)),rs.getString("title")),owner);
    }
    public Context resolve(UUID owner,Ref input) {
        var header=authorize(owner,input);UUID version=(UUID)header.get("test_version_id");
        var data=new LinkedHashMap<String,Object>();var evidence=new ArrayList<Evidence>();var limits=new ArrayList<String>();
        String key=input.questionKey(),label=Objects.toString(header.get("title"));String href;
        if(input.type()==Type.READING_QUESTION||input.type()==Type.LISTENING_QUESTION||input.type()==Type.MISTAKE_ITEM) {
            var result=reading.getResult(input.resourceId(),owner);
            if(!result.resultVisible())throw unavailable();
            var q=result.questions().stream().filter(v->Objects.equals(v.questionKey(),key)).findFirst().orElseThrow(TutorLearningContext::unavailable);
            if(input.type()==Type.MISTAKE_ITEM&&!Boolean.FALSE.equals(q.correct()))throw unavailable();
            var attempt=reading.getAttempt(input.resourceId(),owner);
            Map<String,Object> section=null,question=null,group=null;
            for(var s:attempt.sections())for(var g:maps(s.get("questionGroups")))for(var candidate:maps(g.get("questions")))if(key.equals(candidate.get("key"))) {section=s;group=g;question=candidate;}
            if(section==null||question==null)throw unavailable();
            label+=" · Câu "+q.questionNo();
            href="/student/"+(input.type()==Type.LISTENING_QUESTION?"listening":"reading")+"/attempts/"+input.resourceId()+"/explanations#question-"+java.net.URLEncoder.encode(key,StandardCharsets.UTF_8).replace("+","%20");
            data.put("question",text(question.get("prompt")));data.put("questionType",question.get("typeFormat"));
            data.put("groupInstructions",text(group.get("instructions")));
            data.put("sharedOptions",maps(group.get("sharedOptions")).stream().map(o->Map.of("code",Objects.toString(o.get("code"),""),"text",text(o.get("text")))).toList());
            if(group.get("answerConfig") instanceof Map<?,?> config) {
                if(config.get("gapFillTemplate") instanceof String template)data.put("groupTemplate",text(template));
                for(String field:List.of("wordLimit","maxWords","maxSelections"))if(config.get(field) instanceof Number n&&n.intValue()>0&&n.intValue()<=1000)data.put(field,n.intValue());
            }
            data.put("options",maps(question.get("options")).stream().map(o->Map.of("code",Objects.toString(o.get("code"),""),"text",text(o.get("text")))).toList());
            data.put("userAnswer",q.answer());data.put("correctAnswers",q.correctAnswers());data.put("answered",q.answered());data.put("correct",q.correct());
            String explanation=q.solution()!=null?q.solution().explanation():q.explanation();data.put("curatedExplanation",text(explanation));
            if(q.solution()!=null) {data.put("reasoningSteps",q.solution().reasoningSteps());data.put("trapAnalysis",text(q.solution().trapAnalysis()));data.put("vocabularyNotes",text(q.solution().vocabularyNotes()));}
            String source=ReadingEvidenceOffsets.passageText(Objects.toString(section.get("contentHtml"),""));String sectionKey=Objects.toString(section.get("key"),"");
            data.put(input.type()==Type.LISTENING_QUESTION?"transcript":"passage",source);
            if(source.isBlank())limits.add("Chưa có passage/transcript nguồn; không thể xác nhận dẫn chứng.");
            for(var span:q.evidenceSpans()) {
                String quote=Objects.toString(span.quote(),"");int start=span.start()==null?-1:span.start(),end=span.end()==null?-1:span.end();
                if(!quote.isBlank()&&start>=0&&end>start&&end<=source.length()&&source.substring(start,end).equals(quote))
                    evidence.add(new Evidence(span.id().toString(),"CURATED",span.id().toString(),version,sectionKey,span.paragraphKey(),quote,start,end,null,"Dẫn chứng đã biên soạn",href));
                else if(span.start()==null&&span.end()==null&&!quote.isBlank()&&source.indexOf(quote)>=0) {int at=source.indexOf(quote);evidence.add(new Evidence(span.id().toString(),"SOURCE_QUOTE",span.id().toString(),version,sectionKey,span.paragraphKey(),quote,at,at+quote.length(),null,"Trích dẫn đối chiếu nguồn",href));}
                else limits.add("Một dẫn chứng nguồn không xác thực được và đã bị loại bỏ.");
            }
            if(input.type()==Type.LISTENING_QUESTION) {
                Double timestamp=timestamp(group,section,key,q.questionNo());
                if(timestamp!=null) {
                    data.put("sourceTimestampSeconds",timestamp);
                    for(int i=0;i<evidence.size();i++) {var e=evidence.get(i);evidence.set(i,new Evidence(e.id(),e.sourceType(),e.sourceId(),e.testVersionId(),e.sectionKey(),e.paragraphKey(),e.excerpt(),e.start(),e.end(),timestamp,e.label(),e.href()));}
                } else limits.add("Chưa có timestamp nguồn hợp lệ. Mở trang nguồn để nghe audio hoặc đọc transcript.");
            }
            if(!evidence.isEmpty()) {
                var paragraphs=org.jsoup.Jsoup.parse(Objects.toString(section.get("contentHtml"),"")).select("p").eachText();
                var relevant=paragraphs.stream().filter(p->evidence.stream().anyMatch(e->p.contains(e.excerpt()))).toList();
                if(!relevant.isEmpty())data.put(input.type()==Type.LISTENING_QUESTION?"transcript":"passage",String.join("\n",relevant));
            }
            if(evidence.isEmpty())limits.add("Chưa có evidence đã xác minh cho câu hỏi này.");
        } else if(input.type()==Type.WRITING_SUBMISSION) {
            var result=writing.getResult(input.resourceId(),owner);if(!result.resultVisible())throw unavailable();
            var task=result.tasks().stream().filter(t->Objects.equals(t.taskKey(),key)).findFirst().orElseThrow(TutorLearningContext::unavailable);
            var response=result.responses().stream().filter(t->Objects.equals(t.taskKey(),key)).findFirst().orElseThrow(TutorLearningContext::unavailable);
            data.put("task",text(task.promptHtml()));data.put("submission",response.text());
            if(task.imageAltText()!=null)data.put("imageDescription",text(task.imageAltText()));
            if(task.imageUrl()!=null)limits.add("Bài Writing có hình; Tutor chỉ dùng văn bản và mô tả hình có sẵn, không phân tích ảnh.");
            result.evaluations().stream().filter(e->Objects.equals(e.taskKey(),key)).findFirst().ifPresent(e->{
                data.put("existingAiFeedback",e.aiCriterionFeedback());data.put("aiBands",e.aiCriterionBands());data.put("aiStrengths",e.aiStrengths());data.put("aiImprovements",e.aiImprovements());
                if("PUBLISHED".equals(e.teacherStatus())) {data.put("publishedTeacherBands",e.teacherCriterionBands());data.put("publishedTeacherStrengths",e.teacherStrengths());data.put("publishedTeacherImprovements",e.teacherImprovements());data.put("publishedTeacherText",Objects.toString(e.teacherEditedText(),""));}
            });
            href="/student/writing/attempts/"+input.resourceId()+"/result";label+=" · Task "+task.taskNo();
            limits.add("Chỉ giải thích feedback hiện có; gợi ý mới không phải điểm hoặc đánh giá chính thức.");
        } else {
            var result=speaking.getResult(input.resourceId(),owner);if(!result.resultVisible())throw unavailable();
            var question=result.parts().stream().flatMap(p->p.questions().stream()).filter(q->Objects.equals(q.questionKey(),key)).findFirst().orElseThrow(TutorLearningContext::unavailable);
            var part=result.parts().stream().filter(p->p.questions().stream().anyMatch(q->Objects.equals(q.questionKey(),key))).findFirst().orElseThrow(TutorLearningContext::unavailable);
            var response=result.responses().stream().filter(q->Objects.equals(q.questionKey(),key)).findFirst().orElseThrow(TutorLearningContext::unavailable);
            data.put("part",part.partNo());data.put("question",text(question.promptText()));data.put("transcript",Objects.toString(response.transcript(),""));
            label+=" · Part "+part.partNo()+" · Câu "+question.questionNo();
            result.evaluations().stream().filter(e->Objects.equals(e.questionKey(),key)||SpeakingEvaluationService.ATTEMPT_KEY.equals(e.questionKey())).findFirst().ifPresent(e->{
                data.put("existingAiFeedback",e.criteriaFeedback());data.put("existingAiCriteria",e.criteria());
                data.put("feedbackScope","SESSION");
                if("PUBLISHED".equals(e.teacherStatus())) {data.put("publishedTeacherFeedback",e.teacherCriteriaFeedback());data.put("teacherFeedback",Objects.toString(e.teacherFeedback(),""));}
            });
            href="/student/speaking/attempts/"+input.resourceId()+"/result";
            limits.add("Tutor chỉ đọc văn bản; không suy luận phát âm hay tuyên bố đã nghe giọng nói.");
            if(data.containsKey("existingAiFeedback"))limits.add("Nhận xét hiện có thuộc cả phiên Speaking; không tự quy mọi nhận xét cho riêng câu trả lời đang chọn.");
            if(response.transcript()==null||response.transcript().isBlank())limits.add("Chưa có transcript nguồn.");
        }
        var ref=new Ref(input.type(),input.resourceId(),key,version);
        try {return new Context(1,ref,label,"AUTHORIZED",limits.stream().anyMatch(l->l.startsWith("Chưa có")||l.contains("loại bỏ"))?"PARTIAL":"AVAILABLE",json.writeValueAsBytes(data).length,href,data,List.copyOf(evidence),List.copyOf(limits));}
        catch(Exception invalid) {throw new IllegalStateException("Cannot encode learning context");}
    }
    public List<Option> items(UUID owner,Ref ref) {
        authorize(owner,ref);
        if(ref.type()==Type.READING_QUESTION||ref.type()==Type.LISTENING_QUESTION||ref.type()==Type.MISTAKE_ITEM)
            return reading.getResult(ref.resourceId(),owner).questions().stream().filter(q->ref.type()!=Type.MISTAKE_ITEM||Boolean.FALSE.equals(q.correct())).map(q->new Option(new Ref(ref.type(),ref.resourceId(),q.questionKey(),ref.testVersionId()),"Câu "+q.questionNo())).toList();
        if(ref.type()==Type.WRITING_SUBMISSION)return writing.getResult(ref.resourceId(),owner).tasks().stream().map(t->new Option(new Ref(ref.type(),ref.resourceId(),t.taskKey(),ref.testVersionId()),"Task "+t.taskNo())).toList();
        return speaking.getResult(ref.resourceId(),owner).parts().stream().flatMap(p->p.questions().stream()).map(q->new Option(new Ref(ref.type(),ref.resourceId(),q.questionKey(),ref.testVersionId()),text(q.promptText()))).toList();
    }
    public List<Option> mistakeOptions(UUID owner) {
        var allowed=options(owner).stream().filter(o->o.reference().type()==Type.READING_QUESTION).toList();
        var wrong=new HashSet<>(jdbc.query("select distinct r.attempt_id from test_attempt_responses r join test_attempts a on a.id=r.attempt_id where a.student_id=? and r.is_correct=false",(r,i)->r.getObject(1,UUID.class),owner));
        return allowed.stream().filter(o->wrong.contains(o.reference().resourceId())).map(o->new Option(new Ref(Type.MISTAKE_ITEM,o.reference().resourceId(),null,o.reference().testVersionId()),"Câu sai · "+o.label())).toList();
    }
    private List<Map<String,Object>> maps(Object v) {if(!(v instanceof List<?> l))return List.of();return l.stream().filter(Map.class::isInstance).map(m->{var r=new LinkedHashMap<String,Object>();((Map<?,?>)m).forEach((k,x)->r.put(k.toString(),x));return (Map<String,Object>)r;}).toList();}
    private Double timestamp(Map<String,Object> group,Map<String,Object> section,String key,int number) {
        if(!(group.get("answerConfig") instanceof Map<?,?> config)||!(config.get("questionReviewTimestamps") instanceof Map<?,?> times))return null;
        Object raw=times.containsKey(key)?times.get(key):times.get(Integer.toString(number));
        if(!(raw instanceof String text)||!text.matches("\\d{1,3}:[0-5]\\d"))return null;
        String[] parts=text.split(":");double value=Integer.parseInt(parts[0])*60+Integer.parseInt(parts[1]);
        if(config.get("reviewAudioOffsetSeconds") instanceof Number offset) {if(!Double.isFinite(offset.doubleValue())||offset.doubleValue()<0)return null;value+=offset.doubleValue();}
        Object duration=section.get("audioDurationSeconds");
        if(section.get("reviewAudio") instanceof Map<?,?> audio)duration=audio.get("durationSeconds");
        return duration instanceof Number n&&Double.isFinite(n.doubleValue())&&value>=0&&value<=n.doubleValue()?value:null;
    }
}
