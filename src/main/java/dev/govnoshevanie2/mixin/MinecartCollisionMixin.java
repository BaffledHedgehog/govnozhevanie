package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.MinecartCollision;
import dev.govnoshevanie2.MinecartImpactAccess;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Hooks the shared native collision response used by old and new minecart behaviors. */
@Mixin(AbstractMinecart.class)
abstract class MinecartCollisionMixin implements MinecartImpactAccess {
    @Unique private Vec3 gv2$movingVelocity;
    @Unique private boolean gv2$ticking;
    @Unique private long gv2$contactTime = Long.MIN_VALUE;
    @Unique private final it.unimi.dsi.fastutil.ints.IntOpenHashSet gv2$contacts = new it.unimi.dsi.fastutil.ints.IntOpenHashSet();

    @Override public boolean gv2$firstContact(Entity target) {
        long time = ((AbstractMinecart)(Object)this).level().getGameTime();
        if (time != gv2$contactTime) { gv2$contacts.clear(); gv2$contactTime = time; }
        return gv2$contacts.add(target.getId());
    }

    @Override public Vec3 gv2$impactVelocity() {
        return gv2$movingVelocity != null ? gv2$movingVelocity : ((AbstractMinecart)(Object)this).getDeltaMovement();
    }

    @WrapMethod(method = "tick")
    private void gv2$keepImpactDuringTick(Operation<Void> original) {
        Vec3 previous = gv2$movingVelocity;
        boolean previousTick = gv2$ticking;
        gv2$movingVelocity = null; gv2$ticking = true;
        try { original.call(); }
        finally { gv2$movingVelocity = previous; gv2$ticking = previousTick; }
    }

    @WrapMethod(method = "move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V")
    private void gv2$rememberImpactVelocity(MoverType type, Vec3 movement, Operation<Void> original) {
        var cart = (AbstractMinecart)(Object)this;
        Vec3 previous = gv2$movingVelocity;
        gv2$movingVelocity = cart.getDeltaMovement();
        if (cart.level() instanceof net.minecraft.server.level.ServerLevel
                && MinecartCollision.damage(gv2$movingVelocity.length()) > 0) {
            // Retain incoming momentum for entity impacts, while solid walls
            // continue to clip it through the native block collision resolver.
            Vec3 blocks = Entity.collideBoundingBox(cart, movement, cart.getBoundingBox(), cart.level(), java.util.List.of());
            gv2$movingVelocity = new Vec3(blocks.x == movement.x ? gv2$movingVelocity.x : 0,
                    blocks.y == movement.y ? gv2$movingVelocity.y : 0,
                    blocks.z == movement.z ? gv2$movingVelocity.z : 0);
        }
        try { original.call(type, movement); }
        finally { if (!gv2$ticking) gv2$movingVelocity = previous; }
    }

    @WrapMethod(method = "push(Lnet/minecraft/world/entity/Entity;)V")
    private void govnoshevanie2$damageLivingOnHighSpeedImpact(Entity entity, Operation<Void> original) {
        AbstractMinecart cart = (AbstractMinecart) (Object) this;
        if (!MinecartCollision.onContact(cart, entity, MinecartCollision.impactVelocity(cart))) original.call(entity);
    }

    @WrapMethod(method = "pushOtherMinecart(Lnet/minecraft/world/entity/vehicle/minecart/AbstractMinecart;DD)V")
    private void gv2$passForwardMomentum(AbstractMinecart other, double offsetX, double offsetZ, Operation<Void> original) {
        if (!MinecartCollision.transferMomentum((AbstractMinecart)(Object)this, other)) original.call(other, offsetX, offsetZ);
    }
}
