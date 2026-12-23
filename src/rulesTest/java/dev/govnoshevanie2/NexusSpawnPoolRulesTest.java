package dev.govnoshevanie2;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

public final class NexusSpawnPoolRulesTest {
    public static void run(){
        var catalog=new ArrayList<String>();
        for(int i=0;i<160;i++)catalog.add("minecraft:fixture_"+i);
        catalog.add("gv2:nexus_special_1");catalog.add("gv2:nexus_special_2");catalog.add("gv2:corpse");
        var reversed=new ArrayList<>(catalog);Collections.reverse(reversed);
        int broad=0,repeated=0,differentBiomes=0;
        for(long seed=-1000;seed<1000;seed++){
            var pool=NexusSpawnPoolRules.world(seed,catalog,true);
            require(pool.equals(NexusSpawnPoolRules.world(seed,reversed,true)),"registry order changes the world pool");
            require(pool.stream().noneMatch(entry->entry.id().equals("gv2:corpse")),"corpse entered world pool");
            var types=new HashSet<String>();var variants=new HashSet<Long>();
            for(var entry:pool){require(catalog.contains(entry.id()),"foreign world entry");types.add(entry.id());require(variants.add(entry.variantSeed()),"two tickets share their variant seed");}
            if(pool.size()>50){require(types.size()==162,"full-catalogue branch misses a candidate");broad++;}
            else{require(pool.size()>=20&&pool.size()<=50,"ordinary world needs20–50 tickets");if(types.size()<pool.size())repeated++;}
            require(types.contains("gv2:nexus_special_1")&&types.contains("gv2:nexus_special_2"),"available special species lost");
            var first=NexusSpawnPoolRules.biome(seed,0,pool);
            for(int biome=0;biome<12;biome++){
                var selected=NexusSpawnPoolRules.biome(seed,biome,pool);
                require(!selected.isEmpty()&&pool.containsAll(selected),"biome has entries outside its world");
                require(new HashSet<>(selected).size()==selected.size(),"same variant ticket was duplicated inside a biome");
                require(selected.equals(NexusSpawnPoolRules.biome(seed,biome,pool)),"biome pool changed on repeat");
                if(!selected.equals(first))differentBiomes++;
            }
        }
        require(broad>50&&broad<150,"full-catalogue worlds should be possible but uncommon");
        require(repeated>500,"selection with replacement never creates enough distinct same-type tickets");
        require(differentBiomes>15000,"biomes accidentally share one unrestricted world pool");
        var sparse=List.of("minecraft:zombie","gv2:nexus_special_1","gv2:nexus_special_2");
        boolean duplicateSpecial=false;
        for(int seed=0;seed<100;seed++){
            var pool=NexusSpawnPoolRules.world(seed,sparse,false);
            require(pool.stream().noneMatch(entry->entry.id().equals("gv2:nexus_special_2")),"unavailable second special slot selected");
            long count=pool.stream().filter(entry->entry.id().equals("gv2:nexus_special_1")).count();
            duplicateSpecial|=count>1;
        }
        require(duplicateSpecial,"same special species cannot have multiple variant configurations");
        require(NexusSpawnPoolRules.world(0,List.of(),false).isEmpty(),"empty catalogue must remain empty");
        System.out.println("NexusSpawnPoolRulesTest PASS:20–50 replacement tickets, rare fullcatalogue, unique cohort seeds, deterministic per-biome subsets, repeated special variants");
    }
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
