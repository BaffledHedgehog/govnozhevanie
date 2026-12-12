package dev.govnoshevanie2;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.phys.Vec3;

/** Escapes combat variants from player controlled transports during their own mob tick. */
public final class MobTransportEscape {
    private MobTransportEscape() {}

    public static void tick(Mob mob) {
        if (!(mob.level() instanceof ServerLevel level) || !mob.isAlive()) return;
        Entity vehicle = mob.getVehicle();
        if (!(vehicle instanceof AbstractBoat) && !(vehicle instanceof AbstractMinecart)) return;
        if (BedrockZombifiedPiglin.isBedrock(mob) || Inverman.isInverman(mob) || Darkst.isDarkst(mob)) {
            jumpOut(mob, vehicle);
            return;
        }

        if (mob instanceof Enderman enderman && Ronin.isRonin(enderman)) {
            if (Ronin.isClone(enderman)) jumpOut(mob, vehicle);
            else {
                Vec3 before = mob.position();
                Ronin.escapeTransport(enderman);
                if (!mob.isPassenger() && mob.position().distanceToSqr(before) < 1.0e-6)
                    jumpOut(mob, vehicle);
            }
            return;
        }
        if (mob instanceof Creeper creeper && ResonantCreeper.isResonant(creeper)) {
            jumpOut(mob, vehicle);
            return;
        }
        if (mob instanceof WitherSkeleton skeleton && CrimsonWitherSkeleton.isCrimson(skeleton)) {
            jumpOut(mob, vehicle);
            return;
        }
        if (mob instanceof Zombie zombie && PhaseleonZombie.isPhase(zombie)) {
            var target = zombie.getTarget();
            Vec3 destination = SafeTeleport.find(level, zombie, 15, 1, target, 7);
            if (destination != null && SafeTeleport.isSafeLanding(level, zombie, destination)) {
                Vec3 before = zombie.position();
                zombie.stopRiding();
                PhaseEffects.teleportZombie(zombie, destination);
                if (zombie.position().distanceToSqr(before) >= 1.0e-6) return;
            }
            jumpOut(zombie, vehicle);
        }
    }

    private static void jumpOut(Mob mob, Entity vehicle) {
        Vec3 away = mob.position().subtract(vehicle.position()).multiply(1, 0, 1);
        if (away.lengthSqr() < 1.0e-6) away = new Vec3(mob.getRandom().nextDouble() - .5, 0,
                mob.getRandom().nextDouble() - .5);
        away = away.normalize().scale(.12);
        Vec3 velocity = mob.getDeltaMovement();
        mob.stopRiding();
        mob.setDeltaMovement(velocity.x + away.x, Math.max(velocity.y, .42), velocity.z + away.z);
    }
}
