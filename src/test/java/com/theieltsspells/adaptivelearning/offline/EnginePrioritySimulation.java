package com.theieltsspells.adaptivelearning.offline;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.adaptivelearning.domain.*;
import java.nio.file.*;
import java.util.*;

/** Compare selection rules using identical v2 estimates; oracle is the specified policy, not measured learning gain. */
public final class EnginePrioritySimulation {
    public static void main(String[] args) throws Exception { run(Path.of(args[0]),Path.of(args[1]),Integer.parseInt(args[2]),Long.parseLong(args[3])); }
    public static void run(Path config,Path output,int learners,long seed) throws Exception {
        if(learners<1) throw new IllegalArgumentException("learners must be positive");
        var mapper=new ObjectMapper();var cfg=mapper.readTree(Files.readString(config));
        var numeric=mapper.treeToValue(cfg.path("policies").path("weighted-average-v2"),MasteryKernel.Policy.class);
        var policy=mapper.treeToValue(cfg.path("priorityPolicy"),RecommendationPriority.Policy.class);
        String[] types={"SENTENCE_COMPLETION","TRUE_FALSE_NOT_GIVEN","MULTIPLE_CHOICE"};
        String[] names={"equal_impact_weakness","hypothetical_impact_sensitivity","reached_review","system_frequency_snapshot"};
        double[][] abilities={{.25,.55,.85},{.4,.55,.8},{.9,.85,.95},{.4,.55,.8}};
        double[][] impacts={{1,1,1},{1,2,1},{1,1,1},Arrays.stream(types).mapToDouble(t->policy.typeImpacts().getOrDefault(t,policy.defaultImpact())).toArray()};
        int[][] ages={{0,0,0},{0,0,28},{21,0,7},{0,0,0}};
        int[] checkpoints={2,5,10,20,50,100,200};
        var csv=new StringBuilder("scenario,presented,learners,old_policy_agreement,new_policy_agreement,old_correct,new_correct,oracle_component\n");
        var random=new Random(seed);
        for(int scenario=0;scenario<names.length;scenario++) {
            long[][] correct=new long[checkpoints.length][2];
            int oracle=chooseNew(policy,abilities[scenario],new int[]{100,100,100},impacts[scenario],ages[scenario]);
            for(int learner=0;learner<learners;learner++) {
                var states=new MasteryKernel.State[]{MasteryKernel.State.initial(),MasteryKernel.State.initial(),MasteryKernel.State.initial()};
                for(int n=1;n<=200;n++) {
                    for(int t=0;t<3;t++) {
                        double guess=cfg.path("generativeGuessRates").path(types[t]).asDouble();
                        boolean answered=random.nextDouble()>=cfg.path("blankRate").asDouble(.1);
                        boolean right=random.nextDouble()<abilities[scenario][t]+(1-abilities[scenario][t])*guess;
                        states[t]=MasteryKernel.update(numeric,states[t],types[t],answered,right);
                    }
                    int checkpoint=Arrays.binarySearch(checkpoints,n); if(checkpoint<0) continue;
                    double[] p=Arrays.stream(states).mapToDouble(s->s.mastery().doubleValue()).toArray();
                    int[] count=Arrays.stream(states).mapToInt(MasteryKernel.State::count).toArray();
                    int old=chooseOld(p,count),next=chooseNew(policy,p,count,impacts[scenario],ages[scenario]);
                    if(old==oracle) correct[checkpoint][0]++;
                    if(next==oracle) correct[checkpoint][1]++;
                }
            }
            for(int i=0;i<checkpoints.length;i++) csv.append(String.join(",",names[scenario],""+checkpoints[i],""+learners,
                    ""+(correct[i][0]/(double)learners),""+(correct[i][1]/(double)learners),""+correct[i][0],""+correct[i][1],""+oracle)).append('\n');
        }
        Files.createDirectories(output);Files.writeString(output.resolve("engine-priority.csv"),csv);
    }
    private static int chooseOld(double[] p,int[] count) {
        int chosen=-1;
        for(int t=0;t<p.length;t++) if(AssessmentRules.eligible(p[t],count[t],5,2)) {
            int tier=AssessmentRules.priorityTier(p[t],count[t],5);
            if(chosen<0 || tier<AssessmentRules.priorityTier(p[chosen],count[chosen],5)
                    || tier==AssessmentRules.priorityTier(p[chosen],count[chosen],5) && p[t]<p[chosen]) chosen=t;
        }
        return chosen;
    }
    private static int chooseNew(RecommendationPriority.Policy policy,double[] p,int[] count,double[] impact,int[] days) {
        double best=0; int chosen=-1;
        for(int t=0;t<p.length;t++) {
            double score=RecommendationPriority.score(policy,p[t],count[t],5,days[t],impact[t]).total();
            if(score>best) {best=score;chosen=t;}
        }
        return chosen;
    }
}
