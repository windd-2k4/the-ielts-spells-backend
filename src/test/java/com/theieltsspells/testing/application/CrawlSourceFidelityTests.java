package com.theieltsspells.testing.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class CrawlSourceFidelityTests {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test void resolvesRelativeAudioAndIgnoresUntrustedLinks() throws Exception {
        var parsed = (ObjectNode) mapper.readTree("""
                {"skill":"LISTENING","questionCount":1,"builderContent":{"parts":[
                {"questionGroups":[{"questions":[{"number":1}]}]}]}}
                """);
        CrawlSourceFidelity.apply(parsed, "<audio><source src='/part.mp3'></audio><a href='https://bad.example/x.mp3'>x</a>", "https://example.org/test");
        assertThat(parsed.at("/builderContent/parts/0/audioUrl").asText()).isEqualTo("https://example.org/part.mp3");
    }

    @Test void preservesPassageDiagramAndBlank() throws Exception {
        var parsed = (ObjectNode) mapper.readTree("""
                {"skill":"READING","questionCount":1,"builderContent":{"passages":[
                {"content":"changed","questionGroups":[{"startQuestionNo":4,"endQuestionNo":4,"answerSource":"PASSAGE",
                "questions":[{"number":4,"typeFormat":"SUMMARY_COMPLETION","prompt":"[4] red car"}]}]}]}}
                """);
        CrawlSourceFidelity.apply(parsed, """
                <div class="reading-passage">Original<script>bad()</script></div>
                <div><h3>Questions 4-4</h3><div></div></div><p><img src="/diagram.jpg"></p>
                <span class="-display-text"><span class="-type-text" data-q="4">red</span></span>
                """, "https://example.org/test");
        var passage = parsed.at("/builderContent/passages/0");
        assertThat(passage.path("content").asText()).isEqualTo("Original");
        assertThat(passage.at("/questionGroups/0/illustration/fileUrl").asText()).isEqualTo("https://example.org/diagram.jpg");
        assertThat(passage.at("/questionGroups/0/questions/0/prompt").asText()).isEqualTo("[4] car");
    }
}
