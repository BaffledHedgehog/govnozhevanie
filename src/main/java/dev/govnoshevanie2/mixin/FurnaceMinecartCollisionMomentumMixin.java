package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.FurnaceMinecartThrustAccess;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.entity.vehicle.minecart.MinecartFurnace;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Transfers a fueled furnace cart's collision impulse through a nearby cart train. */
@Mixin(AbstractMinecart.class)
abstract class FurnaceMinecartCollisionMomentumMixin {
    @Inject(method = "pushOtherMinecart(Lnet/minecraft/world/entity/vehicle/minecart/AbstractMinecart;DD)V",
            at = @At("TAIL"))
    private void govnoshevanie2$transferFurnaceMomentum(AbstractMinecart other, double offsetX, double offsetZ,
                                                         CallbackInfo ci) {
        AbstractMinecart cart = (AbstractMinecart) (Object) this;
        MinecartFurnace furnace;
        if (cart instanceof MinecartFurnace furnaceCart) {
            furnace = furnaceCart;
        } else if (other instanceof MinecartFurnace furnaceCart) {
            furnace = furnaceCart;
        } else {
            return;
        }

        if (!AbstractMinecart.useExperimentalMovement(furnace.level())
                || !furnace.isOnRails()
                || furnace.push.horizontalDistanceSqr() <= 1.0E-7) return;

        if (!(furnace instanceof FurnaceMinecartThrustAccess thrustAccess)) return;
        Vec3 plannedMovement = thrustAccess.govnoshevanie2$getPlannedMovement();
        if (plannedMovement.horizontalDistanceSqr() <= 1.0E-7) return;

        Vec3 forward = plannedMovement.normalize();
        double driveSpeed = plannedMovement.dot(forward);
        double targetSpeed = driveSpeed * 0.95;
        if (targetSpeed <= 0.0) return;

        // Entity.move has already clipped the furnace cart against the contacting cart.
        // Retain the movement computed before that clip; solid block clips still run
        // normally on the next native movement step.
        Vec3 engineVelocity = furnace.getDeltaMovement();
        double engineSpeed = engineVelocity.dot(forward);
        if (engineSpeed < driveSpeed) {
            furnace.setDeltaMovement(engineVelocity.add(forward.scale(driveSpeed - engineSpeed)));
        }

        // The small local lookup includes the immediate cart and its next neighbor;
        // ordinary entity movement still resolves every cart against solid blocks.
        for (Entity entity : furnace.level().getEntities(furnace,
                furnace.getBoundingBox().inflate(2.5, 0.0, 2.5),
                candidate -> candidate instanceof AbstractMinecart && candidate != furnace)) {
            AbstractMinecart trainCart = (AbstractMinecart) entity;
            Vec3 fromFurnace = trainCart.position().subtract(furnace.position());
            double ahead = fromFurnace.dot(forward);
            double lateral = Math.abs(fromFurnace.x * forward.z - fromFurnace.z * forward.x);
            if (ahead <= 0.0 || lateral > 0.45) continue;

            Vec3 velocity = trainCart.getDeltaMovement();
            double currentSpeed = velocity.dot(forward);
            if (currentSpeed < targetSpeed) {
                trainCart.setDeltaMovement(velocity.add(forward.scale(targetSpeed - currentSpeed)));
            }
        }
    }
}
