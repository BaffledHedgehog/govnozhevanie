package dev.govnoshevanie2;

public final class WorldDecayRulesTest {
    public static void run(){
        require(WorldDecayRules.distance(13,24,10,20)==5,"spawn-relative radial distance");
        require(WorldDecayRules.meteorProbability(199_999.99)==0,"no meteors inside two hundred thousand blocks");
        require(Math.abs(WorldDecayRules.meteorProbability(200_000)*1200-.00204)<1e-10,"inclusive threshold with hundredfold lower rate");
        require(Math.abs(WorldDecayRules.meteorProbability(1_000_000)*1200-.01164)<1e-10,"hundredfold lower far-distance rate");
        require(Math.abs(WorldDecayRules.meteorProbability(30_000_000)*1200-.35964)<1e-8,"30M meteors/minute, per player");
        require(!WorldDecayRules.lavaWater(100_000) && !WorldDecayRules.lavaWater(100_001),"lava conversion is disabled at every distance");
        require(!WorldDecayRules.removeBedrock(100_000) && WorldDecayRules.removeBedrock(100_001),"strict bedrock threshold remains");
        require(!WorldDecayRules.zombieVillage(300_000) && WorldDecayRules.zombieVillage(300_001),"strict village threshold");
        require(WorldDecayRules.bonusLootRolls(7999)==0 && WorldDecayRules.bonusLootRolls(30_000_000)==3750,"loot growth");
        require(WorldDecayRules.extraJigsawDepth(30_000_000)==6000,"no depth-20 clamp");
        require(WorldDecayRules.lightningBound(0)==100000 && WorldDecayRules.lightningBound(10000)==50000 && WorldDecayRules.lightningBound(30000000)==33,"native storm bound scales with distance");
        require(WorldDecayRules.spawnerProbability(4000)==.01 && WorldDecayRules.spawnerProbability(400_000)==1,"spawner probability cap");
        require(WorldDecayRules.tntVeinProbability(50_000)==0 && WorldDecayRules.tntVeinProbability(60_000)==.02 && WorldDecayRules.tntVeinProbability(2_000_000)==1,"TNT chance per vein");
        for(int boundary:new int[]{0,15000,40000,80000,100000,300000,16000000,20000000,22000000,30000000}){
            double a=WorldDecayRules.densityOffset(123,boundary,40,-16,boundary-1e-5,-64,320);
            double b=WorldDecayRules.densityOffset(123,boundary,40,-16,boundary+1e-5,-64,320);
            require(Double.isFinite(a) && Math.abs(a-b)<1e-7,"continuous amplitudes at every distance band");
        }
        for(int coordinate=-100;coordinate<=100;coordinate++){
            double left=WorldDecayRules.noise(123,coordinate-1e-7,-3.1,2.4);
            double right=WorldDecayRules.noise(123,coordinate+1e-7,-3.1,2.4);
            require(Math.abs(left-right)<1e-9,"smooth world lattice including negative coordinates");
        }
        for(int x:new int[]{0,5000,40000,100000,1000000,30000000})for(int y:new int[]{-64,40,319}){
            double value=WorldDecayRules.densityOffset(42,x,y,x,Math.hypot(x,x),-64,320);
            require(Double.isFinite(value),"finite far-border density");
            if(y==319)require(value==0,"smooth sky envelope");
        }
        for(int y:new int[]{-32,0,63,127,200,255,287}){
            double near=WorldDecayRules.densityOffset(42,12345,y,-54321,20_000_000,-64,320);
            double far=WorldDecayRules.densityOffset(42,12345,y,-54321,22_000_000,-64,320);
            require(near==0,"volumetric noise is disabled through 20M, y="+y);
            require(Math.abs(far)>1e-5,"3D terrain remains active after the 20..22M transition, y="+y);
        }
        for(int y=64;y<288;y++){
            double below=WorldDecayRules.terrainDensity(42,12345,y,-54321,200_000,-64,320,63,-.458333);
            double above=WorldDecayRules.terrainDensity(42,12345,y,-54321,200_000,-64,320,63,-.025);
            require(Math.signum(below)==Math.signum(above),"native negative density magnitude cannot create a separate upper terrain band");
        }
        require(WorldDecayRules.islandBlend(20_000_000,-32,63)==0,"no underground island replacement before 20M");
        require(WorldDecayRules.carverScale(0)==1,"native cave radius at spawn");
        require(Math.abs(WorldDecayRules.carverScale(20_000_000)-(1+.02*200_000/15_000))<1e-12,"20M cave radius matches old 200k radius");
        require(WorldDecayRules.carverScale(10_000_000)<1.14,"ordinary distances cannot reach giant cave radius cap");
        require(WorldDecayRules.carverScale(30_000_000)==1.4,"world-edge cave scale stays bounded and gradual");
        require(WorldDecayRules.carverScale(Double.MAX_VALUE)==16,"carver upper bound remains finite");
        require(WorldDecayRules.islandBlend(30_000_000,-32,63)==.5,"island transition preserves old 300k strength at 30M");
        require(WorldDecayRules.islandBlend(40_000_000,-32,63)==1,"original island curve is rescaled one hundred times");
        double legacyNoise=WorldDecayRules.noise(42,12345/48.0,40/40.0,-54321/48.0)
                +.35*WorldDecayRules.noise(42^0x24af957dd71e9c03L,12345/12.0,40/16.0,-54321/12.0);
        require(Math.abs(WorldDecayRules.densityOffset(42,12345,40,-54321,22_000_000,-64,320)
                -8*-Math.expm1(-220_000/400_000.0)*legacyNoise)<1e-12,"22M reproduces old 220k density strength after the smooth gate");
        require(WorldDecayRules.surfaceOffset(42,12345,63,-54321,0,63)==0,"native spawn surface");
        require(WorldDecayRules.surfaceOffset(42,12345,-64,-54321,2_000_000,63)==0,"surface amplification cannot carve the deep floor");
        require(WorldDecayRules.surfaceOffset(42,12345,319,-54321,2_000_000,63)==0,"surface amplification cannot fill high sky");
        require(WorldDecayRules.surfaceOffset(42,12345,63,-54321,200_000,63)!=0,"ordinary surface amplitude precedes extreme topology");
        require(WorldDecayRules.surfaceOffset(42,12345,63,-54321,20_000_000,63)!=0,"ordinary relief remains active at the 20M boundary");
        require(WorldDecayRules.surfaceOffset(42,12345,63,-54321,22_000_000,63)==0,"ordinary relief hands over after 22M");
        for(int distance:new int[]{0,200_000,2_000_000,10_000_000,19_999_999,20_000_000})
            for(int y:new int[]{-64,0,30,192,255,256,287,319}){
                require(WorldDecayRules.densityOffset(42,12345,y,-54321,distance,-64,320)==0,"no 3D noise before 20M");
                require(WorldDecayRules.terrainDensity(42,12345,y,-54321,distance,-64,320,63,-.025)==-.025,
                        "pre-20M native deep terrain and high sky are untouched: d="+distance+", y="+y);
            }
        for(int boundary:new int[]{20_000_000,22_000_000})for(int y:new int[]{0,40,63,127,287}){
            double a=WorldDecayRules.terrainDensity(42,12345,y,-54321,boundary-.001,-64,320,63,-.025);
            double b=WorldDecayRules.terrainDensity(42,12345,y,-54321,boundary+.001,-64,320,63,-.025);
            require(Math.abs(a-b)<1e-8,"continuous surface/volume handoff at "+boundary+", y="+y);
        }
        java.util.Set<Long> warped=new java.util.HashSet<>();
        for(long seed=0;seed<32;seed++)for(int x:new int[]{-29_999_984,-200_000,0,200_000,29_999_984}){
            double a=WorldDecayRules.biomeWarp(seed,x,17391,true),b=WorldDecayRules.biomeWarp(seed,x+.001,17391,true);
            require(Double.isFinite(a)&&Math.abs(a)<=256,"bounded biome warp at world edge");
            require(Math.abs(a-b)<.01,"continuous biome coordinates across region boundaries");
            require(a==WorldDecayRules.biomeWarp(seed,x,17391,true),"repeatable biome warp");
            warped.add(Double.doubleToLongBits(a));
        }
        require(warped.size()>100,"biome sizes vary by world seed and location");
        System.out.println("WorldDecayRulesTest PASS: thresholds, rates, bounds, spawn-relative distance and continuous seeded terrain.");
    }
    private static void require(boolean value,String reason){if(!value)throw new AssertionError(reason);}
}
