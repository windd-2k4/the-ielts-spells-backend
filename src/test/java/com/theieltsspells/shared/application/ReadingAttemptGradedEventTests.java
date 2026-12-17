package com.theieltsspells.shared.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ReadingAttemptGradedEventTests {
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void oldEventJsonWithoutSourceIsPractice() throws Exception {
        var event = new ReadingAttemptGradedEvent(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "READING", "Legacy", OffsetDateTime.now(), List.of());
        var json = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.valueToTree(event);
        json.remove("source");
        assertThat(mapper.treeToValue(json, ReadingAttemptGradedEvent.class).source()).isEqualTo("PRACTICE");
    }
}
