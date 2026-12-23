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
            int minimumFloor=100,maximumFloor=-100,minimumReach=100,maximumReach=0;
            for(int ray=0;ray<32;ray++){
                double angle=ray*Math.PI/16;
                int x=(int)Math.round(Math.cos(angle)*40),z=(int)Math.round(Math.sin(angle)*40);
                int floor=plan.bottom[(z+MeteorCraterPlan.RADIUS)*MeteorCraterPlan.DIAMETER+x+MeteorCraterPlan.RADIUS];
                minimumFloor=Math.min(minimumFloor,floor);maximumFloor=Math.max(maximumFloor,floor);
                int reach=0;
                for(int r=1;r<=MeteorCraterPlan.RADIUS;r++){
                    x=(int)Math.round(Math.cos(angle)*r);z=(int)Math.round(Math.sin(angle)*r);
                    if(plan.bottom[(z+MeteorCraterPlan.RADIUS)*MeteorCraterPlan.DIAMETER+x+MeteorCraterPlan.RADIUS]<0)reach=r;
                }
                minimumReach=Math.min(minimumReach,reach);maximumReach=Math.max(maximumReach,reach);
            }
            require(maximumFloor-minimumFloor>=3,"same-radius floor heights must not form lathed concentric rings");
            require(maximumReach-minimumReach>=5,"blast propagation length varies by direction");
            // The search envelope must never cut a lobe into a circular wall.
            for(int z=-MeteorCraterPlan.RADIUS;z<=MeteorCraterPlan.RADIUS;z++)for(int x=-MeteorCraterPlan.RADIUS;x<=MeteorCraterPlan.RADIUS;x++)if(Math.hypot(x,z)>=MeteorCraterPlan.RADIUS-1){
                int i=(z+MeteorCraterPlan.RADIUS)*MeteorCraterPlan.DIAMETER+x+MeteorCraterPlan.RADIUS;
                require(plan.bottom[i]>plan.top[i],"candidate envelope leaves an empty margin around warped rim");
            }
            for(int z=-40;z<=40;z++)for(int x=-40;x<=40;x++)if(x*x+z*z<40*40){
                int i=(z+MeteorCraterPlan.RADIUS)*MeteorCraterPlan.DIAMETER+x+MeteorCraterPlan.RADIUS;
                require(Math.abs(plan.bottom[i]-plan.bottom[i+1])<=4&&Math.abs(plan.bottom[i]-plan.bottom[i+MeteorCraterPlan.DIAMETER])<=4,"coherent inner floor without isolated needles");
            }
            require(total>200_000&&total<500_000,"bounded crater work independent of coordinates");
            var shell=new java.util.HashSet<Integer>();int width=MeteorCraterPlan.SHELL_DIAMETER;
            for(int cell:plan.boundary){
                require(shell.add(cell),"boundary visits each outside block once");
                int x=cell%width-MeteorCraterPlan.RADIUS-1,z=(cell/width)%width-MeteorCraterPlan.RADIUS-1,y=cell/(width*width)-MeteorCraterPlan.DEPTH-2;
                require(!contains(plan,x,y,z),"boundary excludes the excavated volume");
                require(contains(plan,x-1,y,z)||contains(plan,x+1,y,z)||contains(plan,x,y-1,z)||contains(plan,x,y+1,z)||contains(plan,x,y,z-1)||contains(plan,x,y,z+1),"boundary is exactly one block outside the crater");
            }
        }
        require(!Arrays.equals(MeteorCraterPlan.create(1).bottom,MeteorCraterPlan.create(2).bottom),"different impacts have different outlines and floors");
        System.out.println("MeteorCraterRulesTest PASS: deterministic irregular blast, directional reach, broken contours, coherent floor and bounded volume.");
    }
    private static boolean contains(MeteorCraterPlan plan,int x,int y,int z){
        if(Math.abs(x)>MeteorCraterPlan.RADIUS||Math.abs(z)>MeteorCraterPlan.RADIUS)return false;
        int i=(z+MeteorCraterPlan.RADIUS)*MeteorCraterPlan.DIAMETER+x+MeteorCraterPlan.RADIUS;
        return y>=plan.bottom[i]&&y<=plan.top[i];
    }
    private static void require(boolean value,String reason){if(!value)throw new AssertionError(reason);}
}
