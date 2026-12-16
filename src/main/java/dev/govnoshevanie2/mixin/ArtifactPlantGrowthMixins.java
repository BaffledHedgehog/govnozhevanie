package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.govnoshevanie2.ArtifactPlantGrowth;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Adds growth only at native plant random-tick growth gates. */
public final class ArtifactPlantGrowthMixins {
    private ArtifactPlantGrowthMixins() {}

    @Mixin(StemBlock.class)
    public static abstract class Stem {
        @WrapOperation(method="randomTick",at=@At(value="INVOKE",target="Lnet/minecraft/util/RandomSource;nextInt(I)I",ordinal=0))
        private int gv2$growth(RandomSource random,int bound,Operation<Integer> original,
                @Local(argsOnly=true) ServerLevel level,@Local(argsOnly=true) BlockPos pos) {
            return ArtifactPlantGrowth.extraIntSuccess(original.call(random,bound),bound,level,pos,random);
        }
    }

    @Mixin(CocoaBlock.class)
    public static abstract class Cocoa {
        @WrapOperation(method="randomTick",at=@At(value="INVOKE",target="Lnet/minecraft/util/RandomSource;nextInt(I)I",ordinal=0))
        private int gv2$growth(RandomSource random,int bound,Operation<Integer> original,
                @Local(argsOnly=true) ServerLevel level,@Local(argsOnly=true) BlockPos pos) {
            return ArtifactPlantGrowth.extraIntSuccess(original.call(random,bound),bound,level,pos,random);
        }
    }

    @Mixin(NetherWartBlock.class)
    public static abstract class NetherWart {
        @WrapOperation(method="randomTick",at=@At(value="INVOKE",target="Lnet/minecraft/util/RandomSource;nextInt(I)I",ordinal=0))
        private int gv2$growth(RandomSource random,int bound,Operation<Integer> original,
                @Local(argsOnly=true) ServerLevel level,@Local(argsOnly=true) BlockPos pos) {
            return ArtifactPlantGrowth.extraIntSuccess(original.call(random,bound),bound,level,pos,random);
        }
    }

    @Mixin(SweetBerryBushBlock.class)
    public static abstract class SweetBerryBush {
        @WrapOperation(method="randomTick",at=@At(value="INVOKE",target="Lnet/minecraft/util/RandomSource;nextInt(I)I",ordinal=0))
        private int gv2$growth(RandomSource random,int bound,Operation<Integer> original,
                @Local(argsOnly=true) ServerLevel level,@Local(argsOnly=true) BlockPos pos) {
            return ArtifactPlantGrowth.extraIntSuccess(original.call(random,bound),bound,level,pos,random);
        }
    }

    @Mixin(SaplingBlock.class)
    public static abstract class Sapling {
        @WrapOperation(method="randomTick",at=@At(value="INVOKE",target="Lnet/minecraft/util/RandomSource;nextInt(I)I",ordinal=0))
        private int gv2$growth(RandomSource random,int bound,Operation<Integer> original,
                @Local(argsOnly=true) ServerLevel level,@Local(argsOnly=true) BlockPos pos) {
            return ArtifactPlantGrowth.extraIntSuccess(original.call(random,bound),bound,level,pos,random);
        }
    }

    @Mixin(BambooStalkBlock.class)
    public static abstract class Bamboo {
        @WrapOperation(method="randomTick",at=@At(value="INVOKE",target="Lnet/minecraft/util/RandomSource;nextInt(I)I",ordinal=0))
        private int gv2$growth(RandomSource random,int bound,Operation<Integer> original,
                @Local(argsOnly=true) ServerLevel level,@Local(argsOnly=true) BlockPos pos) {
            return ArtifactPlantGrowth.extraIntSuccess(original.call(random,bound),bound,level,pos,random);
        }
    }

    @Mixin(MushroomBlock.class)
    public static abstract class Mushroom {
        @WrapOperation(method="randomTick",at=@At(value="INVOKE",target="Lnet/minecraft/util/RandomSource;nextInt(I)I",ordinal=0))
        private int gv2$growth(RandomSource random,int bound,Operation<Integer> original,
                @Local(argsOnly=true) ServerLevel level,@Local(argsOnly=true) BlockPos pos) {
            return ArtifactPlantGrowth.extraIntSuccess(original.call(random,bound),bound,level,pos,random);
        }
    }

    @Mixin(GrowingPlantHeadBlock.class)
    public static abstract class GrowingPlantHead {
        @WrapOperation(method="randomTick",at=@At(value="INVOKE",target="Lnet/minecraft/util/RandomSource;nextDouble()D",ordinal=0))
        private double gv2$growth(RandomSource random,Operation<Double> original,
                @Local(argsOnly=true) ServerLevel level,@Local(argsOnly=true) BlockPos pos) {
            return ArtifactPlantGrowth.scaleGrowthRoll(original.call(random),level,pos);
        }
    }

    @Mixin(CactusBlock.class)
    public static abstract class Cactus {
        @WrapOperation(method="randomTick",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/block/state/BlockState;getValue(Lnet/minecraft/world/level/block/state/properties/Property;)Ljava/lang/Comparable;",ordinal=0))
        private Comparable<?> gv2$growthAge(BlockState state,Property<?> property,Operation<Comparable<?>> original,
                @Local(argsOnly=true) ServerLevel level,@Local(argsOnly=true) BlockPos pos,
                @Local(argsOnly=true) RandomSource random) {
            int age=(Integer)original.call(state,property);
            return ArtifactPlantGrowth.advanceAge(age,15,level,pos,random);
        }
    }

    @Mixin(SugarCaneBlock.class)
    public static abstract class SugarCane {
        @WrapOperation(method="randomTick",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/block/state/BlockState;getValue(Lnet/minecraft/world/level/block/state/properties/Property;)Ljava/lang/Comparable;",ordinal=0))
        private Comparable<?> gv2$growthAge(BlockState state,Property<?> property,Operation<Comparable<?>> original,
                @Local(argsOnly=true) ServerLevel level,@Local(argsOnly=true) BlockPos pos,
                @Local(argsOnly=true) RandomSource random) {
            int age=(Integer)original.call(state,property);
            return ArtifactPlantGrowth.advanceAge(age,15,level,pos,random);
        }
    }
}
