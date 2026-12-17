package com.theieltsspells.adaptivelearning;

import com.theieltsspells.adaptivelearning.application.AdaptiveLearningApplicationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Public read boundary for student goal reporting. */
@Service
@RequiredArgsConstructor
public class ReadingGoalKnowledge {
    private final AdaptiveLearningApplicationService service;
    public record State(String componentCode,String componentName,BigDecimal masteryProbability,int evidenceCount,String assessmentStatus,int confirmationEvidenceThreshold) {}
    public List<State> forStudent(UUID student) {
        return service.readingGoalKnowledge(student).stream().map(s -> new State(s.componentCode(),
                s.componentName(),s.masteryProbability(),s.evidenceCount(),s.assessmentStatus(),s.confirmationEvidenceThreshold())).toList();
    }
}
