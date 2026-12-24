package dev.govnoshevanie2;

import java.util.*;
import java.util.stream.IntStream;

final class NexusSourceSelectionRulesTest {
    static void run() {
        var catalog=IntStream.range(0,1000).boxed().toList();
        var reached=new HashSet<Integer>();var pools=new HashSet<List<Integer>>();int legacy=0;
        for(long seed=0;seed<10000;seed++) {
            var selection=NexusSourceSelection.sample(catalog,seed,16);
            require(selection.size()==16&&new HashSet<>(selection).size()==16,"source pool size/uniqueness");
            require(selection.equals(NexusSourceSelection.sample(catalog,seed,16)),"source selection changed for same world");
            reached.addAll(selection);pools.add(selection);
            if(NexusSourceSelection.legacyGeometry(seed))legacy++;
            for(int biome=0;biome<100;biome++) {
                int count=0;
                for(int feature=0;feature<48;feature++)if(NexusSourceSelection.biomeFeature(seed,biome,feature,48))count++;
                require(count>0&&count<48,"biome received empty/full feature catalog");
            }
        }
        require(reached.size()==1000&&pools.size()==10000,"catalog entries or world selections unreachable");
        require(legacy>400&&legacy<600,"legacy geometry should enter roughly 5% of new world pools");
        require(catalog.getFirst()==0&&catalog.getLast()==999,"selection modified shared catalog");
        require(NexusSourceSelection.sample(List.of(1,2),1,16).size()==2,"small catalogs unsupported");
        System.out.println("NexusSourceSelectionRulesTest PASS: 10000 seeds, 1000 reachable synthetic catalog entries, 1M biome subsets, legacy pools "+legacy+"/10000");
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
