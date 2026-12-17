package com.theieltsspells.adaptivelearning.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.adaptivelearning.application.dto.AdaptiveStudioDtos.*;
import com.theieltsspells.adaptivelearning.domain.MasteryUpdatePolicy;
import com.theieltsspells.shared.application.ConflictException;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import com.theieltsspells.shared.web.PageResponse;
import com.theieltsspells.testing.AdaptiveReadingPractice;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdaptiveStudioService {
    private final JdbcTemplate jdbc;
    private final MasteryPolicies policies;
    private final AssessmentPolicy assessment;
    private final ObjectMapper mapper;
    private final AdaptiveReadingPractice testing;

    public Policy policy() {
        return new Policy(policies.activeVersion(), MasteryUpdatePolicy.MASTERY_THRESHOLD,
                policies.active().algorithm().equals("v1") ? MasteryUpdatePolicy.retainedWeight() : null,
                policies.active().algorithm().equals("v1") ? MasteryUpdatePolicy.evidenceWeight() : null, policies.active().supportCap(),
                "Điểm ưu tiên = mức yếu đã đủ bằng chứng × trọng số tác động + điểm ôn lại cho kiến thức đã đạt. Sơ bộ dùng ngân sách bổ sung bằng chứng; không dùng tiên quyết.",
                false, false, mapper.convertValue(policies.active(),new TypeReference<Map<String,Object>>() {}),
                "EVIDENCE_SUPPORT_NOT_CALIBRATED",2,jdbc.queryForList("select version from adaptive_mastery_policies order by version",String.class),assessment.confirmation(),assessment.version());
    }

    @Transactional
    public String createComponent(ComponentWrite request, UUID actor) {
        String code = "reading.component-" + UUID.randomUUID();
        jdbc.update("insert into adaptive_knowledge_components(code,name,description,skill,active) values(?,?,?,'READING',?)",
                code, request.name().trim(), request.description(), request.active());
        audit(actor, "CREATE", "COMPONENT", code, "Thêm đơn vị kiến thức: " + request.name().trim(), null, request);
        return code;
    }

    @Transactional
    public void updateComponent(String code, ComponentWrite request, UUID actor) {
        var previous = jdbc.queryForList("select name,description,active from adaptive_knowledge_components where code=?", code);
        if (previous.isEmpty()) throw new ResourceNotFoundException("Không tìm thấy đơn vị kiến thức");
        jdbc.update("update adaptive_knowledge_components set name=?,description=?,active=?,updated_at=now() where code=?",
                request.name().trim(), request.description(), request.active(), code);
        audit(actor, "UPDATE", "COMPONENT", code, "Cập nhật đơn vị kiến thức: " + request.name().trim(), previous.getFirst(), request);
    }

    @Transactional
    public void createRelation(RelationWrite request, UUID actor) {
        modelLock();
        if (request.prerequisiteCode().equals(request.targetCode())) throw new ConflictException("Kiến thức không thể liên kết với chính nó");
        requireComponent(request.prerequisiteCode()); requireComponent(request.targetCode());
        if ("PREREQUISITE".equals(request.relationType())) {
            Boolean cycle = jdbc.queryForObject("""
                    with recursive reachable(code) as (
                      select target_code from adaptive_knowledge_relations where prerequisite_code=? and relation_type='PREREQUISITE'
                      union
                      select relation.target_code from adaptive_knowledge_relations relation join reachable on relation.prerequisite_code=reachable.code
                      where relation.relation_type='PREREQUISITE'
                    ) select exists(select 1 from reachable where code=?)
                    """, Boolean.class, request.targetCode(), request.prerequisiteCode());
            if (Boolean.TRUE.equals(cycle)) throw new ConflictException("Quan hệ này tạo vòng lặp tiên quyết. Vui lòng chọn hướng khác.");
        }
        int inserted = jdbc.update("insert into adaptive_knowledge_relations(prerequisite_code,target_code,relation_type) values(?,?,?) on conflict do nothing",
                request.prerequisiteCode(), request.targetCode(), request.relationType());
        if (inserted == 0) throw new ConflictException("Quan hệ này đã tồn tại");
        audit(actor, "CREATE", "RELATION", relationKey(request), "Thêm quan hệ kiến thức", null, request);
    }

    @Transactional
    public void removeRelation(RelationWrite request, UUID actor) {
        modelLock();
        int removed = jdbc.update("delete from adaptive_knowledge_relations where prerequisite_code=? and target_code=? and relation_type=?",
                request.prerequisiteCode(), request.targetCode(), request.relationType());
        if (removed == 0) throw new ResourceNotFoundException("Quan hệ không còn tồn tại");
        audit(actor, "REMOVE", "RELATION", relationKey(request), "Gỡ quan hệ kiến thức", request, null);
    }

    public List<AdaptiveReadingPractice.TestOption> tests(UUID actor) { return testing.publishedReadingTests(actor); }

    public PageResponse<Question> questions(UUID version, String query, int page, int size) {
        var explicit = new HashMap<String, String>();
        jdbc.query("select question_key,component_code from adaptive_question_knowledge_mappings where test_version_id=? and primary_mapping",
                (org.springframework.jdbc.core.RowCallbackHandler) rs -> explicit.put(rs.getString(1), rs.getString(2)), version);
        var fallback = new HashMap<String, String>();
        jdbc.query("select question_type,component_code from adaptive_question_type_mappings",
                (org.springframework.jdbc.core.RowCallbackHandler) rs -> fallback.put(rs.getString(1), rs.getString(2)));
        String search = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        var all = testing.questions(version).stream().map(q -> new Question(q.key(), q.number(), q.type(), q.prompt(),
                        explicit.getOrDefault(q.key(), fallback.get(q.type())), explicit.containsKey(q.key())))
                .filter(q -> search.isEmpty() || (q.prompt() + " " + q.number() + " " + q.type()).toLowerCase(Locale.ROOT).contains(search)).toList();
        return slice(all, page, size);
    }

    @Transactional
    public void mapQuestion(UUID version, String key, MappingWrite request, UUID actor) {
        modelLock();
        if (testing.questions(version).stream().noneMatch(q -> q.key().equals(key))) throw new ResourceNotFoundException("Không tìm thấy câu hỏi trong đề Reading đã xuất bản");
        String code = request.componentCode() == null || request.componentCode().isBlank() ? null : request.componentCode().trim();
        if (code != null) requireComponent(code);
        var previous = jdbc.queryForList("select component_code from adaptive_question_knowledge_mappings where test_version_id=? and question_key=? and primary_mapping", version, key);
        jdbc.update("delete from adaptive_question_knowledge_mappings where test_version_id=? and question_key=? and primary_mapping", version, key);
        if (code != null) jdbc.update("insert into adaptive_question_knowledge_mappings(test_version_id,question_key,component_code,primary_mapping) values(?,?,?,true) on conflict(test_version_id,question_key,component_code) do update set primary_mapping=true", version, key, code);
        audit(actor, code == null ? "CLEAR" : "UPDATE", "QUESTION_MAPPING", version + ":" + key,
                code == null ? "Dùng ánh xạ mặc định của dạng câu hỏi" : "Cập nhật ánh xạ riêng cho câu hỏi",
                previous.isEmpty() ? null : previous.getFirst(), request);
    }

    public PageResponse<Activity> activities(UUID actor, String query, String component, String status, int page, int size) {
        var args = new ArrayList<Object>();
        var where = new StringBuilder(" where true");
        if (query != null && !query.isBlank()) { where.append(" and lower(mapping.title || ' ' || component.name) like ?"); args.add("%" + query.trim().toLowerCase(Locale.ROOT) + "%"); }
        if (component != null && !component.isBlank()) { where.append(" and mapping.component_code=?"); args.add(component); }
        if ("ACTIVE".equals(status) || "INACTIVE".equals(status)) { where.append(" and mapping.active=?"); args.add("ACTIVE".equals(status)); }
        var available = testing.publishedReadingTests(actor);
        return page("""
                select mapping.*,component.name component_name from adaptive_content_mappings mapping
                join adaptive_knowledge_components component on component.code=mapping.component_code
                """ + where + " order by mapping.active desc,mapping.priority desc,mapping.updated_at desc,mapping.id", args, page, size,
                (rs, ignored) -> {
                    String type = rs.getString("target_type"), href = rs.getString("href");
                    UUID target = rs.getObject("target_id", UUID.class);
                    Integer count = availability(type, target, href, available);
                    String state = count == null ? ("PRACTICE_FILTER".equals(type) || "TEST_VERSION".equals(type) ? "UNVERIFIED" : "REFERENCE") : count > 0 ? "AVAILABLE" : "NO_CONTENT";
                    return new Activity(rs.getObject("id", UUID.class), rs.getString("component_code"), rs.getString("component_name"),
                            rs.getString("title"), type, target, href, rs.getObject("duration_minutes", Integer.class), rs.getString("difficulty"),
                            rs.getInt("priority"), rs.getBoolean("active"), count, state);
                });
    }

    private Integer availability(String type, UUID target, String href, List<AdaptiveReadingPractice.TestOption> tests) {
        if ("TEST_VERSION".equals(type)) return target == null ? 0 : (int) tests.stream().filter(t -> t.ready() && t.versionId().equals(target)).count();
        if (!"PRACTICE_FILTER".equals(type)) return null;
        try {
            var uri = URI.create(href);
            if (uri.isAbsolute() || !"/student/practice".equals(uri.getPath())) return 0;
            var params = new HashMap<String, String>();
            if (uri.getRawQuery() != null) for (String part : uri.getRawQuery().split("&")) {
                var pair = part.split("=", 2);
                params.put(URLDecoder.decode(pair[0], StandardCharsets.UTF_8), pair.length > 1 ? URLDecoder.decode(pair[1], StandardCharsets.UTF_8) : "");
            }
            if (!"READING".equalsIgnoreCase(params.getOrDefault("skill", "READING"))) return 0;
            // Other selectors are resolved by Testing at start time, never guessed by this coverage count.
            if (params.keySet().stream().anyMatch(k -> !Set.of("skill", "questionTypes").contains(k))) return null;
            var types = params.getOrDefault("questionTypes", "").split(",");
            return (int) tests.stream().filter(t -> t.ready() && (types.length == 0 || types[0].isBlank() || Arrays.stream(types).anyMatch(t.questionTypes()::contains))).count();
        } catch (IllegalArgumentException exception) { return 0; }
    }

    public List<MatrixState> matrix(List<UUID> learners) {
        if (learners.isEmpty()) return List.of();
        if (learners.size() > 50) throw new ConflictException("Chỉ so sánh tối đa 50 học viên trong một lần");
        String placeholders = String.join(",", Collections.nCopies(learners.size(), "?"));
        return jdbc.query("select * from adaptive_learner_knowledge_states where learner_id in (" + placeholders + ") order by learner_id,component_code",
                (rs, ignored) -> new MatrixState(rs.getObject("learner_id", UUID.class), rs.getString("component_code"), rs.getBigDecimal("mastery_probability"),
                        rs.getBigDecimal("confidence"), rs.getInt("evidence_count"), rs.getInt("correct_count"), rs.getObject("last_evidence_at", OffsetDateTime.class),rs.getString("model_version"),assessment.confirmation()), learners.toArray());
    }

    public PageResponse<Evidence> evidence(UUID learner, String component, Boolean correct, int page, int size) {
        var args = new ArrayList<Object>(); args.add(learner);
        String where = " where event.learner_id=? and event.processed_at is not null";
        if (component != null && !component.isBlank()) { where += " and coalesce(explicit.component_code,fallback.component_code)=?"; args.add(component); }
        if (correct != null) { where += " and evidence->>'correct'=?"; args.add(correct.toString()); }
        return page("""
                select event.attempt_id,(event.payload->>'testVersionId')::uuid version_id,event.payload->>'title' title,
                  evidence->>'questionKey' question_key,evidence->>'questionType' question_type,
                  evidence->>'answered' answered,evidence->>'correct' correct,
                  coalesce(explicit.component_code,fallback.component_code) component_code,event.occurred_at,event.source
                from adaptive_learning_events event
                cross join lateral jsonb_array_elements(event.payload->'evidence') evidence
                left join adaptive_question_knowledge_mappings explicit on explicit.test_version_id=(event.payload->>'testVersionId')::uuid
                  and explicit.question_key=evidence->>'questionKey' and explicit.primary_mapping
                left join adaptive_question_type_mappings fallback on fallback.question_type=evidence->>'questionType'
                """ + where + " order by event.occurred_at desc,event.attempt_id,evidence->>'questionKey'", args, page, size,
                (rs, ignored) -> new Evidence(rs.getObject("attempt_id", UUID.class), rs.getObject("version_id", UUID.class), rs.getString("title"),
                        rs.getString("question_key"), rs.getString("question_type"), rs.getString("component_code"),
                        rs.getString("correct") == null ? null : Boolean.valueOf(rs.getString("correct")), Boolean.parseBoolean(rs.getString("answered")),
                        rs.getObject("occurred_at", OffsetDateTime.class),rs.getString("source")));
    }

    public PageResponse<Decision> decisions(UUID learner, String status, int page, int size) {
        var args = new ArrayList<Object>(); args.add(learner);
        String where = " where recommendation.learner_id=?";
        if (status != null && !status.isBlank() && !"ALL".equals(status)) { where += " and recommendation.status=?"; args.add(status); }
        return page("""
                select recommendation.*,component.name component_name,mapping.priority current_priority,
                  recommendation.mastery_before_start mastery_before
                from adaptive_recommendations recommendation
                join adaptive_knowledge_components component on component.code=recommendation.component_code
                left join adaptive_content_mappings mapping on mapping.id=recommendation.content_mapping_id
                """ + where + " order by recommendation.created_at desc,recommendation.id", args, page, size,
                (rs, ignored) -> new Decision(rs.getObject("id", UUID.class), rs.getString("component_code"), rs.getString("component_name"),
                        rs.getString("title"), rs.getString("reason"), rs.getString("status"), rs.getString("decision_source"), rs.getString("model_version"),
                        rs.getBigDecimal("mastery_at_decision"), rs.getBigDecimal("confidence_at_decision"), rs.getObject("duration_minutes", Integer.class),
                        rs.getString("difficulty"), rs.getObject("source_attempt_id", UUID.class), rs.getObject("practice_attempt_id", UUID.class),
                        rs.getObject("created_at", OffsetDateTime.class), rs.getObject("accepted_at", OffsetDateTime.class), rs.getObject("completed_at", OffsetDateTime.class),
                        rs.getBigDecimal("mastery_before"), rs.getBigDecimal("mastery_after"), rs.getObject("current_priority", Integer.class),rs.getObject("confirmation_evidence_threshold",Integer.class),rs.getObject("evidence_count_after",Integer.class),rs.getString("assessment_policy_version"),rs.getObject("evidence_count_at_decision",Integer.class),readMap(rs.getString("reason_details"))));
    }

    public Simulation simulate(SimulationRequest request) {
        requireComponent(request.componentCode());
        boolean active = Boolean.TRUE.equals(jdbc.queryForObject("select active from adaptive_knowledge_components where code=?", Boolean.class, request.componentCode()));
        var titles = jdbc.query("select title from adaptive_content_mappings where component_code=? and active order by priority desc,created_at limit 1",
                (rs, ignored) -> rs.getString(1), request.componentCode());
        var steps = new ArrayList<SimulationStep>();
        String version=request.modelVersion()==null ? policies.activeVersion() : request.modelVersion();
        var policy=policies.get(version);
        var recent=request.initialRecentOutcomes()==null ? List.<Boolean>of() : request.initialRecentOutcomes();
        if (policy.algorithm().equals("v2") && recent.size()!=Math.min(request.initialEvidenceCount(),policy.recentWindow()))
            throw new ConflictException("Cần cung cấp đúng cửa sổ kết quả gần đây để mô phỏng v2");
        if (request.questionTypes()!=null && request.questionTypes().size()!=request.answers().size())
            throw new ConflictException("Mỗi đáp án cần một dạng câu tương ứng");
        var state=new com.theieltsspells.adaptivelearning.domain.MasteryKernel.State(request.initialMastery(),request.initialEvidenceCount(),0,recent);
        steps.add(step(0,null,state,policy,active && !titles.isEmpty()));
        for (int i=0;i<request.answers().size();i++) {
            boolean correct=request.answers().get(i);
            String type=request.questionTypes()==null ? "UNSPECIFIED" : request.questionTypes().get(i);
            state=com.theieltsspells.adaptivelearning.domain.MasteryKernel.update(policy,state,type,true,correct);
            steps.add(step(steps.size(),correct,state,policy,active && !titles.isEmpty()));
        }
        return new Simulation(version,MasteryUpdatePolicy.MASTERY_THRESHOLD,
                policy.algorithm().equals("v1") ? MasteryUpdatePolicy.retainedWeight() : null,
                policy.algorithm().equals("v1") ? MasteryUpdatePolicy.evidenceWeight() : null, steps,
                titles.isEmpty() ? null : titles.getFirst(),active,
                "Chung kernel với engine và tính lại. Chỉ số hỗ trợ bằng chứng không phải xác suất hiệu chuẩn. Dưới 2 câu chưa đánh giá. Không quy đổi mastery thành band.");
    }

    private SimulationStep step(int index,Boolean correct,com.theieltsspells.adaptivelearning.domain.MasteryKernel.State state,
            com.theieltsspells.adaptivelearning.domain.MasteryKernel.Policy policy,boolean mapped) {
        return new SimulationStep(index,correct,state.mastery(),
                com.theieltsspells.adaptivelearning.domain.MasteryKernel.support(policy,state),state.count(),
                mapped && com.theieltsspells.adaptivelearning.domain.AssessmentRules.eligible(state.mastery().doubleValue(),state.count(),assessment.confirmation(),policy.algorithm().equals("v1") ? 1 : 2),assessment.confirmation());
    }

    @Transactional
    public void audit(UUID actor, String action, String type, String key, String summary, Object before, Object after) {
        jdbc.update("insert into adaptive_model_audit(actor_id,action,object_type,object_key,summary,before_value,after_value) values(?,?,?,?,?,cast(? as jsonb),cast(? as jsonb))",
                actor, action, type, key, summary, json(before), json(after));
    }

    public PageResponse<Audit> auditHistory(String type, int page, int size) {
        var args = new ArrayList<Object>();
        String where = "";
        if (type != null && !type.isBlank()) { where = " where object_type=?"; args.add(type); }
        return page("select * from adaptive_model_audit" + where + " order by occurred_at desc,id", args, page, size,
                (rs, ignored) -> new Audit(rs.getObject("id", UUID.class), rs.getObject("actor_id", UUID.class), rs.getString("action"),
                        rs.getString("object_type"), rs.getString("object_key"), rs.getString("summary"), readMap(rs.getString("before_value")),
                        readMap(rs.getString("after_value")), rs.getObject("occurred_at", OffsetDateTime.class)));
    }

    private <T> PageResponse<T> page(String sql, List<Object> args, int page, int size, RowMapper<T> mapping) {
        int safeSize = Math.max(1, Math.min(size, 100)), safePage = Math.max(0, page);
        Long total = jdbc.queryForObject("select count(*) from (" + sql + ") studio_rows", Long.class, args.toArray());
        var queryArgs = new ArrayList<>(args); queryArgs.add(safeSize); queryArgs.add((long) safePage * safeSize);
        var rows = jdbc.query(sql + " limit ? offset ?", mapping, queryArgs.toArray());
        long count = total == null ? 0 : total; int pages = (int) Math.ceil((double) count / safeSize);
        return new PageResponse<>(rows, safePage, safeSize, count, pages, safePage == 0, safePage + 1 >= pages);
    }

    private <T> PageResponse<T> slice(List<T> data, int page, int size) {
        int safeSize = Math.max(1, Math.min(size, 100)), safePage = Math.max(page, 0);
        int start = (int) Math.min((long) safePage * safeSize, data.size()), end = Math.min(start + safeSize, data.size());
        int pages = (int) Math.ceil((double) data.size() / safeSize);
        return new PageResponse<>(data.subList(start, end), safePage, safeSize, data.size(), pages, safePage == 0, safePage + 1 >= pages);
    }

    private void requireComponent(String code) {
        Integer count = jdbc.queryForObject("select count(*) from adaptive_knowledge_components where code=?", Integer.class, code);
        if (count == null || count == 0) throw new ResourceNotFoundException("Không tìm thấy đơn vị kiến thức");
    }

    private String relationKey(RelationWrite r) { return r.prerequisiteCode() + "|" + r.relationType() + "|" + r.targetCode(); }

    private void modelLock() {
        // ponytail: one model-write lock; use tenant-scoped locks if independent models are introduced.
        jdbc.query("select pg_advisory_xact_lock(86402025)", (org.springframework.jdbc.core.RowCallbackHandler) rs -> { });
    }

    private String json(Object value) {
        if (value == null) return null;
        try { return mapper.writeValueAsString(value); }
        catch (JsonProcessingException e) { throw new IllegalStateException("Không lưu được lịch sử mô hình", e); }
    }

    private Map<String, Object> readMap(String value) {
        if (value == null) return null;
        try { return mapper.readValue(value, new TypeReference<>() { }); }
        catch (JsonProcessingException e) { throw new IllegalStateException("Không đọc được lịch sử mô hình", e); }
    }
}
