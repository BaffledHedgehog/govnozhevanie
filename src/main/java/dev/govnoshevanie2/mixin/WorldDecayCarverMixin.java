package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.govnoshevanie2.*;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.*;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.carver.WorldCarver;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.material.MaterialRuleContext;
import net.minecraft.world.level.levelgen.material.rule.OreVeinRule;
import net.minecraft.world.level.levelgen.material.rule.RuleEvaluator;

public final class WorldDecayCarverMixin {
    @Mixin(NoiseBasedChunkGenerator.class)
    public static abstract class Generator {
        @WrapMethod(method="buildSurface")
        private void gv2$surface(ChunkAccess chunk,NoiseChunk noise,RandomState random,BiomeManager biomes,java.util.Set<net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome>> possible,MaterialRule rule,Operation<Void> original){
            var context=((WorldDecayTerrain)noise).gv2$decayContext();
            if(context==null){original.call(chunk,noise,random,biomes,possible,rule);return;}
            ScopedValue.where(WorldDecayGeneration.MATERIALS,context).run(()->original.call(chunk,noise,random,biomes,possible,rule));
        }
        @WrapMethod(method="generateCarvers")
        private void gv2$carvers(ChunkAccess chunk,Blender blender,NoiseChunk noise,RandomState random,BiomeManager biomes,WorldGenRegion region,MaterialRule rule,Operation<Void> original){
            ScopedValue.where(WorldDecayGeneration.CARVING,WorldDecay.context(region)).run(()->original.call(chunk,blender,noise,random,biomes,region,rule));
        }
    }
    @Mixin(OreVeinRule.class)
    public static abstract class LargeVeins {
        @Inject(method="compile",at=@At("RETURN"),cancellable=true)
        private void gv2$veins(MaterialRuleContext material,CallbackInfoReturnable<RuleEvaluator> ci){
            var context=WorldDecayGeneration.MATERIALS.isBound()?WorldDecayGeneration.MATERIALS.get():null;
            if(context==null || !context.enabled())return;
            var original=ci.getReturnValue();var rule=(OreVeinRule)(Object)this;
            ci.setReturnValue((x,y,z)->{
                var state=original.tryApply(x,y,z);
                if(state==null || state!=rule.oreBlock() && state!=rule.rawOreBlock())return state;
                double chance=WorldDecayRules.tntVeinProbability(context.distance(x,z));
                // Large noise veins have no discrete feature ID: use a stable geological cell roll.
                long hash=WorldDecayRules.mix(context.seed() ^ Math.floorDiv(x,512)*0x632be59bd9b4e019L
                        ^ Math.floorDiv(y,128)*0x9e3779b97f4a7c15L ^ Math.floorDiv(z,512)*0xc6bc279692b5cc83L);
                return (hash>>>11)*0x1.0p-53<chance?Blocks.TNT.defaultBlockState():state;
            });
        }
    }
    @Mixin(net.minecraft.world.level.levelgen.material.rule.BlockRule.class)
    public static abstract class Bedrock {
        @Inject(method="compile",at=@At("RETURN"),cancellable=true)
        private void gv2$bedrock(MaterialRuleContext material,CallbackInfoReturnable<RuleEvaluator> ci){
            var context=WorldDecayGeneration.MATERIALS.isBound()?WorldDecayGeneration.MATERIALS.get():null;
            if(context==null || !context.enabled() || !((net.minecraft.world.level.levelgen.material.rule.BlockRule)(Object)this).resultState().is(Blocks.BEDROCK))return;
            var original=ci.getReturnValue();
            ci.setReturnValue((x,y,z)->WorldDecayRules.removeBedrock(context.distance(x,z))?Blocks.AIR.defaultBlockState():original.tryApply(x,y,z));
        }
    }
    @Mixin(WorldCarver.class)
    public interface Ellipsoid {
        @WrapMethod(method="carveEllipsoid")
        private static void gv2$radius(ChunkPos target,double x,double y,double z,double horizontal,double vertical,CarverOutput output,WorldCarver.CarveSkipChecker skip,Operation<Void> original){
            var context=WorldDecayGeneration.CARVING.isBound()?WorldDecayGeneration.CARVING.get():null;
            double gain=context!=null && context.enabled()?WorldDecayRules.carverScale(context.distance(x,z)):1;
            original.call(target,x,y,z,horizontal*gain,vertical*gain,output,skip);
        }
    }
}
