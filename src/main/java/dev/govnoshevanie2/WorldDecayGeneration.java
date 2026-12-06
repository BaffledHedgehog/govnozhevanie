package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;

/** Immutable lexical scopes follow native generation calls and never escape their worker thread. */
public final class WorldDecayGeneration {
    public static final ScopedValue<Boolean> TNT_VEIN=ScopedValue.newInstance();
    public static final ScopedValue<WorldDecay.Context> CARVING=ScopedValue.newInstance();
    public static final ScopedValue<WorldDecay.Context> MATERIALS=ScopedValue.newInstance();
    private WorldDecayGeneration() {}
    public static boolean tnt(WorldGenLevel level,BlockPos origin,RandomSource random){
        var context=WorldDecay.context(level.getLevel());
        double chance=context.enabled()?WorldDecayRules.tntVeinProbability(context.distance(origin.getX(),origin.getZ())):0;
        return chance>0 && random.nextDouble()<chance;
    }
    public static boolean isTnt(){return TNT_VEIN.isBound() && TNT_VEIN.get();}
}
