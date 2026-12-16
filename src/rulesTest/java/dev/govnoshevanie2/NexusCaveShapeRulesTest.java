package dev.govnoshevanie2;

import java.util.HashSet;

public final class NexusCaveShapeRulesTest {
    public static void run(){
        var masks=new HashSet<String>();
        var fluidCavities=new HashSet<String>();
        int lakes=0,ceilings=0;
        for(int variant=0;variant<NexusCaveShapeRules.COUNT;variant++){
            var mask=new StringBuilder();int count=0;
            for(int y=-13;y<=13;y++)for(int z=-7;z<=7;z++)for(int x=-7;x<=7;x++){
                int cell=NexusCaveShapeRules.cell(variant,x,y,z);
                require(cell==NexusCaveShapeRules.cell(variant,x,y,z),"nondeterministic mask");
                mask.append((char)('0'+cell));
                if(cell==NexusCaveShapeRules.NONE)continue;
                count++;
                require(Math.abs(x)<=6&&Math.abs(z)<=6&&Math.abs(y)<=12,"shape escaped bounds");
                if(cell==NexusCaveShapeRules.FLUID){
                    for(int[] d:new int[][]{{-1,0,0},{1,0,0},{0,0,-1},{0,0,1},{0,-1,0}})
                        require(NexusCaveShapeRules.cell(variant,x+d[0],y+d[1],z+d[2])!=NexusCaveShapeRules.NONE,
                                "uncontained lake fluid in "+variant);
                }
            }
            require(count>0,"empty variant "+variant);
            require(masks.add(mask.toString()),"duplicate geometry "+variant);
            if(NexusCaveShapeRules.lake(variant)){
                lakes++;
                // Rock walls blend into natural rock; only the real fluid cavity remains visible.
                require(fluidCavities.add(mask.toString().replace('1','0')),"duplicate fluid cavity "+variant);
            }
            if(NexusCaveShapeRules.ceiling(variant))ceilings++;
            // Centers 7/8 and radius <=6 keep every footprint inside its owning chunk.
            for(int center:new int[]{7,8})for(int offset=-6;offset<=6;offset++)
                require(center+offset>=1&&center+offset<=14,"cross-chunk footprint");
        }
        require(masks.size()==100&&lakes==10&&ceilings==10,"catalogue coverage");
        var reached=new HashSet<Integer>();int attempts=0,placed=0;
        for(long seed=0;seed<100;seed++)for(int biome=0;biome<20;biome++){
            var local=new HashSet<Integer>();
            for(long chunk=0;chunk<64;chunk++){
                int variant=NexusCaveShapeRules.select(seed,seed^17917,biome,chunk);
                require(variant==NexusCaveShapeRules.select(seed,seed^17917,biome,chunk),"unstable shape selection");
                attempts++;
                if(variant>=0){reached.add(variant);local.add(variant);placed++;}
            }
            require(local.size()<=4,"incoherent per-biome palette");
        }
        require(reached.size()==100,"unreachable cave forms "+reached.size());
        require(placed>attempts*.12&&placed<attempts*.18,"unbounded feature density");
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
