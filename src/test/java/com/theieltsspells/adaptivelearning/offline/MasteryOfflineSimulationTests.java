package com.theieltsspells.adaptivelearning.offline;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import static org.assertj.core.api.Assertions.assertThat;
class MasteryOfflineSimulationTests {
    @TempDir Path dir;
    @Test void priorityComparisonIsDeterministicAndIncludesReviewAndImpactCases() throws Exception {
        var config=Path.of("scripts/mastery-simulation/config.json");
        EnginePrioritySimulation.run(config,dir.resolve("a"),20,42);
        EnginePrioritySimulation.run(config,dir.resolve("b"),20,42);
        String a=Files.readString(dir.resolve("a/engine-priority.csv"));
        assertThat(a).isEqualTo(Files.readString(dir.resolve("b/engine-priority.csv")));
        assertThat(a).contains("reached_review").contains("hypothetical_impact_sensitivity").contains("system_frequency_snapshot");
        assertThat(a.lines().count()).isEqualTo(29);
    }
    @Test void simulationIsDeterministicAndUsesBothActualKernels() throws Exception {
        var config=Path.of("scripts/mastery-simulation/config.json");
        MasteryOfflineSimulation.run(config,dir.resolve("a"),12,42);
        MasteryOfflineSimulation.run(config,dir.resolve("b"),12,42);
        MasteryOfflineSimulation.run(config,dir.resolve("c"),12,43);
        String a=Files.readString(dir.resolve("a/curves.csv"));
        assertThat(a).isEqualTo(Files.readString(dir.resolve("b/curves.csv")));
        assertThat(a).isNotEqualTo(Files.readString(dir.resolve("c/curves.csv")));
        assertThat(a).contains("weighted-average-v1").contains("weighted-average-v2");
        for(String line:a.lines().skip(1).toList()) {
            String[] row=line.split(",");
            assertThat(Double.parseDouble(row[6])).isBetween(0.0,1.0);
            assertThat(Double.parseDouble(row[7])).isBetween(0.0,1.0);
        }
    }
}
