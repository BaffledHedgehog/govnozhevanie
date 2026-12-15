package dev.govnoshevanie2;

import java.util.*;

/** Fixed-seed raw volume masks reject copied names, empty formulas and hidden landing-platform fixes. */
public final class NexusProjectGeometryRulesTest {
    public static void run(){
        require(NexusProjectGeometry.COUNT==200,"source catalogue size");
        var ids=new HashSet<String>();var masks=new HashMap<Long,String>();
        var base=new NexusTerrainRules.Spec(NexusTerrainRules.Family.ROLLING_WAVES,
            NexusTerrainRules.Topology.MASS,772431,-64,384,48,1.3,1.2,.7);
        int samples=0;long started=System.nanoTime();
        for(int i=0;i<NexusProjectGeometry.COUNT;i++){
            String id=NexusProjectGeometry.idAt(i);require(ids.add(id),"repeated source ID: "+id);
            long mask=17;int solid=0,air=0;
            for(int y=0;y<24;y++)for(int z=0;z<20;z++)for(int x=0;x<20;x++){
                int wx=-306+x*31+y%3,wy=-61+y*15,wz=-294+z*29+x%5;
                double nx=(wx+base.phase()*13)/base.scale()/base.stretch(),nz=(wz-base.phase()*7)/base.scale();
                double ny=(wy-(base.minY()+base.height()*.46))/base.scale(),n=(wy-base.minY())/(double)base.height();
                double density=NexusProjectGeometry.sampleAt(i,base,nx,ny,nz,n,wx,wz);samples++;
                require(Double.isFinite(density),"nonfinite source geometry: "+id);
                if(density>0)solid++;else air++;
                mask=(mask^(density>0?1:0))*1099511628211L;
            }
            require(solid>0&&air>0,"empty/full raw source volume: "+id);
            String duplicate=masks.put(mask,id);require(duplicate==null,"identical source volumes: "+duplicate+" / "+id);
        }
        // The native terrain dispatcher must expose every source recipe, including at the world border.
        long[] seeds=new long[NexusProjectGeometry.COUNT];Arrays.fill(seeds,Long.MIN_VALUE);int found=0;
        for(long seed=0;seed<10000&&found<seeds.length;seed++){
            int i=NexusProjectGeometry.index(seed);if(seeds[i]==Long.MIN_VALUE){seeds[i]=seed;found++;}
        }
        require(found==seeds.length,"unreachable source recipes");
        var family=NexusTerrainRules.Family.valueOf("PROJECT_GEOMETRY");
        for(int i=0;i<seeds.length;i++){
            var spec=new NexusTerrainRules.Spec(family,NexusTerrainRules.Topology.MASS,seeds[i],-64,384,48,1.3,1.2,.7);
            require(spec.id().contains(NexusProjectGeometry.idAt(i)),"source recipe lost its persistent ID");
            for(int c:new int[]{-30000000,-1,0,1,30000000}){
                double a=spec.densityWithoutAnchor(c,97,-c),b=spec.densityWithoutAnchor(c,97,-c);
                require(Double.isFinite(a)&&Double.doubleToLongBits(a)==Double.doubleToLongBits(b),"unstable far source density");
            }
        }
        System.out.printf(Locale.ROOT,"NexusProjectGeometryRulesTest PASS: 200 source projects, 200 distinct fixed-seed raw volume masks, %,d samples; %.0f ms.%n",samples,(System.nanoTime()-started)/1e6);
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
