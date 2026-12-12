package dev.govnoshevanie2;

import net.minecraft.world.phys.Vec3;

/** Fixed trajectories are shared by warnings, display interpolation and swept collision. */
final class HellTowerPaths {
    static final int TELEGRAPH_TICKS = 40, RIBBON_TICKS = 60;
    private HellTowerPaths() {}

    static int flightTicks(Vec3 start, Vec3 end) {
        return 2 * Math.max(18, Math.min(160, (int)Math.ceil(start.distanceTo(end) / .85)));
    }

    static Vec3 parabola(Vec3 start, Vec3 end, double t) {
        double height = Math.max(6, start.distanceTo(end) * .22);
        return start.lerp(end, t).add(0, 4 * height * t * (1 - t), 0);
    }

    static Vec3 ribbon(Vec3 start, Vec3 end, Vec3 target, double t, double bend) {
        var axis = target.subtract(start).multiply(1, 0, 1).normalize();
        var side = new Vec3(-axis.z, 0, axis.x);
        double reach = Math.pow(Math.sin(Math.PI * t), 2);
        return start.lerp(end, t).add(target.subtract(start.lerp(end, .5)).scale(reach))
                .add(side.scale(Math.sin(Math.PI * 2 * t) * Math.sin(Math.PI * t) * bend))
                .add(0, Math.sin(Math.PI * t) * Math.sin(Math.PI * 2 * t) * 3, 0);
    }
}
