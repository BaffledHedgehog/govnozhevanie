package dev.govnoshevanie2;

/** Pure, bounded geometry; safe to prepare away from the server thread. */
final class MeteorCraterPlan {
    static final int RADIUS=64, DEPTH=28, HEIGHT=12, DIAMETER=RADIUS*2+1;
    final short[] bottom=new short[DIAMETER*DIAMETER],top=new short[DIAMETER*DIAMETER];
    private MeteorCraterPlan() {}
    static MeteorCraterPlan create(long seed){
        var plan=new MeteorCraterPlan();
        for(int z=-RADIUS;z<=RADIUS;z++)for(int x=-RADIUS;x<=RADIUS;x++){
            int i=(z+RADIUS)*DIAMETER+x+RADIUS;
            double r=Math.hypot(x,z)/RADIUS;
            double edgeNoise=WorldDecayRules.noise(seed,x/13.0,0,z/13.0)*.035;
            double shape=1-r*r+edgeNoise*Math.min(1,r*2);
            if(shape<=0){plan.bottom[i]=1;plan.top[i]=0;continue;}
            double profile=Math.pow(Math.min(1,shape),.7);
            plan.bottom[i]=(short)-Math.round(DEPTH*profile);
            plan.top[i]=(short)Math.round(HEIGHT*profile);
        }
        return plan;
    }
}
