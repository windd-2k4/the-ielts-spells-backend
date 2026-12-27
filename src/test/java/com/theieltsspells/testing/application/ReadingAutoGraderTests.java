package com.theieltsspells.testing.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ReadingAutoGraderTests {

    private final ReadingAutoGrader grader = new ReadingAutoGrader();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void acceptsTextAnswerRegardlessOfCaseWhitespaceAndPunctuation() throws Exception {
        var question = question("SHORT_ANSWER", List.of("New York"), List.of("NYC"));

        var result = grader.evaluate(question, objectMapper.readTree("{\"value\":\"  new,   york! \"}"));

        assertThat(result.correct()).isTrue();
        assertThat(result.score()).isEqualByComparingTo("1");
        assertThat(result.normalizedAnswer()).containsExactly("new york");
    }

    @Test
    void acceptsConfiguredAlternativeAnswer() throws Exception {
        var question = question("SHORT_ANSWER", List.of("United Kingdom"), List.of("UK"));

        var result = grader.evaluate(question, objectMapper.readTree("{\"value\":\"uk\"}"));

        assertThat(result.correct()).isTrue();
    }

    @Test
    void acceptsEachTextVariantWithoutRequiringAllVariantsTogether() throws Exception {
        for (String type : List.of("GAP_FILLING", "NOTE_COMPLETION", "SHORT_ANSWER", "SUMMARY_COMPLETION")) {
            var question = question(type, List.of("two weeks", "2 weeks"), List.of("a fortnight"));
            for (String variant : List.of("two weeks", "2 weeks", "a fortnight")) {
                assertThat(grader.evaluate(question, objectMapper.valueToTree(Map.of("value", variant))).correct())
                        .as("%s accepts %s", type, variant).isTrue();
            }
            assertThat(grader.evaluate(question, objectMapper.valueToTree(Map.of("value", "three weeks"))).correct()).isFalse();
            assertThat(grader.evaluate(question, objectMapper.valueToTree(Map.of("value", ""))).correct()).isFalse();
            assertThat(grader.evaluate(question, objectMapper.valueToTree(Map.of("values", List.of("two weeks", "2 weeks")))).correct()).isFalse();
        }
    }

    @Test
    void requiresExactSetForMultipleAnswers() throws Exception {
        var question = question("MULTIPLE_ANSWERS", List.of("option-a", "option-c"), List.of());

        var correct = grader.evaluate(question, objectMapper.readTree("{\"values\":[\"option-c\",\"option-a\"]}"));
        var incomplete = grader.evaluate(question, objectMapper.readTree("{\"values\":[\"option-a\"]}"));

        assertThat(correct.correct()).isTrue();
        assertThat(incomplete.correct()).isFalse();
        assertThat(incomplete.score()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void scoresTwoCorrectChoicesOnceAndLeavesMissingSlotsUnanswered() throws Exception {
        var questions = java.util.stream.IntStream.rangeClosed(1, 3).mapToObj(i ->
                new ReadingAutoGrader.QuestionDefinition("q" + i, "group", i, "MULTIPLE_ANSWERS",
                        List.of("b", "d", "e"), List.of(), "", BigDecimal.ONE)).toList();
        for (String json : List.of("{\"values\":[\"d\",\"e\",\"f\"]}",
                "{\"values\":[\"e\",\"d\"]}", "{\"values\":[\"d\",\"d\",\"e\"]}")) {
            var payload = objectMapper.readTree(json);
            var slots = grader.multipleAnswerSlots(questions, java.util.Map.of("q1", payload, "q2", payload, "q3", payload));
            long correct = questions.stream().filter(q -> grader.evaluate(q,
                    objectMapper.valueToTree(java.util.Map.of("value", slots.get(q.questionKey())))).correct()).count();
            assertThat(correct).isEqualTo(2);
        }
        var blank = grader.multipleAnswerSlots(questions, java.util.Map.of());
        assertThat(blank.values()).allMatch(String::isEmpty);
    }

    @Test
    void doesNotShareChoicesBetweenSeparateClustersOrAcceptUnlimitedChoices() throws Exception {
        var questions = java.util.stream.IntStream.rangeClosed(1, 6).mapToObj(i ->
                new ReadingAutoGrader.QuestionDefinition("q" + i, "group", i, "MULTIPLE_ANSWERS",
                        List.of("b", "d", "e"), List.of(), "", BigDecimal.ONE)).toList();
        var slots = grader.multipleAnswerSlots(questions, java.util.Map.of("q1",
                objectMapper.readTree("{\"values\":[\"a\",\"b\",\"c\",\"d\",\"e\",\"f\"]}")));
        assertThat(slots).containsEntry("q1", "a").containsEntry("q2", "b").containsEntry("q3", "c")
                .containsEntry("q4", "").containsEntry("q5", "").containsEntry("q6", "");
    }

    private ReadingAutoGrader.QuestionDefinition question(String type, List<String> answers, List<String> alternatives) {
        return new ReadingAutoGrader.QuestionDefinition(
                "question-1", "group-1", 1, type, answers, alternatives, "Explanation", BigDecimal.ONE
        );
    }

    @Test
    void gradesLegacyMapLettersAgainstSubmittedOptionKeys() throws Exception {
        var question = new ReadingAutoGrader.QuestionDefinition("q20", 20, "DIAGRAM_LABELING",
                List.of("A"), List.of(), "", BigDecimal.ONE, Map.of("shared-a", "A", "shared-b", "B"));
        assertThat(grader.evaluate(question, objectMapper.readTree("{\"value\":\"shared-a\"}")).correct()).isTrue();
        assertThat(grader.evaluate(question, objectMapper.readTree("{\"value\":\"shared-b\"}")).correct()).isFalse();
        assertThat(grader.evaluate(question, objectMapper.readTree("{\"value\":\"unknown\"}")).correct()).isFalse();
    }

    @Test
    void acceptsOptionCodesForModernKeysAndRequiresCompleteMultipleAnswerSet() throws Exception {
        var question = new ReadingAutoGrader.QuestionDefinition("q", 1, "MULTIPLE_ANSWERS",
                List.of("shared-a", "shared-c"), List.of(), "", BigDecimal.ONE,
                Map.of("shared-a", "A", "shared-b", "B", "shared-c", "C"));
        assertThat(grader.evaluate(question, objectMapper.readTree("{\"values\":[\"C\",\"A\"]}")).correct()).isTrue();
        assertThat(grader.evaluate(question, objectMapper.readTree("{\"values\":[\"shared-a\",\"shared-b\"]}")).correct()).isFalse();
    }

    @Test
    void scoresEachNumberedSlotWhenEquivalentChoicesHaveDifferentOptionKeys() throws Exception {
        var first = new ReadingAutoGrader.QuestionDefinition("q7", "group", 7, "MULTIPLE_ANSWERS",
                List.of("first-earplugs", "first-boots"), List.of(), "", BigDecimal.ONE,
                Map.of("first-earplugs", "earplugs", "first-boots", "boots",
                        "second-earplugs", "earplugs", "second-boots", "boots"));
        var second = new ReadingAutoGrader.QuestionDefinition("q8", "group", 8, "MULTIPLE_ANSWERS",
                List.of("second-earplugs", "second-boots"), List.of(), "", BigDecimal.ONE,
                first.optionCodes());
        var payload = objectMapper.readTree("{\"values\":[\"first-earplugs\",\"first-boots\"]}");
        var slots = grader.multipleAnswerSlots(List.of(first, second), Map.of("q7", payload, "q8", payload));

        assertThat(grader.evaluate(first, objectMapper.valueToTree(Map.of("value", slots.get("q7")))).correct()).isTrue();
        assertThat(grader.evaluate(second, objectMapper.valueToTree(Map.of("value", slots.get("q8")))).correct()).isTrue();
    }
}
