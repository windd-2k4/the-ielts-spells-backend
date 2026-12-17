package com.theieltsspells.adaptivelearning.domain;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
class RecommendationPriorityTests {
    private final RecommendationPriority.Policy policy=new RecommendationPriority.Policy(1,Map.of(),.25,.25,14,"engineering assumptions");
    @Test void weaknessTimesImpactChangesPriority() {
        var weak=RecommendationPriority.score(policy,.2,10,5,20,1);
        var impact=RecommendationPriority.score(policy,.5,10,5,20,2);
        assertThat(impact.total()).isGreaterThan(weak.total());
        assertThat(weak.reviewBonus()).isZero();
    }
    @Test void reviewOnlyForConfirmedReachedKnowledgeAndPreliminaryDoesNotPretendWeakness() {
        assertThat(RecommendationPriority.score(policy,.9,2,5,30,1).reviewBonus()).isZero();
        assertThat(RecommendationPriority.score(policy,.1,2,5,30,1).total()).isEqualTo(.25);
        assertThat(RecommendationPriority.score(policy,.9,2,5,30,1).total()).isEqualTo(.25);
        assertThat(RecommendationPriority.score(policy,.9,5,5,14,1).reviewBonus()).isEqualTo(.25);
        assertThat(RecommendationPriority.score(policy,.9,5,5,0,1).total()).isZero();
        assertThat(RecommendationPriority.score(policy,.2,1,5,20,2).total()).isZero();
    }
}
