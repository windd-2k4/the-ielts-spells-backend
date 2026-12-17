package com.theieltsspells.aimentor.application.conversation;

import com.theieltsspells.aimentor.application.access.TutorAiSelection;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.*;

public final class ConversationTypes {
    private ConversationTypes() { }
    public enum Status { PENDING, STREAMING, COMPLETED, CANCELLED, FAILED, INTERRUPTED;
        public boolean terminal() { return this!=PENDING&&this!=STREAMING; }
    }
    public record Conversation(UUID id,String title,boolean archived,long revision,Instant createdAt,Instant updatedAt) { }
    public record Create(@Size(max=120) String title) { }
    public record Update(@NotBlank @Size(max=120) String title,boolean archived,@PositiveOrZero long revision) { }
    public record Send(@NotNull UUID clientRequestId,@NotBlank @Size(max=4000) String text,@Valid TutorAiSelection selection,String learningConsentVersion,String learningConsentProvider,boolean toolsEnabled) {
        public Send(UUID id,String text,TutorAiSelection selection) {this(id,text,selection,null,null,false);}
        public Send(UUID id,String text,TutorAiSelection selection,String consent,String provider) {this(id,text,selection,consent,provider,false);}
    }
    public record Regenerate(@NotNull UUID clientRequestId,@Valid TutorAiSelection selection,String learningConsentVersion,String learningConsentProvider) { public Regenerate(UUID id,TutorAiSelection selection) {this(id,selection,null,null);} }
    public record Feedback(@Pattern(regexp="HELPFUL|NOT_HELPFUL") String value) { }
    public record Generation(UUID id,UUID conversationId,UUID userMessageId,Status status,String source,String provider,
            String model,UUID usageRequestId,Long inputTokens,Long outputTokens,boolean contextTruncated,
            String errorCode,long eventSequence,Instant createdAt,Instant finishedAt,LearningContextService.Pinned learningContext,boolean toolsEnabled) {
        public Generation(UUID id,UUID conversationId,UUID userMessageId,Status status,String source,String provider,String model,UUID usageRequestId,
                Long inputTokens,Long outputTokens,boolean contextTruncated,String errorCode,long eventSequence,Instant createdAt,Instant finishedAt,LearningContextService.Pinned context) {
            this(id,conversationId,userMessageId,status,source,provider,model,usageRequestId,inputTokens,outputTokens,contextTruncated,errorCode,eventSequence,createdAt,finishedAt,context,false);
        }
    }
    public record Message(UUID id,String role,String content,String feedback,long position,Instant createdAt,Generation generation) { }
    public record History(Conversation conversation,List<Message> messages,boolean earlierMessagesAvailable,com.theieltsspells.shared.application.TutorLearningContext.Context context) { }
    public record Event(long sequence,String type,Map<String,Object> data) { }
}
