package dev.govnoshevanie2;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;

/** Resident-chunk line of sight shared by the roof mobs with extended attack range. */
public final class RoofMobSight {
    private static final double MAX_RANGE = 512.0;

    private RoofMobSight() {}

    public static boolean canSee(LivingEntity source, Entity target) {
        if (source == null || target == null || !source.isAlive() || !target.isAlive()
                || source.isRemoved() || target.isRemoved()
                || !(source.level() instanceof ServerLevel level) || target.level() != level) return false;

        var start = source.getEyePosition();
        var end = target.getEyePosition();
        if (start.distanceToSqr(end) > MAX_RANGE * MAX_RANGE) return false;

        var context = new ClipContext(start, end, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, source);
        return new LoadedCollisionView(level).clip(context).getType() == HitResult.Type.MISS;
    }
}
