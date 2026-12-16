package dev.govnoshevanie2;

import java.util.*;

public final class NexusGeologyRulesTest {
    public static void run(){
        var seen=EnumSet.noneOf(NexusGeologyRules.Style.class);
        int stratified=0;long[][] transitions=new long[NexusGeologyRules.Style.values().length][3];int accidentalBands=0;
        for(int seed=0;seed<4096;seed++){var style=NexusGeologyRules.style(seed);seen.add(style);if(style==NexusGeologyRules.Style.STRATA)stratified++;}
        require(stratified>=8&&stratified<=64,"deliberate horizontal geology must remain rare: "+stratified+"/4096");
        for(int seed=0;seed<256;seed++){
            int side=32;var field=new int[side*side*side];int width=6+seed%23;
            var style=NexusGeologyRules.style(seed);long[] changes=new long[3];
            for(int y=0;y<side;y++)for(int z=0;z<side;z++)for(int x=0;x<side;x++)field[(y*side+z)*side+x]=NexusGeologyRules.index(seed,width,3,x*4-64,y*4-64,z*4-64);
            for(int y=0;y<side-1;y++)for(int z=0;z<side-1;z++)for(int x=0;x<side-1;x++){
                int i=(y*side+z)*side+x,v=field[i];
                if(v!=field[i+1])changes[0]++;if(v!=field[i+side*side])changes[1]++;if(v!=field[i+side])changes[2]++;
            }
            for(int axis=0;axis<3;axis++)transitions[style.ordinal()][axis]+=changes[axis];
            if(style!=NexusGeologyRules.Style.STRATA&&changes[1]>32&&changes[1]>3*(changes[0]+changes[2]))accidentalBands++;
        }
        require(accidentalBands<=2,"common material domains collapsed into horizontal cakes: "+accidentalBands+"/256");
        double worst=0;
        for(var style:NexusGeologyRules.Style.values())if(style!=NexusGeologyRules.Style.STRATA){
            long[] change=transitions[style.ordinal()];
            double ratio=change[1]/(double)Math.max(1,change[0]+change[2]);worst=Math.max(worst,ratio);
            require(change[0]>0&&change[1]>0&&change[2]>0,"unvarying material axis: "+style);
            require(ratio<1.4,"common style dominates horizontal slicing: "+style+" ratio="+ratio);
        }
        for(int seed=0;seed<200;seed++){
            seen.add(NexusGeologyRules.style(seed));
            int differentXZ=0,differentY=0;
            for(int y=-96;y<=96;y+=24)for(int x=-192;x<=192;x+=12)for(int z=-192;z<=192;z+=12){
                int value=NexusGeologyRules.index(seed,12,3,x,y,z);
                require(value>=0&&value<3,"geology palette bounds");
                require(value==NexusGeologyRules.index(seed,12,3,x,y,z),"geology determinism");
                if(value!=NexusGeologyRules.index(seed,12,3,x+37,y,z+29))differentXZ++;
                if(value!=NexusGeologyRules.index(seed,12,3,x,y+23,z))differentY++;
            }
            var style=NexusGeologyRules.style(seed);
            if(style!=NexusGeologyRules.Style.MASSIVE&&style!=NexusGeologyRules.Style.INCLUSIONS)
                require(differentXZ>0&&differentY>0,"geology is an unvarying horizontal slab: "+seed);
            for(int c:new int[]{-30000000,0,30000000}){
                require(NexusGeologyRules.index(seed,3,1,c,-64,-c)==0,"single rock palette");
                int rock=NexusGeologyRules.index(seed,32,12,c,319,-c);
                require(rock>=0&&rock<12,"world border geology");
            }
        }
        require(seen.size()==8,"unreachable geological style");
        System.out.println("NexusGeologyRulesTest PASS: eight 3-D material styles; rare strata "+stratified+"/4096; 256 raw32-cube masks, accidental cakes "+accidentalBands+", max common Y/(X+Z) transition ratio "+worst+"; deterministic bounded palettes");
    }
    private static void require(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
