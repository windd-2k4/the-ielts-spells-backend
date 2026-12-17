package com.theieltsspells.adaptivelearning.domain;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;

class MasteryKernelTests {
    private final MasteryKernel.Policy v2=new MasteryKernel.Policy("v2",.4,.05,10,20,10,
            Map.of("TRUE_FALSE_NOT_GIVEN",1.0/3,"MULTIPLE_CHOICE",.25),Map.of(),0,1);
    private final MasteryKernel.Policy v1=new MasteryKernel.Policy("v1",.2,.2,10,10,10,Map.of(),Map.of(),0,1);

    @Test void allCorrectAndIncorrectAreBoundedAndMonotonicForFewAndManyAnswers() {
        for(boolean correct:List.of(true,false)) {
            var state=MasteryKernel.State.initial();
            for(int n=0;n<2000;n++) {
                var next=MasteryKernel.update(v2,state,"TRUE_FALSE_NOT_GIVEN",true,correct);
                assertThat(next.mastery()).isBetween(BigDecimal.ZERO,BigDecimal.ONE);
                assertThat(MasteryKernel.support(v2,next)).isBetween(BigDecimal.ZERO,BigDecimal.ONE);
                if(correct) assertThat(next.mastery()).isGreaterThanOrEqualTo(state.mastery());
                else assertThat(next.mastery()).isLessThanOrEqualTo(state.mastery());
                state=next;
            }
        }
    }
    @Test void adaptiveLearningRateDecaysAndGuessDiscountIsExplicit() {
        var initial=MasteryKernel.State.initial();
        var late=new MasteryKernel.State(initial.mastery(),100,50,List.of(true,false));
        assertThat(MasteryKernel.update(v2,initial,"OPEN",true,true).mastery())
                .isGreaterThan(MasteryKernel.update(v2,late,"OPEN",true,true).mastery());
        var open=MasteryKernel.update(v2,initial,"OPEN",true,true);
        var mc=MasteryKernel.update(v2,initial,"MULTIPLE_CHOICE",true,true);
        var tf=MasteryKernel.update(v2,initial,"TRUE_FALSE_NOT_GIVEN",true,true);
        assertThat(open.mastery()).isGreaterThan(mc.mastery());
        assertThat(mc.mastery()).isGreaterThan(tf.mastery());
        assertThat(open.mastery()).isNotEqualByComparingTo(MasteryKernel.update(v1,initial,"OPEN",true,true).mastery());
    }
    @Test void unansweredDoesNotCountAndStableSequenceHasMoreSupportThanAlternating() {
        var initial=MasteryKernel.State.initial();
        assertThat(MasteryKernel.update(v2,initial,"OPEN",false,false)).isEqualTo(initial);
        assertThat(MasteryKernel.update(v2,initial,"OPEN",true,null)).isEqualTo(initial);
        var stable=initial;var alternating=initial;
        for(int i=0;i<40;i++) {
            stable=MasteryKernel.update(v2,stable,"OPEN",true,true);
            alternating=MasteryKernel.update(v2,alternating,"OPEN",true,i%2==0);
        }
        assertThat(MasteryKernel.support(v2,stable)).isGreaterThan(MasteryKernel.support(v2,alternating));
        assertThat(alternating.mastery()).isBetween(BigDecimal.ZERO,BigDecimal.ONE);
    }
    @Test void batchingAndSequentialReplayAreIdenticalAndV1RemainsExact() {
        var random=new Random(42);var sequential=MasteryKernel.State.initial();
        var replay=MasteryKernel.State.initial();var legacy=MasteryKernel.State.initial();
        var expected=new BigDecimal("0.5000");var answers=new ArrayList<Boolean>();
        for(int i=0;i<100;i++) {
            boolean correct=random.nextBoolean();answers.add(correct);
            sequential=MasteryKernel.update(v2,sequential,"MULTIPLE_CHOICE",true,correct);
            legacy=MasteryKernel.update(v1,legacy,"MULTIPLE_CHOICE",true,correct);
            expected=MasteryUpdatePolicy.update(expected,correct);
            assertThat(legacy.mastery()).isEqualByComparingTo(expected);
        }
        for(int i=0;i<answers.size();i+=5) for(boolean correct:answers.subList(i,i+5))
            replay=MasteryKernel.update(v2,replay,"MULTIPLE_CHOICE",true,correct);
        assertThat(replay).isEqualTo(sequential);
        assertThat(sequential.mastery()).isNotEqualByComparingTo(legacy.mastery());
    }
}
