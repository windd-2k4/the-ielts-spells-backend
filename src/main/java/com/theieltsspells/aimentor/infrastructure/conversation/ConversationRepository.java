package com.theieltsspells.aimentor.infrastructure.conversation;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.aimentor.application.conversation.ConversationTypes.*;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.sql.*;
import java.time.Instant;
import java.util.*;

@Repository
public class ConversationRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public ConversationRepository(JdbcTemplate jdbc,ObjectMapper json) {this.jdbc=jdbc;this.json=json;}
    public Conversation owned(UUID owner,UUID id,boolean lock) {
        return jdbc.query("select * from ai_conversations where id=? and owner_id=?"+(lock?" for update":""),
                (r,i)->conversation(r),id,owner).stream().findFirst().orElseThrow(ConversationRepository::missing);
    }
    public List<Conversation> list(UUID owner,String query,boolean archived,int page,int size) {
        return jdbc.query("select * from ai_conversations where owner_id=? and archived=? and title ilike ? escape '!' order by updated_at desc,id limit ? offset ?",
                (r,i)->conversation(r),owner,archived,like(query),size,(long)page*size);
    }
    public long count(UUID owner,String query,boolean archived) {
        return jdbc.queryForObject("select count(*) from ai_conversations where owner_id=? and archived=? and title ilike ? escape '!'",Long.class,owner,archived,like(query));
    }
    public List<Message> messages(UUID owner,UUID id,long before,int size) {
        owned(owner,id,false);
        var rows=jdbc.query("select * from ai_messages where conversation_id=? and position<? order by position desc limit ?",
                (r,i)->new Message(r.getObject("id",UUID.class),r.getString("role"),r.getString("content"),r.getString("feedback"),r.getLong("position"),time(r,"created_at"),null),id,before,size);
        Collections.reverse(rows);
        return rows.stream().map(m->new Message(m.id(),m.role(),m.content(),m.feedback(),m.position(),m.createdAt(),m.role().equals("assistant")?generation(owner,m.id(),false):null)).toList();
    }
    public Generation generation(UUID owner,UUID id,boolean lock) {
        return jdbc.query("select g.* from ai_generations g join ai_conversations c on c.id=g.conversation_id where g.id=? and c.owner_id=?"+(lock?" for update of g":""),
                (r,i)->new Generation(id,r.getObject("conversation_id",UUID.class),r.getObject("user_message_id",UUID.class),Status.valueOf(r.getString("status")),
                r.getString("source"),r.getString("provider"),r.getString("model"),r.getObject("usage_request_id",UUID.class),nullableLong(r,"input_tokens"),nullableLong(r,"output_tokens"),
                r.getBoolean("context_truncated"),r.getString("error_code"),r.getLong("event_sequence"),time(r,"created_at"),time(r,"finished_at"),null,r.getBoolean("tool_calling_enabled")),id,owner)
                .stream().findFirst().orElseThrow(ConversationRepository::missing);
    }
    public record HistoryTurn(String role,String content,UUID generationId,boolean toolsEnabled,
            com.theieltsspells.shared.application.TutorLearningContext.Ref reference) { }

    /** One bounded owner-scoped read; live source authorization still runs in the generation service. */
    public List<HistoryTurn> generationHistory(UUID owner,UUID generation) {
        return jdbc.query("""
                with recent as (
                    select m.id,m.role,m.content,m.position,m.conversation_id
                    from ai_generations cur
                    join ai_conversations c on c.id=cur.conversation_id and c.owner_id=?
                    join ai_messages question on question.id=cur.user_message_id
                    join ai_messages m on m.conversation_id=c.id and m.position<=question.position
                    where cur.id=? and (m.role='user' or m.id in (
                        select distinct on (user_message_id) id from ai_generations
                        where conversation_id=c.id and status='COMPLETED'
                        order by user_message_id,created_at desc,id))
                    order by m.position desc limit 40
                )
                select m.role,m.content,linked.id as generation_id,linked.tool_calling_enabled,
                       ctx.reference::text as context_reference
                from recent m
                left join lateral (
                    select g.id,g.tool_calling_enabled from ai_generations g
                    where g.conversation_id=m.conversation_id and (g.id=m.id or g.user_message_id=m.id)
                    order by g.created_at desc limit 1
                ) linked on true
                left join ai_generation_contexts ctx on ctx.generation_id=linked.id
                order by m.position desc
                """,(r,i)->new HistoryTurn(r.getString("role"),r.getString("content"),
                        r.getObject("generation_id",UUID.class),r.getBoolean("tool_calling_enabled"),
                        historyReference(r.getString("context_reference"))),owner,generation);
    }
    private com.theieltsspells.shared.application.TutorLearningContext.Ref historyReference(String value) {
        if(value==null)return null;
        try {return json.readValue(value,com.theieltsspells.shared.application.TutorLearningContext.Ref.class);}
        catch(Exception e) {throw new IllegalStateException("Cannot read context reference");}
    }
    public List<Map<String,Object>> rows(String sql,Object...args) {return jdbc.queryForList(sql,args);}
    public int update(String sql,Object...args) {return jdbc.update(sql,args);}
    public void event(UUID generation,String type,Map<String,Object> data) {
        long sequence=jdbc.queryForObject("update ai_generations set event_sequence=event_sequence+1 where id=? returning event_sequence",Long.class,generation);
        jdbc.update("insert into ai_generation_events(generation_id,sequence,type,payload) values (?,?,?,cast(? as jsonb))",generation,sequence,type,encode(data));
    }
    public List<Event> events(UUID id,long after) {
        return jdbc.query("select sequence,type,payload::text from ai_generation_events where generation_id=? and sequence>? order by sequence limit 500",
                (r,i)->new Event(r.getLong(1),r.getString(2),decode(r.getString(3))),id,after);
    }
    private Conversation conversation(ResultSet r) throws SQLException {
        return new Conversation(r.getObject("id",UUID.class),r.getString("title"),r.getBoolean("archived"),r.getLong("revision"),time(r,"created_at"),time(r,"updated_at"));
    }
    private static String like(String value) {return "%"+value.replace("!","!!").replace("%","!%").replace("_","!_")+"%";}
    private static Long nullableLong(ResultSet r,String field) throws SQLException {var v=r.getObject(field);return v==null?null:((Number)v).longValue();}
    private static Instant time(ResultSet r,String field) throws SQLException {var t=r.getTimestamp(field);return t==null?null:t.toInstant();}
    private String encode(Object value) {try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException("Invalid conversation metadata");}}
    private Map<String,Object> decode(String value) {try{return json.readValue(value,new TypeReference<>(){});}catch(Exception e){throw new IllegalStateException("Invalid conversation event");}}
    public static ResourceNotFoundException missing() {return new ResourceNotFoundException("Không tìm thấy hội thoại hoặc tin nhắn.");}
}
