package dev.govnoshevanie2;

public final class NexusCaveDecorationRulesTest {
    public static void run(){
        int enabledWorlds=0,placements=0;int poolSize=257;
        var pairs=new java.util.HashSet<Long>();
        var bySlot=new java.util.EnumMap<NexusCaveDecorationRules.MaterialSlot,java.util.Set<Integer>>(
                NexusCaveDecorationRules.MaterialSlot.class);
        for(var slot:NexusCaveDecorationRules.MaterialSlot.values())bySlot.put(slot,new java.util.HashSet<>());
        boolean equalPair=false;
        for(long seed=0;seed<1000;seed++){
            boolean enabled=false,omitted=false;
            for(int biome=0;biome<100;biome++){
                if(NexusCaveDecorationRules.columnsEnabled(seed,seed^71263,biome))enabled=true;else omitted=true;
                for(var slot:NexusCaveDecorationRules.MaterialSlot.values()){
                    int material=NexusCaveDecorationRules.materialIndex(seed,seed^71263,biome,slot,poolSize);
                    require(material==NexusCaveDecorationRules.materialIndex(seed,seed^71263,biome,slot,poolSize),"unstable material");
                    require(material>=0&&material<poolSize,"invalid material index");
                    bySlot.get(slot).add(material);
                }
                int base=NexusCaveDecorationRules.materialIndex(seed,seed^71263,biome,NexusCaveDecorationRules.MaterialSlot.COLUMN_BASE,poolSize);
                int cap=NexusCaveDecorationRules.materialIndex(seed,seed^71263,biome,NexusCaveDecorationRules.MaterialSlot.COLUMN_CAP,poolSize);
                pairs.add(base*(long)poolSize+cap);equalPair|=base==cap;
            }
            if(enabled){enabledWorlds++;require(omitted,"every biome has columns");}
            if(NexusCaveDecorationRules.columnInChunk(seed,0))placements++;
        }
        require(enabledWorlds>450&&enabledWorlds<550,"world omission distribution "+enabledWorlds);
        require(placements>160&&placements<240,"column chunk density "+placements);
        for(var entry:bySlot.entrySet())require(entry.getValue().size()==poolSize,"unreachable materials in "+entry.getKey());
        require(pairs.size()>30000,"base/cap tied to preset pairs: "+pairs.size());
        require(equalPair,"equal materials must remain allowed");
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
