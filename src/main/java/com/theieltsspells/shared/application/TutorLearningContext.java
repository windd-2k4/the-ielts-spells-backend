package com.theieltsspells.shared.application;

import jakarta.validation.constraints.*;
import java.util.*;

/** Read-only exchange contract. Business modules authorize before constructing this projection. */
public final class TutorLearningContext {
    private TutorLearningContext() { }
    public enum Type { GENERAL, READING_QUESTION, LISTENING_QUESTION, WRITING_SUBMISSION, SPEAKING_SESSION, MISTAKE_ITEM, VOCABULARY_ITEM, LEARNING_ANALYSIS, ADAPTIVE_PROFILE, KNOWLEDGE_COMPONENT, ADAPTIVE_RECOMMENDATION }
    public record Ref(@NotNull Type type, UUID resourceId, @Size(max=500) String questionKey, UUID testVersionId) { }
    public record Evidence(String id,String sourceType,String sourceId,UUID testVersionId,String sectionKey,String paragraphKey,
            String excerpt,Integer start,Integer end,Double timestamp,String label,String href) { }
    public record Context(int schemaVersion,Ref reference,String label,String authorization,String availability,
            int sizeBytes,String href,Map<String,Object> data,List<Evidence> evidence,List<String> limitations) {
        @Override public String toString() { return "TutorContext[redacted]"; }
    }
    public record Option(Ref reference,String label) { }
    public static String text(Object source) {return org.jsoup.Jsoup.parse(Objects.toString(source, "")).text();}
    public static ResourceNotFoundException unavailable() { return new ResourceNotFoundException("Ngữ cảnh không còn được phép truy cập hoặc chưa công bố."); }
}
