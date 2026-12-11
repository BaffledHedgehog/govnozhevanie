package dev.govnoshevanie2;

public final class WorldDecayRulesTest {
    public static void run(){
        require(WorldDecayRules.distance(13,24,10,20)==5,"spawn-relative radial distance");
        require(WorldDecayRules.meteorProbability(199_999.99)==0,"no meteors inside two hundred thousand blocks");
        require(Math.abs(WorldDecayRules.meteorProbability(200_000)*1200-.204)<1e-10,"inclusive two-hundred-thousand threshold");
        require(Math.abs(WorldDecayRules.meteorProbability(1_000_000)*1200-1.164)<1e-10,"preserved far-distance rate");
        require(Math.abs(WorldDecayRules.meteorProbability(30_000_000)*1200-35.964)<1e-8,"30M meteors/minute, per player");
        require(!WorldDecayRules.lavaWater(100_000) && !WorldDecayRules.lavaWater(100_001),"lava conversion is disabled at every distance");
        require(!WorldDecayRules.removeBedrock(100_000) && WorldDecayRules.removeBedrock(100_001),"strict bedrock threshold remains");
        require(!WorldDecayRules.zombieVillage(300_000) && WorldDecayRules.zombieVillage(300_001),"strict village threshold");
        require(WorldDecayRules.bonusLootRolls(7999)==0 && WorldDecayRules.bonusLootRolls(30_000_000)==3750,"loot growth");
        require(WorldDecayRules.extraJigsawDepth(30_000_000)==6000,"no depth-20 clamp");
        require(WorldDecayRules.lightningBound(0)==100000 && WorldDecayRules.lightningBound(10000)==50000 && WorldDecayRules.lightningBound(30000000)==33,"native storm bound scales with distance");
        require(WorldDecayRules.spawnerProbability(4000)==.01 && WorldDecayRules.spawnerProbability(400_000)==1,"spawner probability cap");
        require(WorldDecayRules.tntVeinProbability(50_000)==0 && WorldDecayRules.tntVeinProbability(60_000)==.02 && WorldDecayRules.tntVeinProbability(2_000_000)==1,"TNT chance per vein");
        for(int boundary:new int[]{0,15000,40000,80000,100000,300000,30000000}){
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
            double near=WorldDecayRules.densityOffset(42,12345,y,-54321,200_000,-64,320);
            double far=WorldDecayRules.densityOffset(42,12345,y,-54321,500_000,-64,320);
            require(Math.abs(near)>1e-5,"distance noise remains active through height band y="+y);
            require(Math.abs(far)>Math.abs(near),"distance amplification grows continuously through height band y="+y);
        }
        for(int y=64;y<288;y++){
            double below=WorldDecayRules.terrainDensity(42,12345,y,-54321,200_000,-64,320,63,-.458333);
            double above=WorldDecayRules.terrainDensity(42,12345,y,-54321,200_000,-64,320,63,-.025);
            require(Math.signum(below)==Math.signum(above),"native negative density magnitude cannot create a separate upper terrain band");
        }
        System.out.println("WorldDecayRulesTest PASS: thresholds, rates, bounds, spawn-relative distance and continuous seeded terrain.");
    }
    private static void require(boolean value,String reason){if(!value)throw new AssertionError(reason);}
}
