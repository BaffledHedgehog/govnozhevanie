package dev.govnoshevanie2;

/** Pure, bounded geometry; safe to prepare away from the server thread. */
final class MeteorCraterPlan {
    static final int NOMINAL_RADIUS=64, RADIUS=76, DEPTH=28, HEIGHT=12, DIAMETER=RADIUS*2+1;
    final short[] bottom=new short[DIAMETER*DIAMETER],top=new short[DIAMETER*DIAMETER];
    static final int SHELL_DIAMETER=DIAMETER+2;
    int[] boundary;
    private MeteorCraterPlan() {}
    static MeteorCraterPlan create(long seed){
        var plan=new MeteorCraterPlan();
        double phaseA=unit(seed)*Math.PI*2,phaseB=unit(seed+1)*Math.PI*2;
        double warpX0=noise(seed+2,0,0,30),warpZ0=noise(seed+3,0,0,30);
        for(int z=-RADIUS;z<=RADIUS;z++)for(int x=-RADIUS;x<=RADIUS;x++){
            int i=(z+RADIUS)*DIAMETER+x+RADIUS;
            // Reserve room for outward-warped lobes; clipping at the nominal
            // radius would reintroduce a perfectly circular cap at the rim.
            if(Math.hypot(x,z)>RADIUS){plan.bottom[i]=1;plan.top[i]=0;continue;}
            // Variable propagation length, as in LuckyTNT's explosion model,
            // represented as a coherent field instead of world-reading rays.
            // Anchored domain distortion keeps the impact at (0,0), while
            // broad directional variation prevents a circular, lathed outline.
            double wx=x+3.5*(noise(seed+2,x,z,30)-warpX0);
            double wz=z+3.5*(noise(seed+3,x,z,30)-warpZ0);
            double angle=Math.atan2(wz,wx);
            double reach=.925+.035*Math.sin(angle*3+phaseA)+.022*Math.sin(angle*5+phaseB)
                    +.025*noise(seed+4,x,z,11);
            double r=Math.hypot(wx,wz)/(NOMINAL_RADIUS*reach);
            double shape=1-r*r;
            if(shape<=0){plan.bottom[i]=1;plan.top[i]=0;continue;}
            double profile=Math.pow(Math.min(1,shape),.62);
            // Real broken rock has coherent shelves and valleys throughout its
            // exposed floor, not the same height on every polar contour.
            double irregularity=3.8*noise(seed+5,x,z,15)+2.4*noise(seed+6,x,z,5)
                    +.75*noise(seed+7,x,z,2.4);
            double weight=Math.sin(Math.min(1,r)*Math.PI*.5);
            double fringe=Math.clamp((r-.82)/.18,0,1);
            // LuckyTNT's meteor keeps a solid interior and erodes its fringe.
            // Restrict independent variation to this thin outer layer; whole
            // columns remain open, so it cannot leave isolated floating rocks.
            double erosion=fringe*(unit(seed^((long)x<<32)^(z&0xffffffffL))-.35)*1.6;
            double depth=Math.clamp(DEPTH*profile+irregularity*weight+erosion,0,DEPTH);
            plan.bottom[i]=(short)-Math.round(depth);
            plan.top[i]=(short)Math.round(Math.clamp(HEIGHT*profile+irregularity*.25*weight,0,HEIGHT));
        }
        var shell=new java.util.HashSet<Integer>();
        for(int z=-RADIUS;z<=RADIUS;z++)for(int x=-RADIUS;x<=RADIUS;x++){
            int i=(z+RADIUS)*DIAMETER+x+RADIUS;
            if(plan.bottom[i]>plan.top[i])continue;
            plan.addShell(shell,x,plan.bottom[i]-1,z);plan.addShell(shell,x,plan.top[i]+1,z);
            for(int y=plan.bottom[i];y<=plan.top[i];y++){
                plan.addShell(shell,x-1,y,z);plan.addShell(shell,x+1,y,z);
                plan.addShell(shell,x,y,z-1);plan.addShell(shell,x,y,z+1);
            }
        }
        plan.boundary=shell.stream().mapToInt(Integer::intValue).toArray();
        return plan;
    }
    private void addShell(java.util.Set<Integer> shell,int x,int y,int z){
        if(Math.abs(x)<=RADIUS&&Math.abs(z)<=RADIUS){int i=(z+RADIUS)*DIAMETER+x+RADIUS;if(y>=bottom[i]&&y<=top[i])return;}
        shell.add(((y+DEPTH+2)*SHELL_DIAMETER+z+RADIUS+1)*SHELL_DIAMETER+x+RADIUS+1);
    }
    private static double noise(long seed,double x,double z,double scale){return WorldDecayRules.noise(seed,x/scale,0,z/scale);}
    private static double unit(long seed){return (WorldDecayRules.mix(seed)>>>11)*0x1.0p-53;}
}
