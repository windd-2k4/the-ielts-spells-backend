package com.theieltsspells.adaptivelearning.domain;

/** Evidence sufficiency is separate from the numerical mastery update. */
public final class AssessmentRules {
    private AssessmentRules() {}
    public static String status(int count,int confirmation) {
        return count<2 ? "UNASSESSED" : count<confirmation ? "PROVISIONAL" : "ASSESSED";
    }
    public static boolean reached(double mastery,int count,int confirmation) {return count>=confirmation && mastery>=.75;}
    public static boolean eligible(double mastery,int count,int confirmation,int minimum) {
        return count>=minimum && !reached(mastery,count,confirmation);
    }
    public static int priorityTier(double mastery,int count,int confirmation) {
        return count>=confirmation && mastery<.75 ? 0 : 1;
    }
    public static String supportLevel(double score) {return score<.3 ? "LOW" : score<.7 ? "MEDIUM" : "HIGH";}
}
