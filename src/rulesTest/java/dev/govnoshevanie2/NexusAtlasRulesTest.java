package dev.govnoshevanie2;

import java.util.*;

public final class NexusAtlasRulesTest {
    public static void run(){
        int forks=0;var layerCounts=new HashSet<Integer>();var scales=new HashSet<Integer>();
        for(int i=0;i<10000;i++){if(NexusAtlasRules.overworldFork(i))forks++;layerCounts.add(NexusAtlasRules.layerCount(i));}
        require(forks>7800&&forks<8200,"80% fork distribution: "+forks);
        require(layerCounts.size()==29,"2..30 cave counts not reachable");
        for(long seed:new long[]{1,2,7,30,61,100,200}){
            var names=java.util.stream.IntStream.range(0,100).mapToObj(i->i%3==0?"plains":i%3==1?"jagged_peaks":"deep_ocean").toList();
            var s=NexusAtlasRules.create(seed,-64,1536,names);scales.add((int)s.biomeScale());
            require(s.landforms().stream().map(NexusTerrainRules.Spec::seed).distinct().count()==100,"landform seeds reused");
            require(s.caves().size()==NexusAtlasRules.layerCount(seed),"layer count changed");
            var seen=new HashSet<Integer>();var fingerprints=new HashSet<Long>();
            for(int z=-24;z<=24;z++)for(int x=-24;x<=24;x++)seen.add(s.surfaceBiome((int)(x*s.biomeScale()),(int)(z*s.biomeScale())));
            require(seen.size()==100,"some biomes inaccessible: "+seen.size());
            for(int l=0;l<s.caves().size();l++){
                var cave=s.caves().get(l);int open=0;long fingerprint=17;
                for(int z=0;z<12;z++)for(int x=0;x<12;x++){
                    int wx=x*19-99,wz=z*23-100,wy=(int)cave.center();
                    double d=s.density(wx,wy,wz);require(Double.isFinite(d)&&d>=-12&&d<=12,"bad density");
                    if(d<0)open++;fingerprint=(fingerprint^Double.doubleToLongBits(d))*1099511628211L;
                }
                require(open>0,"sealed cave floor "+l);require(fingerprints.add(fingerprint),"identical cave floors");
            }
            for(int c:new int[]{-30000000,-1,0,1,30000000}){
                require(s.density(c,-64,c)<=0&&s.density(c,1471,c)<=0,"world-limit slice");
                double d=s.density(c,900,-c);require(Double.isFinite(d),"world-border NaN");
                require(d==s.density(c,900,-c),"nondeterministic density");
            }
            int y=(int)(-64+1536*(s.fork()?.84:.74))-2;
            require(s.density(s.anchor().anchorX(),y,s.anchor().anchorZ())>0,"missing arrival hill");
            double[] serial=java.util.stream.IntStream.range(0,300).mapToDouble(i->s.density(i*17-999,i*3-50,i*19)).toArray();
            double[] parallel=java.util.stream.IntStream.range(0,300).parallel().mapToDouble(i->s.density(i*17-999,i*3-50,i*19)).toArray();
            require(Arrays.equals(serial,parallel),"parallel generation mismatch");
            require(s.strataCoordinate(1200,40,-300)!=s.strataCoordinate(0,40,0),"strata have no inclination");
        }
        require(scales.size()>4,"biome sizes don't vary");
        System.out.println("NexusAtlasRulesTest PASS: 80/20 worlds, 100 reachable biomes, 2..30 distinct cave floors, parallel/far-coordinate stability");
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
