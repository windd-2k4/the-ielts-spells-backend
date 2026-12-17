package com.theieltsspells.adaptivelearning.application.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record RecommendationReason(String componentCode,String componentName,BigDecimal mastery,
        BigDecimal evidenceSupportScore,String evidenceSupportLevel,int evidenceCount,String assessmentStatus,
        int daysSincePractice, String reviewReason, double weakness,double impactWeight,double reviewBonus,
        double explorationBonus,double priorityScore,String policyVersion,String masteryVersion,List<Skipped> skippedContent,
        String teacherReason) {
    public record Skipped(String componentCode, UUID contentMappingId,String code) { }
}
