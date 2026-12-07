package dev.govnoshevanie2;

import java.util.Arrays;

public final class MeteorCraterRulesTest {
    static void run(){
        for(long seed=-8;seed<=8;seed++){
            var plan=MeteorCraterPlan.create(seed);var repeated=MeteorCraterPlan.create(seed);
            require(Arrays.equals(plan.bottom,repeated.bottom)&&Arrays.equals(plan.top,repeated.top),"deterministic pure geometry");
            int total=0;
            for(int i=0;i<plan.bottom.length;i++){
                require(plan.bottom[i]>=-MeteorCraterPlan.DEPTH&&plan.top[i]<=MeteorCraterPlan.HEIGHT,"bounded vertical extent");
                if(plan.top[i]>=plan.bottom[i])total+=plan.top[i]-plan.bottom[i]+1;
            }
            int middle=MeteorCraterPlan.RADIUS*MeteorCraterPlan.DIAMETER+MeteorCraterPlan.RADIUS;
            require(plan.bottom[middle]==-28&&plan.top[middle]==12,"deep central bowl");
            require(plan.bottom[middle+48]>plan.bottom[middle]&&plan.bottom[middle+60]>plan.bottom[middle+48],"shallower outer rim");
            require(total>200_000&&total<500_000,"bounded crater work independent of coordinates");
        }
        System.out.println("MeteorCraterRulesTest PASS: deterministic saucer, central depth, shallow rim and bounded volume.");
    }
    private static void require(boolean value,String reason){if(!value)throw new AssertionError(reason);}
}
