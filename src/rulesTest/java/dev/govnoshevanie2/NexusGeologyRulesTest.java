package dev.govnoshevanie2;

import java.util.*;

public final class NexusGeologyRulesTest {
    public static void run(){
        var seen=EnumSet.noneOf(NexusGeologyRules.Style.class);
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
        System.out.println("NexusGeologyRulesTest PASS: eight 3-D material styles, bounded deterministic palettes");
    }
    private static void require(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
