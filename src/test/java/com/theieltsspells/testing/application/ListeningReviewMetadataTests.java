package com.theieltsspells.testing.application;

import org.junit.jupiter.api.Test;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class ListeningReviewMetadataTests {
    private Map<String, Object> section() {
        return new LinkedHashMap<>(Map.of("audioUrl", "full.mp3", "audioMode", "FULL_AUDIO",
                "questionGroups", List.of(new LinkedHashMap<>(Map.of("answerConfig", Map.of(
                        "questionTimestamps", Map.of("11", "12:13"),
                        "questionReviewTimestamps", Map.of("11", "01:13")))))));
    }

    @Test void keepsLegacyAudioAndTimestampsWhenNoReviewMediaExists() {
        var section = section();
        ListeningReviewMetadata.apply(section, null, true);
        assertEquals("full.mp3", section.get("audioUrl"));
        assertFalse(section.containsKey("reviewAudio"));
        assertFalse(section.toString().contains("reviewAudioSeparate"));
        assertTrue(section.toString().contains("12:13"));
    }

    @Test void addsSectionReviewMediaWithoutReplacingFullExamMediaOrMutatingSnapshot() {
        var section = section();
        var media = Map.of("url", "part2.mp3", "filename", "P2.mp3", "durationSeconds", 376);
        var part = Map.<String, Object>of("reviewAudio", media);
        ListeningReviewMetadata.apply(section, part, true);
        assertEquals(media, section.get("reviewAudio"));
        assertEquals("full.mp3", section.get("audioUrl"));
        assertEquals("FULL_AUDIO", section.get("audioMode"));
        assertTrue(section.toString().contains("reviewAudioSeparate=true"));
        assertEquals(3, media.size());
    }

    @Test void withholdsReviewMediaAndLocalTimestampsWhileExamOrResultsAreHidden() {
        var section = section();
        ListeningReviewMetadata.apply(section, Map.of("reviewAudio", Map.of("url", "part2.mp3")), false);
        assertFalse(section.containsKey("reviewAudio"));
        assertFalse(section.toString().contains("questionReviewTimestamps"));
        assertTrue(section.toString().contains("12:13"));
    }

    @Test void retainsSectionOffsetForReviewInAContinuousRecording() {
        var section = section();
        ListeningReviewMetadata.apply(section, Map.of("reviewAudio", Map.of("url", "full.mp3", "offsetSeconds", 498.9)), true);
        assertTrue(section.toString().contains("reviewAudioOffsetSeconds=498.9"));
        assertEquals("full.mp3", section.get("audioUrl"));
        var hidden = section();
        ListeningReviewMetadata.apply(hidden, Map.of("reviewAudio", Map.of("url", "full.mp3", "offsetSeconds", 498.9)), false);
        assertFalse(hidden.toString().contains("reviewAudioOffsetSeconds"));
    }
}
