package com.theieltsspells.testing.application;

import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Set;

/** Server-side scorer for the normalized Reading version model. */
final class ReadingAutoGrader {

    Evaluation evaluate(QuestionDefinition question, JsonNode answer) {
        var actual = normalizedValues(answer);
        if (actual.isEmpty()) {
            return new Evaluation(false, BigDecimal.ZERO, actual);
        }

        actual = canonicalOptions(question, actual);
        var expected = canonicalOptions(question, normalize(question.correctAnswers()));
        var accepted = canonicalOptions(question, normalize(question.acceptableAnswers()));
        boolean correct;
        if ("MULTIPLE_ANSWERS".equals(question.typeFormat()) && answer.has("value") && !answer.has("values")) {
            correct = actual.size() == 1 && expected.contains(actual.getFirst());
        } else if (isMultiple(question)) {
            correct = new LinkedHashSet<>(actual).equals(new LinkedHashSet<>(expected));
        } else {
            correct = actual.size() == 1 && (expected.contains(actual.getFirst()) || accepted.contains(actual.getFirst()));
        }
        return new Evaluation(correct, correct ? question.maxScore() : BigDecimal.ZERO, actual);
    }

    /** One answer per numbered IELTS slot; repeated cluster payloads must not earn repeated marks. */
    Map<String, String> multipleAnswerSlots(List<QuestionDefinition> questions, Map<String, JsonNode> answers) {
        var slots = new LinkedHashMap<String, String>();
        var groups = new LinkedHashMap<String, List<QuestionDefinition>>();
        questions.stream().filter(q -> "MULTIPLE_ANSWERS".equals(q.typeFormat()))
                .forEach(q -> groups.computeIfAbsent(q.groupKey(), ignored -> new ArrayList<>()).add(q));
        for (var group : groups.values()) {
            int count = Math.max(1, group.getFirst().correctAnswers().size());
            for (int offset = 0; offset < group.size(); offset += count) {
                var cluster = group.subList(offset, Math.min(group.size(), offset + count));
                List<String> selected = List.of();
                for (var q : cluster) {
                    var answer = answers.get(q.questionKey());
                    if (answer != null && answer.has("values")) {
                        var values = new ArrayList<String>();
                        collect(answer.get("values"), values);
                        if (values.size() > selected.size()) selected = values;
                    }
                }
                if (selected.isEmpty()) {
                    selected = cluster.stream().map(q -> answers.get(q.questionKey()))
                            .filter(a -> a != null && a.has("value"))
                            .map(a -> a.path("value").asText()).filter(v -> !v.isBlank()).toList();
                }
                var seen = new LinkedHashSet<String>();
                var unique = selected.stream().limit(cluster.size()).filter(v -> !v.isBlank())
                        .filter(v -> seen.add(normalize(v))).toList();
                for (int i = 0; i < cluster.size(); i++) {
                    slots.put(cluster.get(i).questionKey(), i < unique.size() ? unique.get(i) : "");
                }
            }
        }
        return slots;
    }

    List<String> normalizedValues(JsonNode answer) {
        if (answer == null || answer.isNull()) {
            return List.of();
        }
        var values = new ArrayList<String>();
        if (answer.isObject()) {
            if (answer.has("values")) {
                collect(answer.get("values"), values);
            } else if (answer.has("value")) {
                collect(answer.get("value"), values);
            }
        } else {
            collect(answer, values);
        }
        return values.stream().map(this::normalize).filter(value -> !value.isBlank()).toList();
    }

    private List<String> canonicalOptions(QuestionDefinition question, List<String> values) {
        var aliases = new java.util.HashMap<String, String>();
        question.optionCodes().forEach((key, code) -> aliases.put(normalize(key), normalize(code)));
        return values.stream().map(value -> aliases.getOrDefault(value, value)).toList();
    }

    private boolean isMultiple(QuestionDefinition question) {
        return "MULTIPLE_ANSWERS".equals(question.typeFormat()) || question.correctAnswers().size() > 1;
    }

    private List<String> normalize(List<String> values) {
        return values.stream().map(this::normalize).filter(value -> !value.isBlank()).toList();
    }

    private void collect(JsonNode value, List<String> target) {
        if (value == null || value.isNull()) {
            return;
        }
        if (value.isArray()) {
            value.forEach(item -> collect(item, target));
        } else if (value.isValueNode()) {
            target.add(value.asText());
        }
    }

    private String normalize(String value) {
        String collapsed = value == null ? "" : value.trim().replaceAll("\\s+", " ");
        String decomposed = Normalizer.normalize(collapsed, Normalizer.Form.NFD);
        String withoutPunctuation = decomposed.replaceAll("[\\p{Punct}]", "");
        return withoutPunctuation.toLowerCase(Locale.ROOT).trim();
    }

    record QuestionDefinition(
            String questionKey,
            String groupKey,
            int questionNo,
            String typeFormat,
            List<String> correctAnswers,
            List<String> acceptableAnswers,
            String explanation,
            BigDecimal maxScore,
            Map<String, String> optionCodes
    ) {
        QuestionDefinition(String questionKey, String groupKey, int questionNo, String typeFormat,
                           List<String> correctAnswers, List<String> acceptableAnswers, String explanation,
                           BigDecimal maxScore) {
            this(questionKey, groupKey, questionNo, typeFormat, correctAnswers, acceptableAnswers, explanation,
                    maxScore, Map.of());
        }

        QuestionDefinition(String questionKey, int questionNo, String typeFormat, List<String> correctAnswers,
                           List<String> acceptableAnswers, String explanation, BigDecimal maxScore) {
            this(questionKey, null, questionNo, typeFormat, correctAnswers, acceptableAnswers, explanation, maxScore,
                    Map.of());
        }

        QuestionDefinition(String questionKey, int questionNo, String typeFormat, List<String> correctAnswers,
                           List<String> acceptableAnswers, String explanation, BigDecimal maxScore,
                           Map<String, String> optionCodes) {
            this(questionKey, null, questionNo, typeFormat, correctAnswers, acceptableAnswers, explanation, maxScore,
                    optionCodes);
        }
    }

    record Evaluation(boolean correct, BigDecimal score, List<String> normalizedAnswer) {
    }
}
