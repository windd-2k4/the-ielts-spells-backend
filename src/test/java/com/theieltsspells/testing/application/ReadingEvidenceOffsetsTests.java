package com.theieltsspells.testing.application;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class ReadingEvidenceOffsetsTests {
    @Test void repairsOversizedEndAndMatchesBrowserTextWithoutInventingParagraphSpaces() {
        String text = ReadingEvidenceOffsets.passageText("<p>Before &amp; after.</p><p>The <b>green</b> cup.</p>");
        assertThat(text).isEqualTo("Before & after.The green cup.");
        var range = ReadingEvidenceOffsets.resolve(text, 15, 9999, "The green cup.", null, null);
        assertThat(text.substring(range.start(), range.end())).isEqualTo("The green cup.");
    }
    @Test void retainsUtf16OffsetsAndUsesContextForRepeatedQuotes() {
        String text = "😀 green\u00a0cup, first. A green\n cup, second.";
        var range = ReadingEvidenceOffsets.resolve(text, 0, 9999, "green cup", "A", ", second.");
        assertThat(text.substring(range.start(), range.end())).isEqualTo("green\n cup");
        assertThat(ReadingEvidenceOffsets.resolve(text, null, null, "not present", null, null)).isNull();
    }
}
