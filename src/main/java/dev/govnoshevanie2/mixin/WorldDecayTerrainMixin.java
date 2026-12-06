package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.llamalad7.mixinextras.sugar.Local;
import dev.govnoshevanie2.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

public final class WorldDecayTerrainMixin {
    @Mixin(NoiseChunk.class)
    public static abstract class ChunkContext implements WorldDecayTerrain {
        @Shadow @Final @Mutable private Aquifer aquifer;
        @Unique private WorldDecay.Context gv2$context;
        public WorldDecay.Context gv2$decayContext(){return gv2$context;}
        public void gv2$decayContext(WorldDecay.Context context){if(gv2$context!=null)throw new IllegalStateException("Noise context already initialized");gv2$context=context;}
        @Inject(method="<init>",at=@At("TAIL"))
        private void gv2$fluids(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci){
            var context=WorldDecayGeneration.AQUIFER.isBound()?WorldDecayGeneration.AQUIFER.get():null;
            if(context==null || !context.enabled())return;
            aquifer=WorldDecayGeneration.aquifer(aquifer,context);
        }
    }
    @Mixin(StructureManager.class)
    public interface StructureLevel { @Accessor("level") LevelAccessor gv2$level(); }

    @Mixin(NoiseBasedChunkGenerator.class)
    public static abstract class Generator {
        @WrapOperation(method="createNoiseChunk",at=@At(value="NEW",target="Lnet/minecraft/world/level/levelgen/NoiseChunk;"))
        private NoiseChunk gv2$context(RandomState random,Beardifier beardifier,NoiseGeneratorSettings settings,Aquifer.FluidPicker fluids,Blender blender,net.minecraft.world.level.levelgen.densityfunction.DensityVolume volume,Operation<NoiseChunk> original,@Local(argsOnly=true) StructureManager structures){
            var context=WorldDecay.context(((StructureLevel)structures).gv2$level());
            var noise=ScopedValue.where(WorldDecayGeneration.AQUIFER,context).call(()->original.call(random,beardifier,settings,fluids,blender,volume));
            ((WorldDecayTerrain)noise).gv2$decayContext(context);return noise;
        }

        @WrapOperation(method={"doFill","iterateNoiseColumn"},at=@At(value="INVOKE",target="Lnet/minecraft/world/level/levelgen/Aquifer;computeSubstance(IIID)Lnet/minecraft/world/level/block/state/BlockState;"))
        private BlockState gv2$density(Aquifer aquifer,int x,int y,int z,double density,Operation<BlockState> original,@Local NoiseChunk noise){
            var context=((WorldDecayTerrain)noise).gv2$decayContext();
            if(context==null || !context.enabled())return original.call(aquifer,x,y,z,density);
            double altered=WorldDecayRules.terrainDensity(context.seed(),x,y,z,context.distance(x,z),context.minY(),context.maxY(),context.seaLevel(),density);
            var state=original.call(aquifer,x,y,z,altered);
            return state==null?null:WorldDecay.replaceWater(context,x,z,state);
        }

        @WrapOperation(method="iterateNoiseColumn",at=@At(value="NEW",target="Lnet/minecraft/world/level/levelgen/NoiseChunk;"))
        private NoiseChunk gv2$column(RandomState random,Beardifier beardifier,NoiseGeneratorSettings settings,Aquifer.FluidPicker fluids,Blender blender,net.minecraft.world.level.levelgen.densityfunction.DensityVolume volume,Operation<NoiseChunk> original,@Local(argsOnly=true) LevelHeightAccessor height){
            if(!(height instanceof LevelAccessor access))return original.call(random,beardifier,settings,fluids,blender,volume);
            var context=WorldDecay.context(access);
            NoiseChunk noise=ScopedValue.where(WorldDecayGeneration.AQUIFER,context).call(()->original.call(random,beardifier,settings,fluids,blender,volume));
            ((WorldDecayTerrain)noise).gv2$decayContext(context);
            return noise;
        }
    }
}
