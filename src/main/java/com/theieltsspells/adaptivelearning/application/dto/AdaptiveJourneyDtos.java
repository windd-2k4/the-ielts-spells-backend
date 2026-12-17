package com.theieltsspells.adaptivelearning.application.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class AdaptiveJourneyDtos {
    private AdaptiveJourneyDtos() { }
    public record Skill(String code, String name, String description, String skill, boolean active) { }
    public record Graph(List<Skill> components, List<AdaptiveKnowledgeGraphResponse.Relation> relations,
                        BigDecimal threshold, String modelVersion) { }
    public record Journey(AdaptiveLearnerProfileResponse profile, AdaptiveRecommendationResponse nextPractice, Graph graph, List<RecommendationReason> priorities, List<String> dueReview, WeeklyProgress weeklyProgress) { }
    public record WeeklyProgress(java.time.LocalDate weekStart, java.time.LocalDate weekEnd, int gradedReadingAttempts, int completedMicroPractices, String timeZone) { }
    public record MistakeGroup(String key, String label, long mistakeCount, OffsetDateTime latestAt) { }
    public record Mistake(UUID attemptId, String questionKey, String questionType, String componentCode,
                          String componentName, String testTitle, OffsetDateTime submittedAt) { }
}
