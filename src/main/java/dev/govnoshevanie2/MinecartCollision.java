package dev.govnoshevanie2;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.phys.Vec3;

/** Server-side damage for high-speed minecart impacts, called only from native cart contact. */
public final class MinecartCollision {
    public static final ResourceKey<DamageType> DAMAGE_TYPE = ResourceKey.create(Registries.DAMAGE_TYPE,
            Identifier.fromNamespaceAndPath("govnoshevanie2", "minecart_collision"));
    private static final double MIN_SPEED = 1.0; // 20 blocks per second at 20 ticks per second.
    private static final double SPEED_PER_DAMAGE = 0.5;
    private static final double KNOCKBACK_UP_ANGLE = Math.PI / 6.0;

    private MinecartCollision() {}

    /** Returns 0 below 20 b/s, then adds one damage per complete additional 10 b/s. */
    public static float damage(double speedBlocksPerTick) {
        if (!Double.isFinite(speedBlocksPerTick) || speedBlocksPerTick < MIN_SPEED) return 0.0F;
        return 1.0F + (float) Math.floor((speedBlocksPerTick - MIN_SPEED) / SPEED_PER_DAMAGE);
    }

    /** Impulse with the cart's horizontal heading, raised 30 degrees, retaining speed norm. */
    public static Vec3 knockback(Vec3 cartVelocity) {
        double speed = cartVelocity.length();
        double horizontal = cartVelocity.horizontalDistance();
        if (!Double.isFinite(speed) || !Double.isFinite(horizontal) || speed == 0.0 || horizontal == 0.0) return Vec3.ZERO;
        double cos = Math.cos(KNOCKBACK_UP_ANGLE);
        double sin = Math.sin(KNOCKBACK_UP_ANGLE);
        return new Vec3(cartVelocity.x / horizontal * speed * cos, speed * sin,
                cartVelocity.z / horizontal * speed * cos);
    }

    public static boolean validTarget(AbstractMinecart cart, Entity target) {
        return target instanceof LivingEntity living
                && !cart.noPhysics
                && !target.noPhysics
                && target.isPushable()
                && !(living instanceof ArmorStand)
                && !(living instanceof Mannequin)
                && !PlayerCorpses.isCorpse(target)
                && !target.isRemoved()
                && target.isAlive()
                && !target.isSpectator()
                && !target.isPassengerOfSameVehicle(cart);
    }

    /** Applies damage and replaces native push only after an accepted hit. */
    public static boolean onContact(AbstractMinecart cart, Entity target, Vec3 impactVelocity) {
        if (!(cart.level() instanceof ServerLevel level) || !validTarget(cart, target)) return false;
        float amount = damage(impactVelocity.length());
        if (amount <= 0.0F) return false;

        Entity rider = cart.getFirstPassenger();
        DamageSource source = new DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE)
                .getOrThrow(DAMAGE_TYPE), cart, rider) {
            @Override public Component getLocalizedDeathMessage(LivingEntity victim) {
                Entity driver = getEntity();
                if (driver == null) return Component.translatable("death.attack.minecart_collision", victim.getDisplayName());
                return Component.translatable(driver instanceof net.minecraft.world.entity.player.Player
                                ? "death.attack.minecart_collision.player" : "death.attack.minecart_collision.entity",
                        victim.getDisplayName(), driver.getDisplayName());
            }
        };
        LivingEntity victim = (LivingEntity) target;
        if (victim.hurtServer(level, source, amount)) {
            Vec3 impulse = knockback(impactVelocity);
            if (impulse.equals(Vec3.ZERO)) {
                // A vertical falling cart has no horizontal velocity heading.
                impulse = knockback(Vec3.directionFromRotation(0, cart.getYRot()).scale(impactVelocity.length()));
            }
            if (!impulse.equals(Vec3.ZERO)) {
                victim.setDeltaMovement(impulse);
                victim.syncVelocity = true;
            }
        }
        // Native living-entity collision transfers momentum back into the cart.
        // A fast impact launches the victim without braking or turning the cart.
        cart.setDeltaMovement(impactVelocity);
        cart.syncVelocity = true;
        return true;
    }
}
