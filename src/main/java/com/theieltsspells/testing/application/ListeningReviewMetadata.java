package com.theieltsspells.testing.application;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Optional review-only media from the published version; delivery media stays unchanged. */
final class ListeningReviewMetadata {
    private ListeningReviewMetadata() { }

    @SuppressWarnings("unchecked")
    static void apply(Map<String, Object> section, Map<String, Object> part, boolean visible) {
        Object candidate = part == null ? null : part.get("reviewAudio");
        boolean separate = candidate instanceof Map<?, ?> audio
                && audio.get("url") instanceof String url && !url.isBlank();
        if (visible && separate) {
            var source = (Map<?, ?>) candidate;
            var media = new LinkedHashMap<String, Object>();
            for (String key : List.of("url", "filename", "durationSeconds", "offsetSeconds")) {
                if (source.get(key) != null) media.put(key, source.get(key));
            }
            section.put("reviewAudio", media);
        }
        if (section.get("questionGroups") instanceof List<?> groups) {
            for (Object item : groups) {
                if (!(item instanceof Map<?, ?> group) || !(group.get("answerConfig") instanceof Map<?, ?> raw)) continue;
                var config = new LinkedHashMap<String, Object>((Map<String, Object>) raw);
                if (!visible) config.remove("questionReviewTimestamps");
                if (visible && separate) {
                    config.put("reviewAudioSeparate", true);
                    Object offset = ((Map<?, ?>) candidate).get("offsetSeconds");
                    if (offset instanceof Number number && Double.isFinite(number.doubleValue()) && number.doubleValue() >= 0) {
                        config.put("reviewAudioOffsetSeconds", number.doubleValue());
                    }
                }
                ((Map<String, Object>) group).put("answerConfig", config);
            }
        }
    }
}
