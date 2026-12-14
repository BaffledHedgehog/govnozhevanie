package dev.govnoshevanie2;

import net.minecraft.world.phys.Vec3;

/** Velocity before native movement clipped this particular contact. */
public interface MinecartImpactAccess {
    Vec3 gv2$impactVelocity();
    boolean gv2$firstContact(net.minecraft.world.entity.Entity target);
}
