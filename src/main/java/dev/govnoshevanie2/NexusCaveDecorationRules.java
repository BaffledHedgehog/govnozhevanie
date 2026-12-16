package dev.govnoshevanie2;

/** Immutable local decoration choices, independent of chunk visitation and feature draw order. */
final class NexusCaveDecorationRules {
    private NexusCaveDecorationRules(){}
    enum MaterialSlot { COLUMN_BASE,COLUMN_CAP,PATCH_BASE,PATCH_ACCENT,BASIN,RUIN_BASE,RUIN_PILLAR }

    /** Some worlds and some biomes have no columns at all. */
    static boolean columnsEnabled(long worldSeed,long caveSeed,int biome) {
        if((NexusTerrainRules.mix(worldSeed^0x434f4c574f524c44L)&1)==0)return false;
        long local=NexusTerrainRules.mix(worldSeed^caveSeed^biome*0x9e3779b97f4a7c15L);
        return (local&1)!=0;
    }

    /** Each logical slot draws independently; no fixed pairs and no per-block material noise. */
    static int materialIndex(long worldSeed,long caveSeed,int biome,MaterialSlot slot,int count) {
        if(count<=0)throw new IllegalArgumentException("Empty feature palette");
        long seed=worldSeed^NexusTerrainRules.mix(caveSeed+0x464541544d41544cL)
                ^NexusTerrainRules.mix(biome*0x9e3779b97f4a7c15L)
                ^NexusTerrainRules.mix((slot.ordinal()+1)*0x632be59bd9b4e019L);
        return (int)Math.floorMod(NexusTerrainRules.mix(seed),count);
    }

    static boolean columnInChunk(long caveSeed,long chunk) {
        return Math.floorMod(NexusTerrainRules.mix(caveSeed^chunk^0x434f4c4348554e4bL),5)==0;
    }
}
