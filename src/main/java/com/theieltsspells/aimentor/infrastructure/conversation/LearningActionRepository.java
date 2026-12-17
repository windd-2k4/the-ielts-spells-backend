package com.theieltsspells.aimentor.infrastructure.conversation;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.aimentor.application.tools.LearningToolInvoker;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;

@Repository
@RequiredArgsConstructor
public class LearningActionRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private static final String COLUMNS="a.*,a.arguments::text arguments_json,a.source_snapshots::text sources_json,a.prepared::text prepared_json,a.preview::text preview_json,a.result::text result_json";
    public Map<String,Object> owned(UUID owner,UUID id,boolean lock) {
        var rows=jdbc.queryForList("select "+COLUMNS+" from ai_tool_actions a where a.id=? and a.owner_id=?"+(lock?" for update of a":""),id,owner);
        if(rows.isEmpty())throw new ResourceNotFoundException("Không tìm thấy thao tác học tập.");return rows.getFirst();
    }
    public List<Map<String,Object>> generation(UUID owner,UUID generation) {return jdbc.queryForList("select "+COLUMNS+" from ai_tool_actions a where a.owner_id=? and a.generation_id=? order by a.created_at,a.id limit 8",owner,generation);}
    public List<Map<String,Object>> rows(String sql,Object...args) {return jdbc.queryForList(sql,args);}
    public int update(String sql,Object...args) {return jdbc.update(sql,args);}
    public void audit(UUID action,String event,String error,Long duration) {jdbc.update("insert into ai_tool_action_audit(action_id,event,error_code,duration_ms) values (?,?,?,?)",action,event,error,duration);}
    public List<LearningToolInvoker.Source> sources(Map<String,Object> row) {try{return json.readValue((String)row.get("sources_json"),new TypeReference<>(){});}catch(Exception invalid){throw new IllegalStateException("Cannot read tool source references");}}
    public JsonNode node(Map<String,Object> row,String key) {try{var value=(String)row.get(key);return value==null?json.nullNode():json.readTree(value);}catch(Exception invalid){throw new IllegalStateException("Cannot read action state");}}
    public Map<String,Object> object(Map<String,Object> row,String key) {var node=node(row,key);return node.isNull()?Map.of():json.convertValue(node,new TypeReference<>(){});}
    public String encode(Object value) {try{return json.writeValueAsString(value);}catch(Exception invalid){throw new IllegalStateException("Cannot encode action metadata");}}
}
