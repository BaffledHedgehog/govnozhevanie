package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.govnoshevanie2.ElectricLamps;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.FleeSunGoal;
import net.minecraft.world.entity.ai.goal.RestrictSunGoal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Local Sun-block exposure extends native burning, sensors and sun avoidance without changing global daylight. */
public final class SunBlockBehaviorMixin {
    private SunBlockBehaviorMixin() {}

    @Mixin(Mob.class)
    abstract static class Burn {
        @ModifyExpressionValue(method = "isSunBurnTick", at = @At(value = "INVOKE",
                target = "Lnet/minecraft/world/attribute/EnvironmentAttributeSystem;getValue(Lnet/minecraft/world/attribute/EnvironmentAttribute;Lnet/minecraft/world/phys/Vec3;)Ljava/lang/Object;"))
        private Object gv2$sunBlockPermitsNativeSunBurn(Object monstersBurn) {
            if (Boolean.TRUE.equals(monstersBurn)) return monstersBurn;
            Mob mob = (Mob)(Object)this;
            BlockPos eye = BlockPos.containing(mob.getX(), mob.getEyeY(), mob.getZ());
            return ElectricLamps.directSunlight(mob.level(), eye);
        }

        @ModifyExpressionValue(method = "isSunBurnTick", at = @At(value = "INVOKE",
                target = "Lnet/minecraft/world/level/Level;canSeeSky(Lnet/minecraft/core/BlockPos;)Z"))
        private boolean gv2$sunBlockReachesWithoutSky(boolean nativeSky) {
            if (nativeSky) return true;
            Mob mob = (Mob)(Object)this;
            BlockPos eye = BlockPos.containing(mob.getX(), mob.getEyeY(), mob.getZ());
            return ElectricLamps.directSunlight(mob.level(), eye);
        }
    }

    @Mixin(DaylightDetectorBlock.class)
    abstract static class Sensor {
        @ModifyExpressionValue(method = "updateSignalStrength", at = @At(value = "INVOKE",
                target = "Lnet/minecraft/world/level/Level;getEffectiveSkyBrightness(Lnet/minecraft/core/BlockPos;)I"))
        private static int gv2$sunBlockDaylight(int nativeBrightness,
                @Local(argsOnly = true) Level level, @Local(argsOnly = true) BlockPos pos) {
            return Math.max(nativeBrightness, ElectricLamps.localSunlight(level, pos));
        }

        @ModifyExpressionValue(method = "updateSignalStrength", at = @At(value = "INVOKE",
                target = "Lnet/minecraft/util/Mth;clamp(III)I"))
        private static int gv2$sunBlockSensorSignal(int nativeSignal,
                @Local(argsOnly = true) BlockState state,
                @Local(argsOnly = true) Level level,
                @Local(argsOnly = true) BlockPos pos) {
            int solar = ElectricLamps.localSunlight(level, pos);
            if (solar == 0) return nativeSignal;
            return state.getValue(BlockStateProperties.INVERTED)
                    ? Math.min(nativeSignal, 15 - solar) : Math.max(nativeSignal, solar);
        }
    }

    @Mixin(RestrictSunGoal.class)
    abstract static class RestrictSun {
        @Shadow @Final private PathfinderMob mob;

        @ModifyExpressionValue(method = "canUse", at = @At(value = "INVOKE",
                target = "Lnet/minecraft/world/level/Level;isBrightOutside()Z"))
        private boolean gv2$sunBlockStartsAvoidance(boolean bright) {
            return bright || ElectricLamps.directSunlight(mob.level(), mob.blockPosition());
        }
    }

    @Mixin(FleeSunGoal.class)
    abstract static class FleeSun {
        @Shadow @Final protected PathfinderMob mob;

        @ModifyExpressionValue(method = "canUse", at = @At(value = "INVOKE",
                target = "Lnet/minecraft/world/level/Level;isBrightOutside()Z"))
        private boolean gv2$sunBlockStartsFleeing(boolean bright) {
            return bright || ElectricLamps.directSunlight(mob.level(), mob.blockPosition());
        }

        @ModifyExpressionValue(method = "canUse", at = @At(value = "INVOKE",
                target = "Lnet/minecraft/world/level/Level;canSeeSky(Lnet/minecraft/core/BlockPos;)Z"))
        private boolean gv2$sunBlockPermitsFleeingWithoutSky(boolean nativeSky) {
            return nativeSky || ElectricLamps.directSunlight(mob.level(), mob.blockPosition());
        }
    }
}
