package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.FurnaceMinecartThrustAccess;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.entity.vehicle.minecart.MinecartBehavior;
import net.minecraft.world.entity.vehicle.minecart.MinecartFurnace;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PoweredRailBlock;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Applies powered-rail thrust on ordinary rails and keeps controller speed limits. */
@Mixin(MinecartFurnace.class)
abstract class FurnaceMinecartSpeedMixin implements FurnaceMinecartThrustAccess {
    @Shadow public Vec3 push;

    @org.spongepowered.asm.mixin.Unique private Vec3 govnoshevanie2$plannedMovement = Vec3.ZERO;
    @org.spongepowered.asm.mixin.Unique private int govnoshevanie2$plannedMovementTick = -1;

    @Override
    public Vec3 govnoshevanie2$getPlannedMovement() {
        MinecartFurnace cart = (MinecartFurnace) (Object) this;
        return govnoshevanie2$plannedMovementTick == cart.tickCount
                ? govnoshevanie2$plannedMovement : Vec3.ZERO;
    }

    @Inject(method = "getMaxSpeed(Lnet/minecraft/server/level/ServerLevel;)D", at = @At("HEAD"), cancellable = true)
    private void govnoshevanie2$useControllerSpeedLimit(ServerLevel level, CallbackInfoReturnable<Double> cir) {
        AbstractMinecart cart = (AbstractMinecart) (Object) this;
        MinecartBehavior behavior = cart.getBehavior();
        cir.setReturnValue(behavior.getMaxSpeed(level));
    }

    @Inject(method = "applyNaturalSlowdown(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;",
            at = @At("HEAD"), cancellable = true)
    private void govnoshevanie2$matchPoweredRailAcceleration(Vec3 movement,
                                                              CallbackInfoReturnable<Vec3> cir) {
        AbstractMinecart cart = (AbstractMinecart) (Object) this;
        MinecartBehavior behavior = cart.getBehavior();
        double slowdown = behavior.getSlowdownFactor();
        Vec3 adjusted = movement.multiply(slowdown, 0.0, slowdown);
        BlockPos railPos = cart.getCurrentBlockPosOrRailBelow();
        var railState = cart.level().getBlockState(railPos);
        boolean poweredRail = railState.is(Blocks.POWERED_RAIL)
                && railState.getValue(PoweredRailBlock.POWERED);
        if (!poweredRail && push.horizontalDistanceSqr() <= 1.0E-7) return;
        if (!poweredRail && push.horizontalDistanceSqr() > 1.0E-7) {
            Vec3 alignedPush = push;
            if (movement.horizontalDistanceSqr() > 1.0E-3) {
                alignedPush = push.projectedOn(movement).normalize().scale(push.length());
            }
            adjusted = adjusted.add(alignedPush.normalize().scale(0.06));
        }
        if (cart.isInWater()) adjusted = adjusted.scale(0.95);
        govnoshevanie2$plannedMovement = !poweredRail && push.horizontalDistanceSqr() > 1.0E-7
                ? adjusted : Vec3.ZERO;
        govnoshevanie2$plannedMovementTick = cart.tickCount;
        cir.setReturnValue(adjusted);
    }
}
