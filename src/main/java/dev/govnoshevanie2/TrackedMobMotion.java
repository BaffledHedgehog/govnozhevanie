package dev.govnoshevanie2;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.WalkAnimationState;

/** Network-movement interpolation and walk animation shared by tracked mob presentations. */
public final class TrackedMobMotion {
    private final WalkAnimationState walk = new WalkAnimationState();
    private double x, z, targetX, targetZ;
    private int lastTick, interpolationTicks, age;

    public TrackedMobMotion(LivingEntity entity) {
        resetPosition(entity);
        targetX = x;
        targetZ = z;
    }

    private void resetPosition(LivingEntity entity) {
        x = entity.getX();
        z = entity.getZ();
        lastTick = entity.tickCount;
    }

    public void tick(LivingEntity entity) {
        if (lastTick == entity.tickCount) return;
        if (entity.tickCount - lastTick > 2) {
            walk.stop();
            age = 0;
            resetPosition(entity);
            targetX = x;
            targetZ = z;
        }
        double dx = interpolationTicks > 0 ? (targetX - x) / interpolationTicks : 0;
        double dz = interpolationTicks > 0 ? (targetZ - z) / interpolationTicks : 0;
        x += dx;
        z += dz;
        if (interpolationTicks > 0) interpolationTicks--;
        if (entity.isPassenger() || !entity.isAlive()) walk.stop();
        else walk.update(Math.min((float)Math.sqrt(dx * dx + dz * dz) * 4, 1), .4f, 1);
        lastTick = entity.tickCount;
        age++;
    }

    public void receiveMovement(LivingEntity entity) {
        targetX = entity.getX();
        targetZ = entity.getZ();
        interpolationTicks = 3;
    }

    public void teleported(LivingEntity entity) {
        resetPosition(entity);
        targetX = x;
        targetZ = z;
        interpolationTicks = 0;
    }

    public HumanoidPose.Part[] snapshot(LivingEntity entity) {
        var swing = entity.getCurrentSwing();
        boolean left = swing != null && swing.hand().asArm(entity.getMainArm()) == HumanoidArm.LEFT;
        return HumanoidPose.capture(Mth.wrapDegrees(entity.yHeadRot - entity.yBodyRot) * Mth.DEG_TO_RAD,
                entity.getXRot() * Mth.DEG_TO_RAD, walk.position(), walk.speed(), age,
                entity.getSwingAnimation(1), left, entity.isCrouching(), entity.isPassenger());
    }

    public float walkPosition() { return walk.position(); }
    public float walkSpeed() { return walk.speed(); }
    public int age() { return age; }
}
