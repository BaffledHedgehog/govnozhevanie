package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;

/** Immutable lexical scopes follow native generation calls and never escape their worker thread. */
public final class WorldDecayGeneration {
    public static final ScopedValue<Boolean> TNT_VEIN=ScopedValue.newInstance();
    public static final ScopedValue<WorldDecay.Context> CARVING=ScopedValue.newInstance();
    public static final ScopedValue<WorldDecay.Context> MATERIALS=ScopedValue.newInstance();
    public static final ScopedValue<WorldDecay.Context> AQUIFER=ScopedValue.newInstance();
    private WorldDecayGeneration() {}
    public static net.minecraft.world.level.levelgen.Aquifer aquifer(net.minecraft.world.level.levelgen.Aquifer delegate,WorldDecay.Context context){
        return new net.minecraft.world.level.levelgen.Aquifer(){
            public net.minecraft.world.level.block.state.BlockState computeSubstance(int x,int y,int z,double density){
                if(density<=0 && WorldDecayRules.islandBlend(context.distance(x,z),y,context.seaLevel())>=1)return net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
                var state=delegate.computeSubstance(x,y,z,density);
                return state==null?null:WorldDecay.replaceWater(context,x,z,state);
            }
            public boolean shouldScheduleFluidUpdate(){return delegate.shouldScheduleFluidUpdate();}
        };
    }
    public static boolean tnt(WorldGenLevel level,BlockPos origin,RandomSource random){
        var context=WorldDecay.context(level.getLevel());
        double chance=context.enabled()?WorldDecayRules.tntVeinProbability(context.distance(origin.getX(),origin.getZ())):0;
        return chance>0 && random.nextDouble()<chance;
    }
    public static boolean isTnt(){return TNT_VEIN.isBound() && TNT_VEIN.get();}
}
