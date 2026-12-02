package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.MinecartCollision;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import org.spongepowered.asm.mixin.Mixin;

/** Covers the entity-side collision and the native automatic-pickup contact path. */
@Mixin(Entity.class)
abstract class MinecartEntityContactMixin {
    @WrapMethod(method = "push(Lnet/minecraft/world/entity/Entity;)V")
    private void govnoshevanie2$damageFromMinecartPush(Entity other, Operation<Void> original) {
        Entity self = (Entity) (Object) this;
        AbstractMinecart cart = other instanceof AbstractMinecart minecart ? minecart : null;
        var impactVelocity = cart == null ? null : cart.getDeltaMovement();
        original.call(other);
        if (cart != null && self instanceof LivingEntity) MinecartCollision.onContact(cart, self, impactVelocity);
    }
}
