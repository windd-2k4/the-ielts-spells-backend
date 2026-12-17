package com.theieltsspells.testing.application.dto;

import java.util.List;

public record SpeakingVocabLookupResponse(
        String query,
        String direction,
        String mainTranslation,
        String phonetic,
        String partOfSpeech,
        List<String> synonyms,
        List<ExampleItem> examples,
        com.theieltsspells.shared.ai.AiExecutionMetadata aiAccess
) {
    public SpeakingVocabLookupResponse(String query,String direction,String mainTranslation,String phonetic,String partOfSpeech,
            List<String> synonyms,List<ExampleItem> examples) {this(query,direction,mainTranslation,phonetic,partOfSpeech,synonyms,examples,null);}
    public SpeakingVocabLookupResponse withAccess(com.theieltsspells.shared.ai.AiExecutionMetadata access) {
        return new SpeakingVocabLookupResponse(query,direction,mainTranslation,phonetic,partOfSpeech,synonyms,examples,access);
    }
    public record ExampleItem(
            String english,
            String vietnamese
    ) {}
}
