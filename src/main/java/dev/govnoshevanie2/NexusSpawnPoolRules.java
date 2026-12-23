package dev.govnoshevanie2;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.SplittableRandom;

/** Registry-independent world tickets and biome subsets. Duplicate types retain distinct variant seeds. */
public final class NexusSpawnPoolRules {
    public record Entry(String id,long variantSeed) {}
    private NexusSpawnPoolRules() {}

    public static List<Entry> world(long seed,List<String> candidates,boolean secondSpecial){
        var catalog=candidates.stream().filter(id->!id.equals("gv2:corpse")&&!id.equals("gv2:player_corpse")
                &&(secondSpecial||!id.equals("gv2:nexus_special_2"))).distinct().sorted().toList();
        if(catalog.isEmpty())return List.of();
        var random=new SplittableRandom(seed^0x504f4f4c574f524cL);
        var entries=new ArrayList<Entry>();
        if(random.nextInt(20)==0){
            // A rare complete catalogue retains every eligible type once.
            for(var id:catalog)entries.add(new Entry(id,random.nextLong()));
        }else{
            int size=random.nextInt(20,51);
            for(var id:List.of("gv2:nexus_special_1","gv2:nexus_special_2"))
                if(catalog.contains(id))entries.add(new Entry(id,random.nextLong()));
            while(entries.size()<size)entries.add(new Entry(catalog.get(random.nextInt(catalog.size())),random.nextLong()));
        }
        return List.copyOf(entries);
    }

    /** Select entries, never deduplicate their type IDs: equal types may be different cohorts. */
    public static List<Entry> biome(long seed,int biome,List<Entry> world){
        if(world.isEmpty())return List.of();
        var random=new SplittableRandom(seed^0x504f4f4c42494f4dL^((long)biome*0x9e3779b97f4a7c15L));
        int upper=Math.min(12,world.size()),lower=Math.min(3,upper);
        int count=random.nextInt(10)==0?world.size():random.nextInt(lower,upper+1);
        var indexes=new ArrayList<Integer>();for(int i=0;i<world.size();i++)indexes.add(i);
        for(int i=0;i<count;i++){
            int other=i+random.nextInt(indexes.size()-i);
            int at=indexes.get(i);indexes.set(i,indexes.get(other));indexes.set(other,at);
        }
        var selected=new ArrayList<>(indexes.subList(0,count));selected.sort(Comparator.naturalOrder());
        var entries=new ArrayList<Entry>();for(int index:selected)entries.add(world.get(index));
        return List.copyOf(entries);
    }
}
