package com.theieltsspells.adaptivelearning.application.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record AdaptiveLearnerProfileResponse(
        boolean enabled,
        UUID learnerId,
        List<KnowledgeState> knowledgeStates,
        List<Recommendation> recommendations,
        List<Mistake> recentMistakes,
        List<OmissionMetric> omissionMetrics, com.theieltsspells.adaptivelearning.application.AdaptiveRecommendationEngine.Selection selection
) {
    public record KnowledgeState(
            String componentCode,
            String componentName,
            String skill,
            BigDecimal masteryProbability,
            BigDecimal confidence,
            int evidenceCount,
            int correctCount,
            String modelVersion,
            OffsetDateTime lastEvidenceAt,
            int confirmationEvidenceThreshold,
            String assessmentPolicyVersion
    ) {
        @com.fasterxml.jackson.annotation.JsonProperty public BigDecimal evidenceSupportScore() {return confidence;}
        @com.fasterxml.jackson.annotation.JsonProperty public String confidenceKind() {return "EVIDENCE_SUPPORT_NOT_CALIBRATED";}
        @com.fasterxml.jackson.annotation.JsonProperty public String assessmentStatus() {return com.theieltsspells.adaptivelearning.domain.AssessmentRules.status(evidenceCount,confirmationEvidenceThreshold);}
        @com.fasterxml.jackson.annotation.JsonProperty public boolean thresholdReached() {return masteryProbability!=null && com.theieltsspells.adaptivelearning.domain.AssessmentRules.reached(masteryProbability.doubleValue(),evidenceCount,confirmationEvidenceThreshold);}
        @com.fasterxml.jackson.annotation.JsonProperty public String evidenceSupportLevel() {return com.theieltsspells.adaptivelearning.domain.AssessmentRules.supportLevel(confidence==null ? 0 : confidence.doubleValue());}
    }

    public record Recommendation(
            UUID id,
            String componentCode,
            String title,
            String reason,
            String status,
            UUID sourceAttemptId,
            String modelVersion,
            OffsetDateTime createdAt,
            String href,
            String decisionSource,
            OffsetDateTime acceptedAt,
            UUID practiceAttemptId,
            OffsetDateTime completedAt,
            BigDecimal masteryBefore,
            BigDecimal masteryAfter, RecommendationReason reasonDetails
    ) {
    }

    public record Mistake(UUID attemptId, String testTitle, String questionKey,
                          String questionType, OffsetDateTime submittedAt) {
    }
    public record OmissionMetric(String componentCode,String componentName,int presentedCount,int unansweredCount,BigDecimal unansweredRate) {}
}

