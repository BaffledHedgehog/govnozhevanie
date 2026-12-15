package dev.govnoshevanie2;

import java.util.*;

/** Geometry coverage rather than counting differently named seeds as terrain types. */
public final class NexusTerrainRulesTest {
    public static void main(String[] args){run();}
    public static void run(){
        var ids=new HashSet<String>();var masks=new HashMap<Long,String>();
        long samples=0;long started=System.nanoTime();double slowest=0;String slowestId="";
        for(var f:NexusTerrainRules.Family.values())for(var t:NexusTerrainRules.Topology.values()){
            var s=new NexusTerrainRules.Spec(f,t,772431,-64,384,48,1.3,1.2,.7);
            require(ids.add(s.id()),"duplicate ID");long fingerprint=17;int positive=0,negative=0;
            long before=System.nanoTime();
            // Stagger samples to avoid matching a periodic function's nodes exclusively.
            for(int y=0;y<24;y++)for(int z=0;z<24;z++)for(int x=0;x<24;x++){
                int wx=-306+x*29+y%3,wy=-61+y*15,wz=-294+z*27+x%5;
                double d=s.density(wx,wy,wz);samples++;
                require(Double.isFinite(d)&&d>=-12&&d<=12,"nonfinite/range "+s.id());
                if(d>0)positive++;else negative++;
                fingerprint=(fingerprint^(d>0?1:0))*1099511628211L;
                if(x==0&&z==0)require(Double.doubleToLongBits(d)==Double.doubleToLongBits(s.density(wx,wy,wz)),"nondeterministic "+s.id());
            }
            double elapsed=(System.nanoTime()-before)/1e6;if(elapsed>slowest){slowest=elapsed;slowestId=s.id();}
            require(positive>0&&negative>0,"empty/full geometry "+s.id()+" "+positive);
            var previous=masks.put(fingerprint,s.id());require(previous==null,"identical solid masks: "+previous+" and "+s.id());
            for(int c:new int[]{-30000000,-1,0,1,30000000}){
                require(s.density(c,-64,c)<=0&&s.density(c,319,c)<=0,"world-limit solid slice "+s.id());
                require(Double.isFinite(s.density(c,122,-c)),"border nonfinite");
            }
            if(!s.badApple())require(s.density(s.anchorX(),s.anchorY(),s.anchorZ())>0,"missing natural landing landform "+s.id());
        }
        require(ids.size()==NexusTerrainRules.TYPE_COUNT&&ids.size()==256,"terrain count");
        for(int i=0;i<48;i++){
            double x=NexusBadAppleField.pivotX(i),z=NexusBadAppleField.pivotZ(i);
            require(NexusBadAppleField.sample(i,x,z)>0,"Bad Apple anchor outside frame");
        }
        // Immutable samplers must agree when generation order/worker threads differ.
        var specs=java.util.stream.IntStream.range(0,128).mapToObj(i->NexusTerrainRules.create(i,-64,384)).toList();
        double[] serial=specs.stream().mapToDouble(s->s.density(-1009,74,2011)).toArray();
        double[] parallel=specs.parallelStream().mapToDouble(s->s.density(-1009,74,2011)).toArray();
        require(Arrays.equals(serial,parallel),"generation depends on worker order");
        System.out.printf(java.util.Locale.ROOT,"NexusTerrainRulesTest PASS: 256 distinct solid masks, %,d samples, deterministic parallel fields; %.0f ms total; slowest %s %.1f ms/13,824 samples.%n",samples,(System.nanoTime()-started)/1e6,slowestId,slowest);
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
