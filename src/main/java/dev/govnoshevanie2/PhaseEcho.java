package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.entity.PolymerEntity;
import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.minecraft.core.component.DataComponents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.WalkAnimationState;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;

/** One bounded virtual holder per echo. Bone transforms are computed once, before teleporting. */
public final class PhaseEcho {
    private static final String[] PARTS = {"head", "body", "right_arm", "left_arm", "right_leg", "left_leg"};
    public final ElementHolder holder = new ElementHolder();
    private final ItemDisplayElement[] parts = new ItemDisplayElement[PARTS.length];

    /** Mirrors the native avatar walk filter; updated only for an already tracked phase zombie. */
    public static final class Motion {
        private final WalkAnimationState walk = new WalkAnimationState();
        private double x, z, targetX, targetZ;
        private int lastTick, interpolationTicks, age;
        public Motion(Zombie zombie) { resetPosition(zombie); targetX = x; targetZ = z; }
        private void resetPosition(Zombie zombie) {
            x = zombie.getX(); z = zombie.getZ(); lastTick = zombie.tickCount;
        }
        public void tick(Zombie zombie) {
            if (lastTick == zombie.tickCount) return;
            if (zombie.tickCount - lastTick > 2) {
                walk.stop(); age = 0; resetPosition(zombie); targetX = x; targetZ = z;
            }
            double dx = interpolationTicks > 0 ? (targetX - x) / interpolationTicks : 0;
            double dz = interpolationTicks > 0 ? (targetZ - z) / interpolationTicks : 0;
            x += dx; z += dz;
            if (interpolationTicks > 0) interpolationTicks--;
            if (zombie.isPassenger() || !zombie.isAlive()) walk.stop();
            else walk.update(Math.min((float)Math.sqrt(dx * dx + dz * dz) * 4, 1), .4f, 1);
            lastTick = zombie.tickCount;
            age++;
        }
        public void receiveMovement(Zombie zombie) {
            targetX = zombie.getX(); targetZ = zombie.getZ(); interpolationTicks = 3;
        }
        public void teleported(Zombie zombie) {
            resetPosition(zombie); targetX = x; targetZ = z; interpolationTicks = 0;
        }
        public HumanoidPose.Part[] snapshot(Zombie zombie) {
            var swing = zombie.getCurrentSwing();
            boolean left = swing != null && swing.hand().asArm(zombie.getMainArm()) == HumanoidArm.LEFT;
            return HumanoidPose.capture(Mth.wrapDegrees(zombie.yHeadRot - zombie.yBodyRot) * Mth.DEG_TO_RAD,
                    zombie.getXRot() * Mth.DEG_TO_RAD, walk.position(), walk.speed(), age,
                    zombie.getSwingAnimation(1), left, zombie.isCrouching(), zombie.isPassenger());
        }
    }

    public PhaseEcho(Zombie zombie) {
        var representation = PolymerEntity.get(zombie);
        var pose = representation instanceof PhaseleonPresentation phase
                ? phase.captureEchoPose() : new Motion(zombie).snapshot(zombie);
        float scale = zombie.getScale() * .9375f;
        var tint = tint(1);
        for (int i = 0; i < parts.length; i++) {
            var part = pose[i];
            var stack = new ItemStack(Content.PHASE_ECHO);
            stack.set(DataComponents.ITEM_MODEL, Govnoshevanie2.id("phaseleon_echo_" + PARTS[i]));
            stack.set(DataComponents.CUSTOM_MODEL_DATA, tint);
            var display = parts[i] = new ItemDisplayElement(stack);
            display.setItemDisplayContext(ItemDisplayContext.NONE);
            display.setInterpolationDuration(0);
            display.setDisplaySize(3, 4);
            display.setViewRange(1);
            display.setYaw(zombie.yBodyRot);
            // Part meshes already mirror item-local X. Keep a positive determinant so
            // the native item pipeline's back-face culling cannot remove their outer faces.
            display.setScale(new Vector3f(scale));
            display.setLeftRotation(new Quaternionf().rotationZYX(-part.zRot(), -part.yRot(), part.xRot()));
            display.setTranslation(new Vector3f(part.x() / 16 * scale,
                    (1.501f - part.y() / 16) * scale, -part.z() / 16 * scale));
            holder.addElement(display);
        }
    }

    public void opacity(float opacity) {
        var tint = tint(opacity);
        for (var display : parts) {
            var stack = display.getItem().copy();
            stack.set(DataComponents.CUSTOM_MODEL_DATA, tint);
            display.setItem(stack);
        }
        holder.tick();
    }
    private static CustomModelData tint(float opacity) {
        int green = 62 + Math.round(193 * (1 - opacity));
        return new CustomModelData(List.of(), List.of(), List.of(), List.of((213 << 16) | (green << 8) | 255));
    }
}
