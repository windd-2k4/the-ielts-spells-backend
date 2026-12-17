package com.theieltsspells.progress;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.progress.application.StudentVocabularyApplicationService;
import com.theieltsspells.progress.application.VocabularyStudyService;
import com.theieltsspells.progress.application.dto.SaveVocabularyCardRequest;
import com.theieltsspells.shared.application.ConflictException;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

/** Public Progress boundary. The AI module never reads notebook/memory tables or schedules reviews. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly=true, noRollbackFor={ResourceNotFoundException.class,ConflictException.class})
public class TutorVocabularyActions {
    private final JdbcTemplate jdbc;
    private final StudentVocabularyApplicationService vocabulary;
    private final VocabularyStudyService study;
    private final ObjectMapper json;
    public record Snapshot(Map<String,Object> data,String revision,List<UUID> cardIds) { }
    public record Word(UUID topicId,String term,String meaning,String exampleSentence,String partOfSpeech,String note) { }
    public record Target(UUID topicId,String topicName,UUID existingCardId,Map<String,Object> preview,String revision) { }
    public record Saved(UUID cardId,UUID topicId,String term,boolean created) { }

    public List<Map<String,Object>> topics(UUID owner) {
        requireOwner(owner);
        return jdbc.queryForList("select id,name from student_vocabulary_topics where student_id=? order by created_at,id limit 100",owner);
    }
    public Snapshot search(UUID owner,String query,UUID topic) {
        requireOwner(owner);requireTopic(owner,topic);
        String escaped=Objects.toString(query,"").replace("!","!!").replace("%","!%").replace("_","!_");
        var rows=jdbc.queryForList("""
                select id,topic_id,term,meaning,example_sentence,part_of_speech,source_label
                from student_vocabulary where student_id=? and (?::uuid is null or topic_id=?)
                  and term ilike ? escape '!' order by created_at desc,id limit 5
                """,owner,topic,topic,"%"+escaped+"%");
        return new Snapshot(Map.of("items",rows,"limit",5,"source","VOCABULARY_NOTEBOOK","href","/student/flashcards"),revision(owner),rows.stream().map(r->(UUID)r.get("id")).toList());
    }
    public Snapshot due(UUID owner,UUID topic) {
        requireOwner(owner);requireTopic(owner,topic);
        var state=study.study(owner,topic);
        var cards=state.cards().stream().limit(5).map(c->{
            var row=new LinkedHashMap<String,Object>();row.put("id",c.card().id());row.put("term",c.card().term());row.put("meaning",c.card().meaning());
            row.put("state",c.state());row.put("reviewCount",c.reviewCount());row.put("dueAt",c.dueAt());return row;
        }).toList();
        return new Snapshot(Map.of("dueCount",state.dueCount(),"newCount",state.newCount(),"newRemainingToday",state.newRemainingToday(),
                "cards",cards,"limit",5,"checkedAt",state.serverNow(),"source","EXISTING_FSRS_READ_ONLY","href","/student/flashcards"),revision(owner),cards.stream().map(c->(UUID)c.get("id")).toList());
    }
    public void checkSource(UUID owner,List<UUID> ids,String expected) {
        requireOwner(owner);
        Integer count=jdbc.queryForObject("select count(*) from student_vocabulary where student_id=? and id in (select value::uuid from jsonb_array_elements_text(cast(? as jsonb)))",Integer.class,owner,encode(ids));
        if(count==null||count!=ids.size())throw unavailable();
        if(!Objects.equals(expected,revision(owner)))throw new ConflictException("Dữ liệu sổ từ đã cập nhật; hãy tạo lại đề xuất từ nguồn hiện tại.");
    }
    public String revision(UUID owner) {
        return jdbc.queryForObject("""
                select encode(sha256(convert_to(concat_ws('|',
                  (select string_agg(to_jsonb(v)::text||coalesce(to_jsonb(m)::text,''),'|' order by v.id)
                   from student_vocabulary v left join student_vocabulary_memory m on m.card_id=v.id where v.student_id=?),
                  (select string_agg(to_jsonb(t)::text,'|' order by t.id) from student_vocabulary_topics t where t.student_id=?),
                  (now() at time zone 'Asia/Ho_Chi_Minh')::date::text),'UTF8')),'hex')
                """,String.class,owner,owner);
    }
    public Target prepare(UUID owner,Word input) {
        requireOwner(owner);requireTopic(owner,input.topicId());
        var topics=jdbc.queryForList("select id,name from student_vocabulary_topics where student_id=? and ((?::uuid is not null and id=?) or (?::uuid is null and lower(name)=lower('Từ Reading'))) limit 1",owner,input.topicId(),input.topicId(),input.topicId());
        UUID topic=topics.isEmpty()?null:(UUID)topics.getFirst().get("id");
        String name=topics.isEmpty()?"Từ Reading":(String)topics.getFirst().get("name");
        String term=input.term().trim().replaceAll("\\s+"," ");
        var existing=jdbc.queryForList("select id,term,meaning,example_sentence,part_of_speech,note,updated_at from student_vocabulary where student_id=? and topic_id=? and lower(term)=lower(?)",owner,topic,term);
        var preview=new LinkedHashMap<String,Object>();preview.put("word",term);preview.put("meaning",input.meaning());preview.put("example",input.exampleSentence());
        preview.put("partOfSpeech",input.partOfSpeech());preview.put("note",input.note());preview.put("collection",name);
        preview.put("contentSource","AI_SUGGESTION_OR_LEARNER_INPUT");preview.put("existing",!existing.isEmpty());
        if(!existing.isEmpty())preview.put("existingContent",existing.getFirst());
        preview.put("effect",existing.isEmpty()?"INSERT_NEW_CARD_WITHOUT_FSRS_REVIEW":"KEEP_EXISTING_WITHOUT_OVERWRITE");
        return new Target(topic,name,existing.isEmpty()?null:(UUID)existing.getFirst().get("id"),preview,hash(Map.of("topic",topics,"existing",existing)));
    }
    @Transactional
    public Saved save(UUID owner,Word input,UUID expectedExisting) {
        var saved=vocabulary.addCardIfAbsent(owner,new SaveVocabularyCardRequest(input.topicId(),input.term(),input.meaning(),input.exampleSentence(),input.partOfSpeech(),input.note(),"Spellie · nội dung AI đề xuất, học viên xác nhận"));
        if(expectedExisting==null&&!saved.created() || expectedExisting!=null&&!expectedExisting.equals(saved.card().id()))
            throw new ConflictException("Thẻ đã thay đổi trong lúc xác nhận; hãy xem lại bản xem trước.");
        return new Saved(saved.card().id(),saved.card().topicId(),saved.card().term(),saved.created());
    }
    private void requireTopic(UUID owner,UUID topic) {if(topic!=null&&!Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from student_vocabulary_topics where id=? and student_id=?)",Boolean.class,topic,owner)))throw unavailable();}
    private void requireOwner(UUID owner) {if(!Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from student_profiles s join profiles p on p.id=s.user_id where s.user_id=? and p.is_active)",Boolean.class,owner)))throw unavailable();}
    private String hash(Object value) {try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(json.copy().configure(com.fasterxml.jackson.databind.SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS,true).writeValueAsBytes(value)));}catch(Exception invalid){throw new IllegalStateException("Cannot encode Progress revision");}}
    private String encode(Object value) {try{return json.writeValueAsString(value);}catch(Exception invalid){throw new IllegalStateException("Cannot encode Progress references");}}
    private ResourceNotFoundException unavailable() {return new ResourceNotFoundException("Nguồn từ vựng không còn được phép truy cập.");}
}
