package dev.govnoshevanie2;

import java.util.ArrayList;
import java.util.List;

/** Pure horizontal pattern geometry, shared by simulation and integration checks. */
final class CrimsonPatterns {
    record Point(double x, double z) {
        Point add(Point other) { return new Point(x + other.x, z + other.z); }
        double distance(Point other) { return Math.hypot(x - other.x, z - other.z); }
    }
    static final int[] ARC_OFFSETS = {-8, -5, -2, 1, 4, 6, 8, 10};
    static final List<Point> STAR = star();
    private CrimsonPatterns() {}

    static Point polar(double angle, double radius) {
        return new Point(Math.cos(angle) * radius, Math.sin(angle) * radius);
    }

    private static List<Point> star() {
        var points = new ArrayList<Point>(11);
        for (int i = 0; i < 10; i++) points.add(polar(-Math.PI / 2 + i * Math.PI / 5,
                (i & 1) == 0 ? 10 : 10 * .3819660112501051));
        points.add(new Point(0, 0));
        return List.copyOf(points);
    }

    /** Eight exactly three-block steps; one selected vertex hits the target exactly. */
    static List<Point> curvedChain(Point start, Point target, int hitIndex, boolean clockwise) {
        hitIndex = Math.clamp(hitIndex, 2, 7);
        double distance = start.distance(target);
        if (distance > hitIndex * 3) hitIndex = 7;
        double turn;
        if (distance >= hitIndex * 3 - 1e-8) turn = 0;
        else {
            double low = 0, high = 2 * Math.PI / hitIndex;
            for (int i = 0; i < 48; i++) {
                double mid = (low + high) * .5;
                double length = 3 * Math.sin(hitIndex * mid * .5) / Math.sin(mid * .5);
                if (length > distance) low = mid; else high = mid;
            }
            turn = (low + high) * .5 * (clockwise ? 1 : -1);
        }
        double angle = Math.atan2(target.z - start.z, target.x - start.x) - (hitIndex - 1) * turn * .5;
        var result = new ArrayList<Point>(8); result.add(start);
        for (int i = 0; i < 7; i++) result.add(result.getLast().add(polar(angle + i * turn, 3)));
        return result;
    }

    static List<Point> arc(Point skeleton, Point player, double offset) {
        double signedRadius = skeleton.distance(player) - offset;
        double radius = Math.max(.05, Math.abs(signedRadius));
        double angle = Math.atan2(player.z - skeleton.z, player.x - skeleton.x)
                + (signedRadius < 0 ? Math.PI : 0);
        double step = Math.min(2 * Math.asin(Math.min(1, 2.5 / (2 * radius))), 2 * Math.PI / 7);
        var result = new ArrayList<Point>(7);
        for (int i = -3; i <= 3; i++) result.add(skeleton.add(polar(angle + i * step, radius)));
        return result;
    }

    static double triangleRadius(int triangle) { return triangle < 10 ? 10 - triangle : triangle - 9; }

    static boolean intersects(double centerX, double y, double centerZ, double radius,
                              double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        if (maxY < y || minY > y + 6) return false;
        double dx = Math.max(minX - centerX, Math.max(0, centerX - maxX));
        double dz = Math.max(minZ - centerZ, Math.max(0, centerZ - maxZ));
        return dx * dx + dz * dz <= radius * radius;
    }
}
