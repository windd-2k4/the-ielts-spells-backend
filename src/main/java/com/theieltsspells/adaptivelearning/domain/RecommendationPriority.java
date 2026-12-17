package com.theieltsspells.adaptivelearning.domain;

import java.util.Map;

/** Starting assumptions, not measured band gains. Shared with the offline runner. */
public final class RecommendationPriority {
    private RecommendationPriority() { }
    public record Policy(double defaultImpact, Map<String,Double> typeImpacts, double provisionalPriority,
                         double reviewMaximum, int reviewAfterDays, String source) {
        public Policy {
            if (!Double.isFinite(defaultImpact) || defaultImpact<=0 || provisionalPriority<0 || provisionalPriority>1
                    || reviewMaximum<0 || !Double.isFinite(reviewMaximum) || reviewAfterDays<1
                    || typeImpacts==null || typeImpacts.values().stream().anyMatch(v->v==null || !Double.isFinite(v) || v<=0))
                throw new IllegalArgumentException("Invalid recommendation policy");
            typeImpacts=Map.copyOf(typeImpacts);
        }
    }
    public record Score(double weakness, double impact, double reviewBonus, double explorationBonus, double total, boolean provisional) { }
    public static Score score(Policy p,double mastery,int count,int confirmation,int days,double impact) {
        boolean provisional=count<confirmation;
        // Preliminary knowledge gets an explicit exploration budget, never a claim of measured weakness.
        double weakness=count<confirmation || mastery>=.75 ? 0 : 1-Math.clamp(mastery,0,1);
        double exploration=count>=2 && provisional ? p.provisionalPriority()*impact : 0;
        double review=!provisional && mastery>=.75 ? p.reviewMaximum()*Math.min(Math.max(days,0)/(double)p.reviewAfterDays(),1) : 0;
        return new Score(weakness,impact,review,exploration,count<2 ? 0 : weakness*impact+review+exploration,provisional);
    }
}
