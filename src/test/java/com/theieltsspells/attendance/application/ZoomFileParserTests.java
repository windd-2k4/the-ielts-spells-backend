package com.theieltsspells.attendance.application;

import org.junit.jupiter.api.Test;
import java.time.ZoneId;
import static org.assertj.core.api.Assertions.*;

class ZoomFileParserTests {
    @Test void countsMessagesNotLinesAndExcludesPrivateAndEmpty() {
        var result = ZoomFileParser.parse("\ufeff19:00:01 From An to Everyone: A\r\nexplanation\r\n19:00:02 An to Everyone: B\n19:00:03 From An to Teacher: private\n19:00:04 From An to Everyone: ", null, ZoneId.of("Asia/Ho_Chi_Minh"));
        assertThat(result.people()).hasSize(1);
        assertThat(result.people().getFirst().messages).isEqualTo(2);
        assertThat(result.privateMessages()).isEqualTo(1);
    }
    @Test void readsQuotedCsvAndMergesOverlappingIntervals() {
        var result = ZoomFileParser.parse(null, "\ufeffName,User Email,Join Time,Leave Time\n\"An, Nguyen\",an@example.test,12/1/2026 19:00:00,12/1/2026 19:50:00\n\"An, Nguyen\",an@example.test,12/1/2026 19:40:00,12/1/2026 20:00:00", ZoneId.of("Asia/Ho_Chi_Minh"));
        var merged = ZoomFileParser.union(result.people().getFirst().intervals);
        assertThat(merged).hasSize(1);
        assertThat(java.time.Duration.between(merged.getFirst().start(), merged.getFirst().end()).toMinutes()).isEqualTo(60);
    }
    @Test void refusesUnsupportedAndAmbiguousInputs() {
        assertThatThrownBy(() -> ZoomFileParser.parse("AI summary", null, ZoneId.of("UTC"))).hasMessageContaining("định dạng");
        assertThatThrownBy(() -> ZoomFileParser.parse(null, "Name,Duration\nAn,60", ZoneId.of("UTC"))).hasMessageContaining("Join Time");
        assertThatThrownBy(() -> ZoomFileParser.parse(null, "Name,Join Time,Leave Time\nAn,garbage,garbage", ZoneId.of("UTC"))).hasMessageContaining("thời gian");
    }
}
