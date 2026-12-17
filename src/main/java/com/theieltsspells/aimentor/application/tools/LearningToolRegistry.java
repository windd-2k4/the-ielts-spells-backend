package com.theieltsspells.aimentor.application.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.theieltsspells.aimentor.application.access.AiAccessException;
import com.theieltsspells.shared.ai.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Closed, server-owned schemas. Model text cannot add tools, authority, URLs or executable handlers. */
@Service
public class LearningToolRegistry {
    public record Field(String type,int maximum,boolean required,boolean uuid) { }
    public record Definition(String id,String description,String classification,Map<String,Field> fields,
                             String requiredAuthority,String requiredContext,String scope,String confirmation,
                             int timeoutMs,int maxInputBytes,int maxOutputBytes,String idempotency,
                             boolean enabled,int schemaVersion,Map<String,Object> inputSchema,Map<String,Object> outputSchema) {
        public AiToolDefinition nativeDefinition() {return new AiToolDefinition(id,description,inputSchema);}
    }
    private final Map<String,Definition> tools;
    private final Set<String> extraModels;
    private final boolean enabled;
    private final ObjectMapper json;
    public LearningToolRegistry(ObjectMapper json,@Value("${AI_TUTOR_TOOLS_ENABLED:true}") boolean enabled,
            @Value("${AI_TUTOR_DISABLED_TOOLS:}") String disabled,@Value("${AI_TUTOR_NATIVE_TOOL_MODELS:}") String extra) {
        this.json=json;this.enabled=enabled;
        this.extraModels=Set.copyOf(Arrays.stream(extra.split(",")).map(String::strip).filter(s->!s.isBlank()).toList());
        Set<String> off=Set.copyOf(Arrays.stream(disabled.split(",")).map(String::strip).filter(s->!s.isBlank()).toList());
        var definitions=new LinkedHashMap<String,Definition>();
        register(definitions,off,"get_learning_profile","Read your authorized 30-day learning statistics and current goals.",false,Map.of());
        register(definitions,off,"get_recent_attempts","Read recent completed and released attempts from your learning analysis.",false,Map.of());
        register(definitions,off,"get_pending_assignments","Read your current available/submitted assignment counts; not a new assignment.",false,Map.of());
        register(definitions,off,"get_study_goal","Read saved overall and Reading target bands, never achieved bands.",false,Map.of());
        register(definitions,off,"get_mistake_summary","Read your released Reading mistake references; never answers from an active exam.",false,Map.of());
        register(definitions,off,"get_question_evidence","Read a released owned Reading/Listening question and existing evidence.",false,Map.of("attemptId",uuid(true),"questionKey",text(200,true)));
        register(definitions,off,"get_due_flashcards","Read due/new vocabulary queues through the existing SRS; never rate a card.",false,Map.of("topicId",uuid(false)));
        register(definitions,off,"search_vocabulary","Search only your vocabulary notebook. New meanings from AI are suggestions.",false,Map.of("query",text(120,false),"topicId",uuid(false)));
        register(definitions,off,"get_adaptive_profile","Read your current Reading mastery and evidence; never recalculate.",false,Map.of());
        register(definitions,off,"get_adaptive_recommendations","Read the actual current stored Adaptive recommendation and reason.",false,Map.of());
        register(definitions,off,"get_knowledge_component","Read one active Reading knowledge component and scoped descriptive relationships.",false,Map.of("componentCode",text(200,true)));
        register(definitions,off,"search_practice_questions","Search published available Reading groups, keeping passage and group intact.",false,Map.of("questionType",text(80,false),"versionId",uuid(false)));
        var word=new LinkedHashMap<String,Field>();word.put("word",text(200,true));word.put("meaning",text(1000,true));word.put("example",text(2000,false));word.put("partOfSpeech",text(80,false));word.put("note",text(2000,false));word.put("topicId",uuid(false));
        register(definitions,off,"save_vocabulary","PROPOSE saving a new word after explicit learner request. Never overwrite an existing word or claim it is saved before confirmation.",true,word);
        register(definitions,off,"create_flashcard","PROPOSE a vocabulary flashcard (front=word, back=meaning/example), after explicit request. Existing SRS schedules only human reviews.",true,word);
        register(definitions,off,"create_practice_session","PROPOSE Reading group practice after explicit request. Actual group count may differ from requested count. No questions are generated.",true,Map.of("count",integer(40,false),"versionId",uuid(false),"groupKey",text(200,false),"questionType",text(80,false),"recommendationId",uuid(false),"componentCode",text(200,false)));
        register(definitions,off,"create_mistake_review","PROPOSE a Reading group review containing a released owned incorrect question. Preserve the old attempt.",true,Map.of("count",integer(40,false),"attemptId",uuid(true),"questionKey",text(200,true)));
        tools=Collections.unmodifiableMap(definitions);
    }
    private static Field text(int max,boolean required) {return new Field("string",max,required,false);}
    private static Field uuid(boolean required) {return new Field("string",36,required,true);}
    private static Field integer(int max,boolean required) {return new Field("integer",max,required,false);}
    private void register(Map<String,Definition> target,Set<String> off,String id,String description,boolean write,Map<String,Field> fields) {
        var properties=new TreeMap<String,Object>();var required=new ArrayList<String>();
        fields.forEach((name,field)->{
            var schema=new LinkedHashMap<String,Object>();schema.put("type",field.type());
            if(field.type().equals("integer")){schema.put("minimum",1);schema.put("maximum",field.maximum());}
            else {schema.put("minLength",1);schema.put("maxLength",field.maximum());if(field.uuid())schema.put("format","uuid");}
            properties.put(name,schema);if(field.required())required.add(name);
        });
        Collections.sort(required);
        Map<String,Object> schema=Map.of("type","object","properties",properties,"required",required,"additionalProperties",false);
        target.put(id,new Definition(id,description,write?"WRITE":"READ",Map.copyOf(fields),"student","AUTHORIZED_SELF_LEARNING", "JWT_SUBJECT_ONLY",write?"EXPLICIT_BACKEND_CONFIRMATION":"NONE",
                write?10000:5000,8192,write?8192:6000,write?"DURABLE_PROPOSAL_AND_OWNER_TRANSACTION":"NO_BUSINESS_WRITE",enabled&&!off.contains(id),1,schema,
                outputSchema(write)));
    }
    private Map<String,Object> outputSchema(boolean write) {
        var properties=new LinkedHashMap<String,Object>();
        properties.put("id",Map.of("type","string","format","uuid"));properties.put("tool",Map.of("type","string"));properties.put("schemaVersion",Map.of("const",1));
        properties.put("classification",Map.of("const",write?"WRITE":"READ"));properties.put("revision",Map.of("type","integer","minimum",0));
        properties.put("status",Map.of("type","string","enum",write?List.of("AWAITING_CONFIRMATION","EXECUTING","SUCCEEDED","FAILED","CANCELLED","EXPIRED","REQUIRES_RECONCILIATION"):List.of("SUCCEEDED")));
        properties.put("preview",Map.of("type","object"));properties.put("result",Map.of("type","object"));properties.put("canConfirm",Map.of("type","boolean"));
        properties.put("freshness",Map.of("enum",List.of("CURRENT","STALE","DENIED")));properties.put("expiresAt",Map.of("type","string","format","date-time"));
        return Map.of("type","object","properties",properties,"required",List.of("id","tool","schemaVersion","classification","revision","status","preview","result","freshness","canConfirm","expiresAt"),"description","LearningAction envelope; typed domain preview/result contracts documented per tool. Nullable resource/confirmation metadata are additional fields.");
    }
    public boolean enabled() {return enabled;}
    public boolean nativeSupported(AiProvider provider,String model) {
        if(!enabled||provider==null||model==null||provider.custom())return false;
        if(extraModels.contains(provider.name()+":"+model))return true;
        return provider.equals(AiProvider.GEMINI)&&Set.of("gemini-2.5-flash","gemini-2.5-pro").contains(model)
                ||provider.equals(AiProvider.NVIDIA)&&model.equals("nvidia/nemotron-3.5-lightning-30b-a3b")
                ||provider.equals(AiProvider.OPENAI)&&Set.of("gpt-4.1","gpt-4.1-mini","gpt-4o","gpt-4o-mini").contains(model);
    }
    public List<Definition> inventory() {return List.copyOf(tools.values());}
    public List<AiToolDefinition> declarations(boolean writeAllowed) {return tools.values().stream().filter(Definition::enabled).filter(d->writeAllowed||d.classification().equals("READ")).map(Definition::nativeDefinition).toList();}
    public Definition require(String id) {var tool=tools.get(id);if(tool==null||!tool.enabled())throw error("TOOL_NOT_ALLOWED","Công cụ chưa được phép sử dụng.");return tool;}
    public ObjectNode validate(String id,JsonNode input) {
        var definition=require(id);
        if(input==null||!input.isObject()||input.toString().getBytes(StandardCharsets.UTF_8).length>definition.maxInputBytes())throw invalid();
        var canonical=json.createObjectNode();
        input.fieldNames().forEachRemaining(key->{if(!definition.fields().containsKey(key))throw invalid();});
        for(var name:new TreeSet<>(definition.fields().keySet())) {
            var field=definition.fields().get(name);var value=input.get(name);
            if(value==null){if(field.required())throw invalid();continue;}
            if(field.type().equals("integer")) {
                if(!value.isIntegralNumber()||!value.canConvertToInt()||value.intValue()<1||value.intValue()>field.maximum())throw invalid();
                canonical.put(name,value.intValue());
            } else {
                if(!value.isTextual())throw invalid();String text=value.textValue().strip();
                if(text.isBlank()||text.length()>field.maximum()||text.indexOf('\0')>=0)throw invalid();
                if(field.uuid())try{String normalized=UUID.fromString(text).toString();if(!normalized.equalsIgnoreCase(text))throw invalid();text=normalized;}catch(IllegalArgumentException invalid){throw invalid();}
                canonical.put(name,text);
            }
        }
        return canonical;
    }
    public static AiAccessException error(String code,String message) {return new AiAccessException(HttpStatus.UNPROCESSABLE_ENTITY,code,message);}
    private AiAccessException invalid() {return error("TOOL_ARGUMENTS_INVALID","Tham số thao tác chưa hợp lệ hoặc thiếu thông tin. Hãy bổ sung yêu cầu.");}
}
