package com.theieltsspells.adaptivelearning.application.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class AdaptiveStudioDtos {
    private AdaptiveStudioDtos() { }

    public record ComponentWrite(@NotBlank @Size(max = 180) String name,
                                 @Size(max = 4000) String description, @NotNull Boolean active) { }
    public record RelationWrite(@NotBlank @Size(max = 160) String prerequisiteCode,
                                @NotBlank @Size(max = 160) String targetCode,
                                @NotBlank @Pattern(regexp = "PREREQUISITE|SUPPORTS") String relationType) { }
    public record MappingWrite(@Size(max = 160) String componentCode) { }
    public record Question(String key, int number, String type, String prompt, String componentCode, boolean explicit) { }
    public record Activity(UUID id, String componentCode, String componentName, String title, String targetType,
                           UUID targetId, String href, Integer durationMinutes, String difficulty, int priority,
                           boolean active, Integer availableContents, String availability) { }
    public record Evidence(UUID attemptId, UUID testVersionId, String title, String questionKey, String questionType,
                           String componentCode, Boolean correct, boolean answered, OffsetDateTime occurredAt) { }
    public record MatrixState(UUID learnerId, String componentCode, BigDecimal mastery, BigDecimal confidence,
                              int evidenceCount, int correctCount, OffsetDateTime updatedAt) { }
    public record Decision(UUID id, String componentCode, String componentName, String title, String reason,
                           String status, String decisionSource, String modelVersion, BigDecimal masteryAtDecision,
                           BigDecimal confidenceAtDecision, Integer durationMinutes, String difficulty,
                           UUID sourceAttemptId, UUID practiceAttemptId, OffsetDateTime createdAt,
                           OffsetDateTime acceptedAt, OffsetDateTime completedAt, BigDecimal masteryBefore,
                           BigDecimal masteryAfter, Integer currentMappingPriority) { }
    public record Audit(UUID id, UUID actorId, String action, String objectType, String objectKey, String summary,
                        Map<String, Object> beforeValue, Map<String, Object> afterValue, OffsetDateTime occurredAt) { }
    public record SimulationRequest(@NotBlank String componentCode,
                                    @NotNull @DecimalMin("0.0") @DecimalMax("1.0") BigDecimal initialMastery,
                                    @Min(0) @Max(100000) int initialEvidenceCount,
                                    @NotNull @Size(max = 200) List<@NotNull Boolean> answers) { }
    public record SimulationStep(int step, Boolean correct, BigDecimal mastery, BigDecimal confidence,
                                 int evidenceCount, boolean eligible) { }
    public record Simulation(String modelVersion, BigDecimal threshold, BigDecimal retainedWeight,
                              BigDecimal evidenceWeight, List<SimulationStep> steps, String activityTitle,
                              boolean componentActive, String explanation) { }
    public record Policy(String modelVersion, BigDecimal threshold, BigDecimal retainedWeight,
                          BigDecimal evidenceWeight, int confidenceEvidenceCap, String selectionRule,
                          boolean prerequisitesAffectSelection, boolean editable) { }
}
