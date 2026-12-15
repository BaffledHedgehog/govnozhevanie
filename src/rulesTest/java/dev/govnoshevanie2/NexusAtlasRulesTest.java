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
        int standardHeights=0,variedHeights=0;
        var forkFamilies=EnumSet.noneOf(NexusTerrainRules.Family.class);
        var forkTopologies=EnumSet.noneOf(NexusTerrainRules.Topology.class);
        var templates=java.util.stream.IntStream.range(0,12).mapToObj(i->"terrain_"+i).toList();
        for(int seed=0;seed<1000;seed++){
            int height=NexusProfile.create(seed,seed,0,0).height();
            if(height==384)standardHeights++;else variedHeights++;
            if(NexusAtlasRules.overworldFork(seed)){
                var atlas=NexusAtlasRules.create(seed,-64,384,templates);
                for(var form:atlas.landforms()){forkFamilies.add(form.family());forkTopologies.add(form.topology());}
            }
        }
        require(standardHeights>=880&&standardHeights<=920,"most new Nexus profiles must be 384 blocks tall: "+standardHeights);
        require(variedHeights>=80&&variedHeights<=120,"retain a minority of varied Nexus heights: "+variedHeights);
        require(forkFamilies.size()==NexusTerrainRules.Family.values().length,"fork biome palettes must retain every random terrain family");
        require(forkTopologies.size()==NexusTerrainRules.Topology.values().length,"fork biome palettes must retain all terrain topologies");
        checkPreDecorationSolidFractions();
        checkVolumetricCaves();
        System.out.println("NexusAtlasRulesTest PASS: 80/20 worlds, 100 reachable biomes, 2..30 distinct cave floors, parallel/far-coordinate stability");
    }
    /** Samples the density leaf itself across chunk edges, before any features or decorations run. */
    private static void checkPreDecorationSolidFractions(){
        var templates=java.util.stream.IntStream.range(0,12).mapToObj(i->"terrain_"+i).toList();
        int profiles=64,flatRuns=0,maximumFlatRun=0,totalBands=0,nearAirBands=0,rawLandProfiles=0;
        double minimumFinalSolid=1;
        for(int p=0;p<profiles;p++){
            long seed=p*7919L-200000;var spec=NexusAtlasRules.create(seed,-64,384,templates);
            require(spec.version()==3,"new Atlas densities must version the cave biome selection");
            int run=0,profileMaxRun=0;boolean hadRawLand=false,hadFlatRun=false;
            for(int y0=-32;y0<spec.caveRoof()-16;y0+=4){
                int raw=0,solid=0,total=0;
                for(int y=y0;y<y0+4;y+=2)for(int z=-64;z<64;z+=4)for(int x=-64;x<64;x+=4){
                    if(spec.densityBeforeCaves(x,y,z)>0){raw++;hadRawLand=true;}
                    if(spec.density(x,y,z)>0)solid++;
                    total++;
                }
                double rawFraction=raw/(double)total,finalFraction=solid/(double)total;
                minimumFinalSolid=Math.min(minimumFinalSolid,finalFraction);totalBands++;
                boolean caveCutAirBand=rawFraction>=.25&&finalFraction<=.02;
                if(finalFraction<.02)nearAirBands++;
                if(caveCutAirBand){run++;profileMaxRun=Math.max(profileMaxRun,run);}else run=0;
                if(run>=4)hadFlatRun=true;
            }
            if(hadRawLand)rawLandProfiles++;
            if(hadFlatRun)flatRuns++;
            maximumFlatRun=Math.max(maximumFlatRun,profileMaxRun);
            require(spec.caves().size()>=2&&spec.caves().size()<=30,"cave layer count changed");
        }
        require(rawLandProfiles>=profiles*.9,"random form catalogues lack exposed raw landform density: "+rawLandProfiles+"/"+profiles);
        require(flatRuns<=profiles*.1,"four-block cave-cut air slabs in too many profiles: "+flatRuns+"/"+profiles);
        require(maximumFlatRun<8,"cave cuts produced an eight-band flat air slab: "+maximumFlatRun);
        System.out.printf(java.util.Locale.ROOT,"Nexus Atlas pre-decoration density: %d profiles, %d 4-block bands, min final solid %.3f, near-air %d, cave-cut slab profiles %d, max run %d.%n",
            profiles,totalBands,minimumFinalSolid,nearAirBands,flatRuns,maximumFlatRun);
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
    private static void checkVolumetricCaves(){
        int samples=0,open=0;double maxPlane=0;
        for(int seed=0;seed<24;seed++){
            var s=NexusAtlasRules.create(seed,-64,384,Collections.nCopies(8,"plains"));
            for(int y=-48;y<s.caveRoof();y+=7)for(int z=-90;z<=90;z+=30)for(int x=-90;x<=90;x+=30){
                int nearest=s.nearestLayer(y);double full=0,local=0;
                for(int l=0;l<s.caves().size();l++){
                    double field=s.caveVoid(l,x,y,z);full=Math.max(full,field);
                    if(Math.abs(l-nearest)<=1)local=Math.max(local,field);
                }
                require(local==full,"bounded cave selection creates a cut at a domain boundary");
            }
            for(int y=-48;y<s.caveRoof();y+=8){
                int plane=0,total=0;
                for(int z=-128;z<128;z+=8)for(int x=-128;x<128;x+=8){
                    int at=s.nearestLayer(y);double field=s.caveVoid(at,x,y,z);
                    if(at>0)field=Math.max(field,s.caveVoid(at-1,x,y,z));
                    if(at+1<s.caves().size())field=Math.max(field,s.caveVoid(at+1,x,y,z));
                    if(field>0){plane++;open++;}total++;samples++;
                    int sea=64;
                    require(!s.supportedSurfaceWater(x,z,sea)||s.density(x,sea-8,z)>0,"unsupported water basin");
                }
                maxPlane=Math.max(maxPlane,plane/(double)total);
            }
        }
        require(open>samples*.04&&open<samples*.7,"cave networks lost open/solid balance: "+open+"/"+samples);
        require(maxPlane<.9,"cave network still cuts a horizontal air sheet: "+maxPlane);
        System.out.printf(Locale.ROOT,"Volumetric caves: %d samples, %.3f open, largest horizontal cut %.3f.%n",samples,open/(double)samples,maxPlane);
    }
}
