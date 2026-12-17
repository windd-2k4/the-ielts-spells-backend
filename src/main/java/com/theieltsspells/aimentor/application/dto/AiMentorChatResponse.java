package com.theieltsspells.aimentor.application.dto;

import java.util.List;

public record AiMentorChatResponse(
        String enReply,
        String viReply,
        List<String> suggestedChips,
        List<VocabTip> extractedVocab,
        MicroQuest microQuest,
        ActionCard actionCard,
        String provider,
        com.theieltsspells.shared.ai.AiExecutionMetadata aiAccess
) {
    public AiMentorChatResponse(String enReply,String viReply,List<String> suggestedChips,List<VocabTip> extractedVocab,
            MicroQuest microQuest,ActionCard actionCard,String provider) {
        this(enReply,viReply,suggestedChips,extractedVocab,microQuest,actionCard,provider,null);
    }
    public AiMentorChatResponse withAccess(com.theieltsspells.shared.ai.AiExecutionMetadata access) {
        return new AiMentorChatResponse(enReply,viReply,suggestedChips,extractedVocab,microQuest,actionCard,provider,access);
    }
    public record VocabTip(String word, String pos, String meaningVi, String cefr) {}

    public record MicroQuest(
            String question,
            List<String> options,
            int correctIndex,
            String explanationVi
    ) {}

    public record ActionCard(
            String actionType,
            String title,
            String subtitle,
            String targetCefr
    ) {}
}
