package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.MinecartCollision;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.entity.vehicle.minecart.MinecartBehavior;
import net.minecraft.world.entity.vehicle.minecart.NewMinecartBehavior;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Makes new-behavior fast contacts damage instead of auto-mounting the collided mob. */
@Mixin(NewMinecartBehavior.class)
abstract class MinecartNewAutoPickupMixin extends MinecartBehavior {
    protected MinecartNewAutoPickupMixin(AbstractMinecart minecart) { super(minecart); }
    @WrapOperation(method = "pickupEntities(Lnet/minecraft/world/phys/AABB;)Z", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;startRiding(Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean govnoshevanie2$damageInsteadOfAutoPickup(Entity passenger, Entity vehicle,
                                                               Operation<Boolean> original) {
        Vec3 velocity = minecart.getDeltaMovement();
        if (vehicle == minecart && MinecartCollision.onContact(minecart, passenger, velocity)) return false;
        return original.call(passenger, vehicle);
    }
}
