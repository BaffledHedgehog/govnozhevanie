package dev.govnoshevanie2;

import java.util.*;

/** Geometry coverage rather than counting differently named seeds as terrain types. */
public final class NexusTerrainRulesTest {
    public static void main(String[] args){run();}
    public static void run(){
        var ids=new HashSet<String>();var masks=new HashMap<Long,String>();
        var newMasks=new EnumMap<NexusTerrainRules.Topology,Map<Long,String>>(NexusTerrainRules.Topology.class);
        long samples=0;long started=System.nanoTime();double slowest=0;String slowestId="";
        for(var f:NexusTerrainRules.Family.values())for(var t:NexusTerrainRules.Topology.values()){
            var s=new NexusTerrainRules.Spec(f,t,772431,-64,384,48,1.3,1.2,.7);
            boolean raw=f.ordinal()>=NexusTerrainRules.LEGACY_FAMILY_COUNT;
            require(ids.add(s.id()),"duplicate ID");long fingerprint=17;int positive=0,negative=0;
            long before=System.nanoTime();
            // Stagger samples to avoid matching a periodic function's nodes exclusively.
            for(int y=0;y<24;y++)for(int z=0;z<24;z++)for(int x=0;x<24;x++){
                int wx=-306+x*29+y%3,wy=-61+y*15,wz=-294+z*27+x%5;
                double d=raw?s.densityWithoutAnchor(wx,wy,wz):s.density(wx,wy,wz);samples++;
                require(Double.isFinite(d)&&d>=-12&&d<=12,"nonfinite/range "+s.id());
                if(d>0)positive++;else negative++;
                fingerprint=(fingerprint^(d>0?1:0))*1099511628211L;
                if(x==0&&z==0){
                    double repeated=raw?s.densityWithoutAnchor(wx,wy,wz):s.density(wx,wy,wz);
                    require(Double.doubleToLongBits(d)==Double.doubleToLongBits(repeated),"nondeterministic "+s.id());
                }
            }
            double elapsed=(System.nanoTime()-before)/1e6;if(elapsed>slowest){slowest=elapsed;slowestId=s.id();}
            require(positive>0&&negative>0,"empty/full geometry "+s.id()+" "+positive);
            // A subtraction may leave a thin existing shape unchanged where its
            // cutting volume misses it. Compare different families within each
            // topology, while preserving the original 256-mask legacy regression.
            var compared=raw?newMasks.computeIfAbsent(t,ignored->new HashMap<>()):masks;
            var previous=compared.put(fingerprint,s.id());require(previous==null,"identical solid masks: "+previous+" and "+s.id());
            for(int c:new int[]{-30000000,-1,0,1,30000000}){
                require(s.density(c,-64,c)<=0&&s.density(c,319,c)<=0,"world-limit solid slice "+s.id());
                require(Double.isFinite(s.density(c,122,-c)),"border nonfinite");
            }
            if(!s.badApple())require(s.density(s.anchorX(),s.anchorY(),s.anchorZ())>0,"missing natural landing landform "+s.id());
        }
        require(ids.size()==NexusTerrainRules.Family.values().length*NexusTerrainRules.Topology.values().length,
                "family/topology IDs");
        require(NexusTerrainRules.TYPE_COUNT==(NexusTerrainRules.PROJECT_FAMILY_INDEX+
                        NexusTerrainRules.PROJECT_RECIPE_COUNT)*NexusTerrainRules.Topology.values().length,
                "weighted project geometry count");
        require(NexusFractalRules.FORMULA_COUNT==100,"fractal formula catalog count");
        testRawFractalFields();
        testLogSpiral();
        for(int i=0;i<48;i++){
            double x=NexusBadAppleField.pivotX(i),z=NexusBadAppleField.pivotZ(i);
            require(NexusBadAppleField.sample(i,x,z)>0,"Bad Apple anchor outside frame");
        }
        // Immutable samplers must agree when generation order/worker threads differ.
        var specs=java.util.stream.IntStream.range(0,128).mapToObj(i->NexusTerrainRules.create(i,-64,384)).toList();
        double[] serial=specs.stream().mapToDouble(s->s.density(-1009,74,2011)).toArray();
        double[] parallel=specs.parallelStream().mapToDouble(s->s.density(-1009,74,2011)).toArray();
        require(Arrays.equals(serial,parallel),"generation depends on worker order");
        int expandedFractals=0,legacyFractals=0,expandedProjects=0;
        for(int i=0;i<4096;i++){
            var old=NexusTerrainRules.create(i,-64,384);var expanded=NexusTerrainRules.createExpanded(i,-64,384);
            require(old.family().ordinal()<NexusTerrainRules.LEGACY_FAMILY_COUNT,"legacy sampler selected appended family");
            if(expanded.family().ordinal()>=NexusTerrainRules.FRACTAL_FAMILY_INDEX
                    &&expanded.family()!=NexusTerrainRules.Family.PROJECT_GEOMETRY)expandedFractals++;
            if(expanded.family()==NexusTerrainRules.Family.PROJECT_GEOMETRY)expandedProjects++;
            if(expanded.family().ordinal()<NexusTerrainRules.FRACTAL_FAMILY_INDEX)legacyFractals++;
        }
        require(expandedFractals>0&&expandedProjects>0&&legacyFractals>0,"expanded sampler weighted catalog coverage");
        System.out.printf(java.util.Locale.ROOT,"NexusTerrainRulesTest PASS: %,d family/topology IDs, 100 distinct raw fractals, 200 weighted source recipes, %,d samples, deterministic parallel fields; %.0f ms total; slowest %s %.1f ms/13,824 samples.%n",ids.size(),samples,(System.nanoTime()-started)/1e6,slowestId,slowest);
    }
    private static void testLogSpiral(){
        var spiral=new NexusTerrainRules.Spec(NexusTerrainRules.Family.GLOBAL_LOG_SPIRAL,
                NexusTerrainRules.Topology.MASS,188203,-64,384,64,1,1.1,.4);
        int y=spiral.anchorY()+38;int x=27_000_000,z=-16_345_671;
        double center=spiral.densityWithoutAnchor(x,y,z),adjacent=spiral.densityWithoutAnchor(x+1,y,z);
        require(Double.isFinite(center)&&Double.isFinite(adjacent)&&Math.abs(center-adjacent)<.25,
                "global log spiral remains continuous at far coordinates");
        double below=spiral.densityWithoutAnchor(-27_000_000,y,-1),above=spiral.densityWithoutAnchor(-27_000_000,y,1);
        require(Math.abs(below-above)<.35,"global log spiral has no atan2 branch seam");
        double largestPeriodDifference=0;int nominalLocalPeriod=(int)Math.round(4*spiral.scale()*spiral.stretch());
        for(int i=0;i<64;i++){
            int sx=x+i*19,sz=z-i*13;
            largestPeriodDifference=Math.max(largestPeriodDifference,Math.abs(
                    spiral.densityWithoutAnchor(sx,y,sz)-spiral.densityWithoutAnchor(sx+nominalLocalPeriod,y,sz)));
        }
        require(largestPeriodDifference>.01,"global log spiral is not a repeated local-period field");
    }
    private static void testRawFractalFields(){
        var masks=new HashMap<Long,NexusFractalRules.Formula>();
        for(int formula=0;formula<NexusFractalRules.FORMULA_COUNT;formula++){
            long mask=17;int positive=0,negative=0;var zSlices=new HashSet<Long>();
            for(int y=0;y<24;y++)for(int z=0;z<24;z++)for(int x=0;x<24;x++){
                double d=NexusFractalRules.sample(formula,772431,(x-11.5)*.27,(y-11.5)*.27,
                        (z-11.5)*.27,0,1.2);
                require(Double.isFinite(d),"raw fractal nonfinite "+NexusFractalRules.Formula.values()[formula]);
                if(d>0)positive++;else negative++;
                mask=(mask^(d>0?1:0))*1099511628211L;
            }
            for(int z=0;z<24;z++){
                long slice=17;
                for(int y=0;y<24;y++)for(int x=0;x<24;x++){
                    double d=NexusFractalRules.sample(formula,772431,(x-11.5)*.27,(y-11.5)*.27,
                            (z-11.5)*.27,0,1.2);
                    slice=(slice^(d>0?1:0))*1099511628211L;
                }
                zSlices.add(slice);
            }
            var name=NexusFractalRules.Formula.values()[formula];
            require(positive>0&&negative>0,"raw fractal is empty/full "+name);
            require(zSlices.size()>=3,"raw fractal is a flat or single-slice extrusion "+name);
            var previous=masks.put(mask,name);
            require(previous==null,"raw fractal masks match: "+previous+" and "+name);
        }
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
