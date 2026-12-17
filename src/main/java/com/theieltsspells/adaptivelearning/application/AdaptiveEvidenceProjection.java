package com.theieltsspells.adaptivelearning.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.adaptivelearning.domain.MasteryKernel;
import com.theieltsspells.shared.application.ReadingAttemptGradedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import java.time.OffsetDateTime;
import java.util.*;

/** Durable numeric v2 projection, independent of the selected v1/v2 reporting projection. */
@Service @RequiredArgsConstructor
public class AdaptiveEvidenceProjection {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final MasteryPolicies mastery;
    public record Snapshot(String code,MasteryKernel.State state,OffsetDateTime seen,Map<String,Integer> types) { }
    public String numericKey(UUID learner) {
        return jdbc.queryForObject("""
                select coalesce((select revision from adaptive_evidence_revisions where learner_id=?),0)::text
                  || ':' || mapping_revision::text || ':' ||
                  (select md5(parameters::text) from adaptive_mastery_policies where version='weighted-average-v2')
                from adaptive_engine_revisions where id
                """,String.class,learner);
    }
    public String selectionKey(UUID learner) {
        return numericKey(learner)+":"+jdbc.queryForObject("select content_revision::text from adaptive_engine_revisions where id",String.class);
    }
    public List<Snapshot> states(UUID learner) {
        String key=numericKey(learner);
        var found=jdbc.queryForList("select states::text from adaptive_rank_projections where learner_id=? and numeric_policy=?",String.class,learner,key);
        if(!found.isEmpty()) return decode(found.getFirst());
        var states=replay(learner);
        jdbc.update("""
                insert into adaptive_rank_projections(learner_id,evidence_revision,mapping_revision,numeric_policy,states)
                select ?,coalesce((select revision from adaptive_evidence_revisions where learner_id=?),0),mapping_revision,?,cast(? as jsonb)
                from adaptive_engine_revisions where id
                on conflict(learner_id) do update set evidence_revision=excluded.evidence_revision,
                 mapping_revision=excluded.mapping_revision,numeric_policy=excluded.numeric_policy,states=excluded.states,projected_at=now()
                """,learner,learner,key,json(states));
        return states;
    }
    // Package-visible to verify that unchanged refresh never invokes the real kernel replay.
    List<Snapshot> replay(UUID learner) {
        var numeric=mastery.get("weighted-average-v2");
        var fallback=new HashMap<String,String>();
        jdbc.query("select question_type,component_code from adaptive_question_type_mappings",(RowCallbackHandler)rs->fallback.put(rs.getString(1),rs.getString(2)));
        var values=new TreeMap<String,Snapshot>();
        for(var event:jdbc.query("select payload::text from adaptive_learning_events where learner_id=? order by occurred_at,attempt_id",(rs,i)->event(rs.getString(1)),learner)) {
            var explicit=new HashMap<String,String>();
            jdbc.query("select question_key,component_code from adaptive_question_knowledge_mappings where test_version_id=? and primary_mapping",(RowCallbackHandler)rs->explicit.put(rs.getString(1),rs.getString(2)),event.testVersionId());
            for(var answer:event.evidence()) {
                String code=explicit.getOrDefault(answer.questionKey(),fallback.get(answer.questionType()));
                if(code==null) continue;
                var old=values.getOrDefault(code,new Snapshot(code,MasteryKernel.State.initial(),null,Map.of()));
                var types=new HashMap<>(old.types());types.merge(answer.questionType(),1,Integer::sum);
                values.put(code,new Snapshot(code,MasteryKernel.update(numeric,old.state(),answer.questionType(),answer.answered(),answer.correct()),event.submittedAt(),types));
            }
        }
        return List.copyOf(values.values());
    }
    private ReadingAttemptGradedEvent event(String value) {try{return mapper.readValue(value,ReadingAttemptGradedEvent.class);}catch(Exception e){throw new IllegalStateException(e);}}
    private List<Snapshot> decode(String value) {try{return mapper.readValue(value,new com.fasterxml.jackson.core.type.TypeReference<>(){});}catch(Exception e){throw new IllegalStateException(e);}}
    private String json(Object value) {try{return mapper.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException(e);}}
}
