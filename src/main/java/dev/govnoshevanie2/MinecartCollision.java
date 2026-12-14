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
    private static final double MIN_SPEED = 0.5; // 10 blocks per second at 20 ticks per second.
    private static final double KNOCKBACK_UP_ANGLE = Math.PI / 6.0;

    private MinecartCollision() {}

    /** One damage at 0.5 blocks/tick, growing with the square of speed. */
    public static float damage(double speedBlocksPerTick) {
        if (!Double.isFinite(speedBlocksPerTick) || speedBlocksPerTick < MIN_SPEED) return 0.0F;
        return (float) Math.min(Float.MAX_VALUE, 4.0 * speedBlocksPerTick * speedBlocksPerTick);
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
                // Pushability also depends on ticking/ladder state. Neither
                // makes a living body immune to a moving cart's impact.
                && !(living instanceof ArmorStand)
                && !(living instanceof Mannequin)
                && !PlayerCorpses.isCorpse(target)
                && !target.isRemoved()
                && target.isAlive()
                && !target.isSpectator()
                && !target.isPassengerOfSameVehicle(cart);
    }

    public static Vec3 impactVelocity(AbstractMinecart cart) {
        return cart instanceof MinecartImpactAccess access ? access.gv2$impactVelocity() : cart.getDeltaMovement();
    }

    /** Occupied and storage carts also need contacts when native pickup is skipped. */
    public static void nearbyContacts(AbstractMinecart cart) {
        if (!(cart.level() instanceof ServerLevel level)) return;
        Vec3 velocity = impactVelocity(cart);
        if (damage(velocity.length()) == 0) return;
        for (var target : level.getEntities(cart, cart.getBoundingBox().inflate(.2, 0, .2),
                entity -> validTarget(cart, entity))) onContact(cart, target, velocity);
    }

    /** A rear cart supplies its forward velocity without losing its own. */
    public static boolean transferMomentum(AbstractMinecart cart, AbstractMinecart other) {
        if (!(cart.level() instanceof ServerLevel) || cart.noPhysics || other.noPhysics) return false;
        Vec3 offset = other.position().subtract(cart.position()).multiply(1,0,1);
        if (offset.lengthSqr() < 1.0E-8) return false;
        Vec3 axis = offset.normalize(), a = impactVelocity(cart), b = impactVelocity(other);
        double alongA = a.dot(axis), alongB = b.dot(axis), epsilon = 1.0E-5;
        if (alongA > epsilon && alongB >= -epsilon && alongA >= a.horizontalDistance() * .8) {
            if (alongA > alongB + epsilon) other.setDeltaMovement(new Vec3(a.x, b.y, a.z));
            cart.setDeltaMovement(a);
        } else if (alongB < -epsilon && alongA <= epsilon && -alongB >= b.horizontalDistance() * .8) {
            if (alongB < alongA - epsilon) cart.setDeltaMovement(new Vec3(b.x, a.y, b.z));
            other.setDeltaMovement(b);
        } else return false;
        cart.syncVelocity = true; other.syncVelocity = true;
        return true;
    }

    /** Applies impact damage and keeps a living contact from braking the cart. */
    public static boolean onContact(AbstractMinecart cart, Entity target, Vec3 impactVelocity) {
        if (!(cart.level() instanceof ServerLevel level) || !validTarget(cart, target)) return false;
        float amount = damage(impactVelocity.length());
        if (amount <= 0.0F) return false;

        if (cart instanceof MinecartImpactAccess access && !access.gv2$firstContact(target)) {
            cart.setDeltaMovement(impactVelocity);
            return true;
        }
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
