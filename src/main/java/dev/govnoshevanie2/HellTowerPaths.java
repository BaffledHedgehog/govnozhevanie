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
        return ribbon(start, end, target, t, bend, 1, 0);
    }

    static Vec3 ribbon(Vec3 start, Vec3 end, Vec3 target, double t, double bend,
                       double windupScale, double roll) {
        t = Math.max(0, Math.min(1, t));
        if (t == 0) return start;
        if (t == 1) return end;
        if (t == .5) return target;

        var midpoint = start.lerp(end, .5);
        var towardTarget = target.subtract(midpoint);
        double axisLengthSquared = towardTarget.lengthSqr();
        var axis = axisLengthSquared > 1.0e-12 && Double.isFinite(axisLengthSquared)
                ? towardTarget.scale(1 / Math.sqrt(axisLengthSquared))
                : new Vec3(0, 1, 0);

        var side = axis.cross(new Vec3(0, 1, 0));
        double sideLengthSquared = side.lengthSqr();
        if (!(sideLengthSquared > 1.0e-12) || !Double.isFinite(sideLengthSquared)) {
            side = new Vec3(1, 0, 0);
        } else {
            side = side.scale(1 / Math.sqrt(sideLengthSquared));
        }
        var up = axis.cross(side);

        double arc = Math.sin(Math.PI * t);
        double reach = arc * arc;
        double phase = Math.PI * 2 * t + roll;
        double radius = bend * windupScale * Math.sin(Math.PI * 2 * t) * arc;
        var radial = side.scale(Math.cos(phase)).add(up.scale(Math.sin(phase)));
        return start.lerp(end, t).add(towardTarget.scale(reach)).add(radial.scale(radius));
    }
}
