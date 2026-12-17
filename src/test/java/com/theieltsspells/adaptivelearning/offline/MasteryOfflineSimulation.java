package com.theieltsspells.adaptivelearning.offline;

import com.fasterxml.jackson.databind.*;
import com.theieltsspells.adaptivelearning.domain.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Offline only: no Spring context, database, network or credentials. Uses the real Java kernel. */
public final class MasteryOfflineSimulation {
    public static void main(String[] args) throws Exception {
        run(Path.of(args[0]),Path.of(args[1]),Integer.parseInt(args[2]),Long.parseLong(args[3]));
    }
    public static void run(Path config,Path output,int learners,long seed) throws Exception {
        if(learners<1) throw new IllegalArgumentException("learners must be positive");
        var mapper=new ObjectMapper();var cfg=mapper.readTree(Files.readString(config));
        var versions=List.of("weighted-average-v1","weighted-average-v2");
        var policies=new ArrayList<MasteryKernel.Policy>();
        for(String version:versions) policies.add(mapper.treeToValue(cfg.path("policies").path(version),MasteryKernel.Policy.class));
        var formats=new ArrayList<String>();for(var t:cfg.path("formats")) formats.add(t.asText());
        var checkpoints=new TreeSet<Integer>();for(var n:cfg.path("checkpoints")) checkpoints.add(n.asInt());
        int max=checkpoints.last(), confirmation=cfg.path("confirmationEvidence").asInt(5);
        double skip=cfg.path("blankRate").asDouble(.1);
        var curves=new StringBuilder("scenario,model,format,presented,true_ability,mean_answered,mean_mastery,mae,rmse,mean_support,false_mastered_fraction\n");
        var rankings=new StringBuilder("scenario,model,presented,valid_rank_learners,weakest_top1_accuracy,pairwise_accuracy,engine_priority_accuracy\n");
        Random random=new Random(seed);
        for(var scenario:cfg.path("scenarios")) {
            String name=scenario.path("name").asText();double[] truth=new double[formats.size()];
            for(int t=0;t<truth.length;t++) truth[t]=scenario.path("abilities").get(t).asDouble();
            Map<String,double[]> stats=new TreeMap<>(), ranks=new TreeMap<>();
            for(int student=0;student<learners;student++) {
                var state=new MasteryKernel.State[2][formats.size()];
                for(int m=0;m<2;m++) Arrays.fill(state[m],MasteryKernel.State.initial());
                for(int n=0;n<=max;n++) {
                    if(n>0) for(int t=0;t<formats.size();t++) {
                        double guess=cfg.path("generativeGuessRates").path(formats.get(t)).asDouble();
                        boolean answered=random.nextDouble()>=skip;
                        boolean correct=random.nextDouble()<truth[t]+(1-truth[t])*guess;
                        for(int m=0;m<2;m++) state[m][t]=MasteryKernel.update(policies.get(m),state[m][t],formats.get(t),answered,correct);
                    }
                    if(!checkpoints.contains(n)) continue;
                    for(int m=0;m<2;m++) {
                        for(int t=0;t<formats.size();t++) {
                            var a=stats.computeIfAbsent(m+":"+t+":"+n,k->new double[7]);
                            double p=state[m][t].mastery().doubleValue(),error=p-truth[t];
                            a[0]++;a[1]+=state[m][t].count();a[2]+=p;a[3]+=Math.abs(error);a[4]+=error*error;
                            a[5]+=MasteryKernel.support(policies.get(m),state[m][t]).doubleValue();
                            if(truth[t]<.75 && AssessmentRules.reached(p,state[m][t].count(),confirmation)) a[6]++;
                        }
                        var r=ranks.computeIfAbsent(m+":"+n,k->new double[5]);
                        double min=Arrays.stream(truth).min().orElseThrow();int trueMin=-1, ties=0;
                        for(int t=0;t<truth.length;t++) if(truth[t]==min){trueMin=t;ties++;}
                        if(Arrays.stream(state[m]).anyMatch(s->s.count()<2) || ties!=1) continue;
                        int estimated=0,chosen=-1,minimum=policies.get(m).algorithm().equals("v1")?1:2;
                        double pair=0,pairs=0;
                        for(int t=0;t<truth.length;t++) {
                            if(state[m][t].mastery().compareTo(state[m][estimated].mastery())<0) estimated=t;
                            double p=state[m][t].mastery().doubleValue();
                            if(AssessmentRules.eligible(p,state[m][t].count(),confirmation,minimum)) {
                                if(chosen<0 || compare(state[m][t],state[m][chosen],confirmation)<0) chosen=t;
                            }
                            for(int u=t+1;u<truth.length;u++) if(truth[t]!=truth[u]) {
                                pairs++;int cmp=state[m][t].mastery().compareTo(state[m][u].mastery());
                                pair+=cmp==0 ? .5 : Math.signum(cmp)==Math.signum(truth[t]-truth[u]) ? 1 : 0;
                            }
                        }
                        r[0]++;r[1]+=estimated==trueMin?1:0;r[2]+=pairs==0?0:pair/pairs;
                        r[3]+=min>=.75 ? chosen<0?1:0 : chosen==trueMin?1:0;
                    }
                }
            }
            for(int n:checkpoints) for(int m=0;m<2;m++) {
                for(int t=0;t<formats.size();t++) {
                    var a=stats.get(m+":"+t+":"+n);double k=a[0];
                    curves.append(String.join(",",name,versions.get(m),formats.get(t),""+n,""+truth[t],""+(a[1]/k),""+(a[2]/k),""+(a[3]/k),""+Math.sqrt(a[4]/k),""+(a[5]/k),""+(a[6]/k))).append('\n');
                }
                var r=ranks.get(m+":"+n);double k=r[0];
                rankings.append(String.join(",",name,versions.get(m),""+n,""+(int)k,k==0?"":""+(r[1]/k),k==0?"":""+(r[2]/k),k==0?"":""+(r[3]/k))).append('\n');
            }
        }
        Files.createDirectories(output);Files.writeString(output.resolve("curves.csv"),curves,StandardCharsets.UTF_8);
        Files.writeString(output.resolve("priority.csv"),rankings,StandardCharsets.UTF_8);
        Files.writeString(output.resolve("run.json"),mapper.writerWithDefaultPrettyPrinter().writeValueAsString(Map.of("seed",seed,"learnersPerScenario",learners,"config",cfg)),StandardCharsets.UTF_8);
    }
    private static int compare(MasteryKernel.State a,MasteryKernel.State b,int confirmation) {
        int tier=Integer.compare(AssessmentRules.priorityTier(a.mastery().doubleValue(),a.count(),confirmation),AssessmentRules.priorityTier(b.mastery().doubleValue(),b.count(),confirmation));
        return tier!=0 ? tier : a.mastery().compareTo(b.mastery());
    }
}
