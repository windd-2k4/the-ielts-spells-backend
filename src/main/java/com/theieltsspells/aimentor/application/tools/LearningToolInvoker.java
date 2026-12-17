package com.theieltsspells.aimentor.application.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.aimentor.application.conversation.LearningContextService;
import com.theieltsspells.adaptivelearning.TutorAdaptiveSource;
import com.theieltsspells.progress.TutorVocabularyActions;
import com.theieltsspells.reporting.TutorLearningAnalysis;
import com.theieltsspells.shared.application.ConflictException;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import com.theieltsspells.shared.application.TutorLearningContext.*;
import com.theieltsspells.testing.TutorLearningSources;
import com.theieltsspells.testing.TutorPracticeActions;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.*;

/** Only owner public facades are called here. No business SQL, HTTP dispatch or direct FSRS/mastery writes. */
@Service
@RequiredArgsConstructor
public class LearningToolInvoker {
    private final LearningContextService contexts;
    private final TutorVocabularyActions vocabulary;
    private final TutorPracticeActions practice;
    private final TutorAdaptiveSource adaptive;
    private final TutorLearningAnalysis analysis;
    private final TutorLearningSources testing;
    private final ObjectMapper json;
    public record Source(String kind,LearningContextService.Snapshot context,List<UUID> cardIds,String revision,JsonNode parameters) {
        public Source(String kind,LearningContextService.Snapshot context,List<UUID> ids,String revision) {this(kind,context,ids,revision,null);}
    }
    public record Read(Map<String,Object> output,List<Source> sources) { }
    public record Prepared(Map<String,Object> preview,Map<String,Object> privateData,String resourceRevision,List<Source> sources) { }
    public record Result(String kind,UUID id,Map<String,Object> data) { }

    public Read read(UUID owner,String tool,JsonNode args) {
        switch(tool) {
            case "get_study_goal": {
                var goals=analysis.goals(owner);
                var data=new LinkedHashMap<String,Object>();data.put("overall",goals.overall());data.put("reading",goals.reading());data.put("href",goals.href());data.put("kind","CURRENT_TARGETS_NOT_ACHIEVED_BANDS");
                return new Read(data,List.of(new Source("GOAL",null,List.of(),hash(data))));
            }
            case "search_vocabulary","get_due_flashcards": {
                var snapshot=tool.equals("search_vocabulary")?vocabulary.search(owner,text(args,"query"),uuid(args,"topicId")):vocabulary.due(owner,uuid(args,"topicId"));
                return new Read(snapshot.data(),List.of(new Source("VOCABULARY",null,snapshot.cardIds(),snapshot.revision())));
            }
            case "search_practice_questions": {
                var candidates=practice.search(owner,text(args,"questionType"),uuid(args,"versionId"),null);
                var output=Map.<String,Object>of("groups",candidates,"limit",5,"scope","PUBLISHED_AVAILABLE_READING_GROUPS","limitation","Không tách nhóm câu hoặc passage; chưa khởi tạo phiên luyện.");
                return new Read(output,List.of(new Source("PRACTICE_SEARCH",null,List.of(),hash(output),json.valueToTree(Map.of("arguments",args,"candidates",candidates)))));
            }
            case "get_mistake_summary": {
                var options=testing.mistakeOptions(owner).stream().limit(2).toList();
                var refs=options.stream().map(o->o.reference()).toList();
                var sources=new ArrayList<Source>();var mistakes=new ArrayList<Object>();
                for(var ref:refs) {
                    var items=testing.items(owner,ref).stream().limit(3).toList();
                    mistakes.add(Map.of("attemptId",ref.resourceId(),"questions",items));
                    // Each source is a concrete released incorrect question, not a mutable notebook flag.
                    for(var item:items){if(sources.size()<6)sources.add(contextSource(owner,item.reference()));}
                }
                return new Read(Map.of("mistakes",mistakes,"attemptLimit",2,"questionLimitPerAttempt",3,"scope","OWN_RELEASED_READING_MISTAKES"),List.copyOf(sources));
            }
            default: {
                Ref ref=switch(tool) {
                    case "get_learning_profile","get_recent_attempts","get_pending_assignments" -> new Ref(Type.LEARNING_ANALYSIS,owner,"DAYS_30",null);
                    case "get_adaptive_profile","get_adaptive_recommendations" -> new Ref(Type.ADAPTIVE_PROFILE,owner,null,null);
                    case "get_knowledge_component" -> new Ref(Type.KNOWLEDGE_COMPONENT,owner,text(args,"componentCode"),null);
                    case "get_question_evidence" -> testing.questionReference(owner,uuid(args,"attemptId"),text(args,"questionKey"));
                    default -> throw LearningToolRegistry.error("TOOL_NOT_ALLOWED","Công cụ chưa được phép sử dụng.");
                };
                var context=contexts.resolve(owner,ref);Map<String,Object> output;
                if(tool.equals("get_recent_attempts"))output=Map.of("sources",object(context.data().get("analysis")).get("sources"),"window","DAYS_30","scope","OWN_RELEASED_ATTEMPTS");
                else if(tool.equals("get_pending_assignments"))output=Map.of("assignments",object(context.data().get("analysis")).get("assignments"),"scope","CURRENT_AVAILABLE_SUBMITTED_COUNTS_NOT_NEW_ASSIGNMENTS");
                else if(tool.equals("get_adaptive_recommendations")) {
                    var data=object(context.data().get("adaptive"));var selected=new LinkedHashMap<String,Object>();selected.put("recommendation",data.get("recommendation"));selected.put("status",data.get("recommendationStatus"));selected.put("limitations",context.limitations());output=selected;
                } else if(tool.equals("get_adaptive_profile")) {
                    var data=json.convertValue(context.data().get("adaptive"),TutorAdaptiveSource.Adaptive.class);
                    var selected=new LinkedHashMap<String,Object>();selected.put("skill",data.skill());selected.put("sourceAttempts",data.sourceAttempts());selected.put("lastEvidenceAt",data.lastEvidenceAt());
                    selected.put("componentTotal",data.componentTotal());selected.put("componentsTruncated",data.componentsTruncated()||data.components().size()>4);selected.put("componentLimit",4);
                    selected.put("components",data.components().stream().limit(4).map(c->{var row=new LinkedHashMap<String,Object>();row.put("code",c.code());row.put("name",c.name());row.put("mastery",c.mastery());row.put("assessmentStatus",c.assessmentStatus());row.put("evidenceCount",c.evidenceCount());row.put("evidenceSupport",c.evidenceSupport());row.put("supportKind",c.supportKind());row.put("modelVersion",c.modelVersion());row.put("assessedAt",c.assessedAt());return row;}).toList());
                    selected.put("recommendation",data.recommendation());selected.put("recommendationStatus",data.recommendationStatus());selected.put("limitations",data.limitations());selected.put("scope","SUMMARY_SELECT_KNOWLEDGE_COMPONENT_FOR_DETAILS");output=selected;
                } else if(tool.equals("get_learning_profile")) {
                    var data=object(context.data().get("analysis"));var selected=new LinkedHashMap<String,Object>();for(String key:List.of("from","toExclusive","timezone","attemptCount","skills","questionTypes","goals","limitations"))selected.put(key,data.get(key));output=selected;
                } else output=context.data();
                return new Read(output,List.of(contextSource(context)));
            }
        }
    }
    public Prepared prepare(UUID owner,String tool,JsonNode args) {
        if(tool.equals("save_vocabulary")||tool.equals("create_flashcard")) {
            var target=vocabulary.prepare(owner,word(args));
            if(tool.equals("create_flashcard")&&target.existingCardId()!=null) {
                var existing=object(target.preview().get("existingContent"));
                if(Objects.toString(existing.get("meaning"),"").isBlank())throw LearningToolRegistry.error("VOCABULARY_MEANING_REQUIRED","Từ đã có nhưng thiếu nghĩa. Hãy bổ sung trong Sổ từ; công cụ sẽ không tự ghi đè.");
            }
            var privateData=new LinkedHashMap<String,Object>();privateData.put("existingCardId",target.existingCardId());
            return new Prepared(target.preview(),privateData,target.revision(),List.of());
        }
        UUID version=uuid(args,"versionId");String group=text(args,"groupKey");String type=text(args,"questionType");
        var sources=new ArrayList<Source>();UUID recommendation=uuid(args,"recommendationId");
        if(text(args,"componentCode")!=null) {
            if(version!=null||recommendation!=null)throw LearningToolRegistry.error("TOOL_ARGUMENTS_INVALID","Chọn một phạm vi: đề cụ thể hoặc thành phần kiến thức.");
            Ref ref=new Ref(Type.KNOWLEDGE_COMPONENT,owner,text(args,"componentCode"),null);
            var data=json.convertValue(contexts.resolve(owner,ref).data().get("adaptive"),TutorAdaptiveSource.Adaptive.class);
            if(data.recommendation()==null)throw new ResourceNotFoundException("Chưa có đề xuất khả dụng cho thành phần này.");
            recommendation=data.recommendation().id();sources.add(contextSource(owner,ref));
        }
        if(recommendation!=null) {
            if(version!=null||group!=null||type!=null)throw LearningToolRegistry.error("TOOL_ARGUMENTS_INVALID","Không ghép tham số đề khác vào đề xuất Adaptive.");
            var target=adaptive.practicePlan(owner,recommendation);version=target.versionId();group=target.groupKey();
            sources.add(contextSource(owner,new Ref(Type.ADAPTIVE_RECOMMENDATION,recommendation,null,null)));
        }
        boolean mistake=tool.equals("create_mistake_review");
        var target=practice.prepare(owner,version,group,type,args.path("count").asInt(10),mistake?uuid(args,"attemptId"):null,mistake?text(args,"questionKey"):null);
        if(target.source()!=null)sources.add(contextSource(owner,target.source()));
        var preview=new LinkedHashMap<String,Object>();preview.put("skill","READING");preview.put("title",target.title());preview.put("groupKey",target.groupKey());
        preview.put("requestedQuestions",target.requested());preview.put("actualQuestions",target.questionKeys().size());preview.put("suggestedMinutes",target.minutes());
        preview.put("selectionSource",mistake?"OWN_RELEASED_MISTAKE":recommendation==null?"PUBLISHED_BANK_FILTER":"OFFICIAL_ADAPTIVE_RECOMMENDATION");
        preview.put("limitation","Giữ nguyên nhóm câu và passage. Số câu thực tế có thể khác yêu cầu; thời lượng là gợi ý. Chỉ tạo sau khi xác nhận.");
        return new Prepared(preview,Map.of("plan",target),target.revision(),List.copyOf(sources));
    }
    public Result execute(UUID owner,UUID proposal,String tool,JsonNode arguments,JsonNode prepared) {
        if(tool.equals("save_vocabulary")||tool.equals("create_flashcard")) {
            UUID existing=prepared.path("existingCardId").isTextual()?UUID.fromString(prepared.path("existingCardId").asText()):null;
            var saved=vocabulary.save(owner,word(arguments),existing);
            return new Result("VOCABULARY_CARD",saved.cardId(),Map.of("term",saved.term(),"topicId",saved.topicId(),"created",saved.created(),"href","/student/flashcards","fsrsChanged",false));
        }
        var plan=json.convertValue(prepared.path("plan"),TutorPracticeActions.Plan.class);
        UUID id=practice.start(owner,proposal,plan);
        return new Result("READING_PRACTICE",id,Map.of("title",plan.title(),"questions",plan.questionKeys().size(),"href","/student/reading/attempts/"+id,"kind",plan.kind()));
    }
    public Source contextSource(UUID owner,Ref ref) {return contextSource(contexts.resolve(owner,ref));}
    private Source contextSource(Context context) {
        JsonNode parameters=null;
        if(context.reference().type()==Type.LEARNING_ANALYSIS) {
            var data=json.valueToTree(context.data()).path("analysis").path("sources");var ids=new ArrayList<String>();
            for(var source:data)ids.add(source.path("attemptId").asText());
            parameters=json.valueToTree(Map.of("attemptIds",ids));
        }
        return new Source("CONTEXT",contexts.capture(context),List.of(),null,parameters);
    }
    private void requireContextSources(UUID owner,Source source) {
        if(source.parameters()!=null&&source.parameters().has("attemptIds")) {
            var ids=new ArrayList<UUID>();for(var id:source.parameters().path("attemptIds"))ids.add(UUID.fromString(id.asText()));
            testing.requireReleasedAttempts(owner,ids);
        }
    }
    public void check(UUID owner,Source source) {
        switch(source.kind()) {
            case "CONTEXT" -> {requireContextSources(owner,source);contexts.checkSnapshot(owner,source.context());}
            case "VOCABULARY" -> {try{vocabulary.checkSource(owner,source.cardIds(),source.revision());}catch(ConflictException changed){throw new LearningContextService.SnapshotChanged();}}
            case "GOAL" -> {if(!Objects.equals(source.revision(),read(owner,"get_study_goal",json.createObjectNode()).sources().getFirst().revision()))throw new LearningContextService.SnapshotChanged();}
            case "PRACTICE_SEARCH" -> {
                for(var item:source.parameters().path("candidates"))if(practice.search(owner,null,UUID.fromString(item.path("versionId").asText()),item.path("groupKey").asText()).isEmpty())throw new ResourceNotFoundException("Nguồn bài luyện không còn khả dụng.");
                if(!source.revision().equals(hash(read(owner,"search_practice_questions",source.parameters().path("arguments")).output())))throw new LearningContextService.SnapshotChanged();
            }
            default -> throw new ResourceNotFoundException("Nguồn thao tác không còn hợp lệ.");
        }
    }
    public List<Source> refresh(UUID owner,List<Source> sources) {
        var result=new ArrayList<Source>();
        for(var source:sources) {
            if(source.kind().equals("CONTEXT")){requireContextSources(owner,source);result.add(contextSource(owner,source.context().reference()));}
            else if(source.kind().equals("VOCABULARY")) {
                try{vocabulary.checkSource(owner,source.cardIds(),source.revision());}catch(ConflictException changed){/* Same owned cards, numerical/content update needs a new preview. */}
                result.add(new Source("VOCABULARY",null,source.cardIds(),vocabulary.revision(owner)));
            } else if(source.kind().equals("PRACTICE_SEARCH")) {
                for(var item:source.parameters().path("candidates"))if(practice.search(owner,null,UUID.fromString(item.path("versionId").asText()),item.path("groupKey").asText()).isEmpty())throw new ResourceNotFoundException("Nguồn bài luyện không còn khả dụng.");
                result.addAll(read(owner,"search_practice_questions",source.parameters().path("arguments")).sources());
            } else result.addAll(read(owner,"get_study_goal",json.createObjectNode()).sources());
        }
        return List.copyOf(result);
    }
    public List<Map<String,Object>> topics(UUID owner) {return vocabulary.topics(owner);}
    private TutorVocabularyActions.Word word(JsonNode args) {return new TutorVocabularyActions.Word(uuid(args,"topicId"),text(args,"word"),text(args,"meaning"),text(args,"example"),text(args,"partOfSpeech"),text(args,"note"));}
    private UUID uuid(JsonNode args,String key) {return args.hasNonNull(key)?UUID.fromString(args.path(key).asText()):null;}
    private String text(JsonNode args,String key) {return args.hasNonNull(key)?args.path(key).asText():null;}
    private Map<String,Object> object(Object value) {return json.convertValue(value,new com.fasterxml.jackson.core.type.TypeReference<>(){});}
    private String hash(Object value) {try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(json.copy().configure(com.fasterxml.jackson.databind.SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS,true).writeValueAsBytes(value)));}catch(Exception invalid){throw new IllegalStateException("Cannot encode source revision");}}
}
