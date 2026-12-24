package dev.govnoshevanie2;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/** Creation-time source selection. Independent streams keep terrain and loot unchanged. */
final class NexusSourceSelection {
    private NexusSourceSelection() {}
    static <T> List<T> sample(List<T> sorted,long seed,int maximum) {
        if(maximum<0)throw new IllegalArgumentException("Negative source pool size");
        var choices=new ArrayList<>(sorted);
        var random=new SplittableRandom(seed);
        int count=Math.min(maximum,choices.size());
        for(int i=0;i<count;i++) {
            int other=random.nextInt(i,choices.size());
            T value=choices.get(i);choices.set(i,choices.get(other));choices.set(other,value);
        }
        return List.copyOf(choices.subList(0,count));
    }
    static boolean legacyGeometry(long seed) {
        return Math.floorMod(NexusTerrainRules.mix(seed^0x4c45474143595352L),20)==0;
    }
    static boolean biomeFeature(long seed,int biome,int feature,int total) {
        // Every biome gets a rotating anchor; additional choices vary independently.
        return total>0&&(feature==Math.floorMod(biome,total)
                ||Math.floorMod(NexusTerrainRules.mix(seed^biome*0x9e3779b97f4a7c15L^feature),4)==0);
    }
}
