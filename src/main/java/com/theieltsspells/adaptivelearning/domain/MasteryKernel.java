package com.theieltsspells.adaptivelearning.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/** Pure shared kernel. No question difficulty or calibrated probabilities are inferred. */
public final class MasteryKernel {
    private MasteryKernel() {}
    public record Policy(String algorithm,double initialAlpha,double minimumAlpha,double decay,
                         int supportCap,int recentWindow,Map<String,Double> guessRates,
                         Map<String,Double> typeWeights,double defaultGuessRate,double defaultTypeWeight) {
        public Policy {
            if(!Set.of("v1","v2").contains(algorithm) || initialAlpha<=0 || initialAlpha>1 || minimumAlpha<=0
                    || minimumAlpha>initialAlpha || decay<=0 || supportCap<1 || recentWindow<2
                    || defaultGuessRate<0 || defaultGuessRate>=1 || defaultTypeWeight<=0
                    || guessRates.values().stream().anyMatch(v->v<0 || v>=1)
                    || typeWeights.values().stream().anyMatch(v->v<=0 || !Double.isFinite(v)))
                throw new IllegalArgumentException("Invalid mastery policy");
            guessRates=Map.copyOf(guessRates); typeWeights=Map.copyOf(typeWeights);
        }
    }
    public record State(BigDecimal mastery,int count,int correct,List<Boolean> recent) {
        public State {recent=List.copyOf(recent);}
        public static State initial() {return new State(new BigDecimal("0.5000"),0,0,List.of());}
    }
    public static State update(Policy policy,State old,String type,boolean answered,Boolean correct) {
        if(!answered || correct==null) return old;
        var recent=new ArrayList<>(old.recent());recent.add(correct);
        while(recent.size()>policy.recentWindow()) recent.removeFirst();
        BigDecimal mastery;
        if(policy.algorithm().equals("v1")) mastery=MasteryUpdatePolicy.update(old.mastery(),correct);
        else {
            double alpha=Math.max(policy.minimumAlpha(),policy.initialAlpha()/Math.sqrt(1+old.count()/policy.decay()));
            double weight=policy.typeWeights().getOrDefault(type,policy.defaultTypeWeight());
            double guess=policy.guessRates().getOrDefault(type,policy.defaultGuessRate());
            double rate=Math.min(1,alpha*weight*(correct ? 1-guess : 1));
            mastery=rounded(old.mastery().doubleValue()+rate*((correct?1:0)-old.mastery().doubleValue()));
        }
        return new State(mastery,old.count()+1,old.correct()+(correct?1:0),recent);
    }
    public static BigDecimal support(Policy policy,State state) {
        if(policy.algorithm().equals("v1")) return MasteryUpdatePolicy.confidence(state.count());
        int switches=0;
        for(int i=1;i<state.recent().size();i++) if(!state.recent().get(i).equals(state.recent().get(i-1))) switches++;
        double stability=state.recent().size()<2 ? 0 : 1.0-switches/(double)(state.recent().size()-1);
        return rounded(Math.min(1,state.count()/(double)policy.supportCap())*(0.5+0.5*stability));
    }
    private static BigDecimal rounded(double value) {
        return BigDecimal.valueOf(Math.max(0,Math.min(1,value))).setScale(4,RoundingMode.HALF_UP);
    }
}
