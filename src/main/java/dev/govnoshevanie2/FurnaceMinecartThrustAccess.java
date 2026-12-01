package dev.govnoshevanie2;

import net.minecraft.world.phys.Vec3;

/** Same-tick drive movement retained across native minecart contact handling. */
public interface FurnaceMinecartThrustAccess {
    Vec3 govnoshevanie2$getPlannedMovement();
}
