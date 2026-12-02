package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.MinecartCollision;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;

/** Hooks the shared native collision response used by old and new minecart behaviors. */
@Mixin(AbstractMinecart.class)
abstract class MinecartCollisionMixin {
    @WrapMethod(method = "push(Lnet/minecraft/world/entity/Entity;)V")
    private void govnoshevanie2$damageLivingOnHighSpeedImpact(Entity entity, Operation<Void> original) {
        AbstractMinecart cart = (AbstractMinecart) (Object) this;
        Vec3 impactVelocity = cart.getDeltaMovement();
        original.call(entity);
        MinecartCollision.onContact(cart, entity, impactVelocity);
    }
}
