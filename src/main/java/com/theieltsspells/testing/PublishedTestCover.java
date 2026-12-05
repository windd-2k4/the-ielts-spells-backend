package com.theieltsspells.testing;

import com.theieltsspells.shared.persistence.enums.SkillType;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The same published-version illustration for catalog and attempt history. */
public final class PublishedTestCover {
    private PublishedTestCover() { }

    public static Map<String, Object> resolve(SkillType skill, Map<String, Object> content) {
        if (content == null) return Map.of();
        if (skill == SkillType.WRITING) {
            Object source = content.containsKey("tasks") ? content.get("tasks") : content.get("writingTasks");
            if (source instanceof List<?> values) {
                List<Map<?, ?>> tasks = values.stream().filter(Map.class::isInstance)
                        .<Map<?, ?>>map(item -> (Map<?, ?>) item).toList();
                Map<?, ?> task = tasks.stream()
                        .filter(item -> item.get("taskNo") instanceof Number number && number.intValue() == 1)
                        .findFirst().orElse(tasks.isEmpty() ? Map.of() : tasks.getFirst());
                String image = text(task.get("imageUrl"), "");
                if (!image.isBlank()) return Map.of("fileUrl", image,
                        "altText", text(task.get("imageAltText"), "Ảnh minh họa Writing Task 1"));
            }
        }
        Map<String, Object> cover = new LinkedHashMap<>();
        if (content.get("coverImage") instanceof Map<?, ?> values) {
            values.forEach((key, value) -> { if (key instanceof String name) cover.put(name, value); });
        }
        return cover;
    }

    private static String text(Object value, String fallback) {
        return value instanceof String text && !text.isBlank() ? text : fallback;
    }
}
