package com.theieltsspells.adaptivelearning.domain;
import org.junit.jupiter.api.Test;
import com.theieltsspells.adaptivelearning.application.AssessmentPolicy;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
class AssessmentRulesTests {
    @Test void twoCorrectOpenAnswersArePreliminaryEvenWhenTheScoreExceedsThreshold() {
        var p=new MasteryKernel.Policy("v2",.4,.05,10,20,10,Map.of(),Map.of(),0,1);
        var s=MasteryKernel.update(p,MasteryKernel.State.initial(),"SENTENCE_COMPLETION",true,true);
        s=MasteryKernel.update(p,s,"SENTENCE_COMPLETION",true,true);
        assertThat(s.mastery().doubleValue()).isGreaterThan(.75);
        assertThat(AssessmentRules.status(s.count(),5)).isEqualTo("PROVISIONAL");
        assertThat(AssessmentRules.reached(s.mastery().doubleValue(),s.count(),5)).isFalse();
        assertThat(AssessmentRules.eligible(s.mastery().doubleValue(),s.count(),5,2)).isTrue();
        assertThat(AssessmentRules.reached(.9,5,5)).isTrue();
    }
    @Test void confirmationIsConfigurableAndSupportLabelsAreNotProbabilities() {
        var policy=new AssessmentPolicy(8);
        assertThat(policy.confirmation()).isEqualTo(8);
        assertThat(AssessmentRules.status(5,policy.confirmation())).isEqualTo("PROVISIONAL");
        assertThat(AssessmentRules.status(8,policy.confirmation())).isEqualTo("ASSESSED");
        assertThatThrownBy(()->new AssessmentPolicy(1)).isInstanceOf(IllegalArgumentException.class);
        assertThat(AssessmentRules.supportLevel(.1)).isEqualTo("LOW");
        assertThat(AssessmentRules.supportLevel(.5)).isEqualTo("MEDIUM");
        assertThat(AssessmentRules.supportLevel(.9)).isEqualTo("HIGH");
    }
}
