package dev.govnoshevanie2;

import java.util.SplittableRandom;

/** Pure geometry and timing helpers for the Ronin's katana storm. */
final class RoninPatterns {
    static final int ATTACK_TICKS = 100;
    static final int EMISSION_INTERVAL = 2;
    static final int SEGMENT_COUNT = ATTACK_TICKS / EMISSION_INTERVAL;
    static final int WARNING_TICKS = 16;
    static final int SWEEP_TICKS = 3;
    static final double APPROACH_STEP = .5;
    static final double SEGMENT_LENGTH = 15;
    static final double SEGMENT_DAMAGE = 10;
    static final double TELEGRAPH_WIDTH = 4;
    static final double TELEGRAPH_CIRCLE_RADIUS = 4;

    enum Pattern { LINE, TRIANGLE, SQUARE, STAR }

    record Vec3(double x, double y, double z) {
        Vec3 add(Vec3 other) { return new Vec3(x + other.x, y + other.y, z + other.z); }
        Vec3 subtract(Vec3 other) { return new Vec3(x - other.x, y - other.y, z - other.z); }
        Vec3 scale(double factor) { return new Vec3(x * factor, y * factor, z * factor); }
        double lengthSquared() { return x * x + y * y + z * z; }
        double length() { return Math.sqrt(lengthSquared()); }
        double distance(Vec3 other) { return subtract(other).length(); }
        Vec3 normalized() {
            double length = length();
            if (length < 1e-12) return new Vec3(0, 0, 0);
            return scale(1 / length);
        }
        boolean finite() { return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z); }
    }

    record Segment(Vec3 from, Vec3 to) {}
    record Box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        boolean finiteAndOrdered() {
            return Double.isFinite(minX) && Double.isFinite(minY) && Double.isFinite(minZ)
                    && Double.isFinite(maxX) && Double.isFinite(maxY) && Double.isFinite(maxZ)
                    && minX <= maxX && minY <= maxY && minZ <= maxZ;
        }
    }
    record Variation(double radialOffset, double angularBonusRadians) {}

    private RoninPatterns() {}

    /** One emission every two ticks throughout the five-second attack. */
    static int emissionAge(int index) {
        checkIndex(index);
        return index * EMISSION_INTERVAL;
    }

    /** Age at which the warning ends and the three-tick katana sweep begins. */
    static int sweepStartAge(int index) { return emissionAge(index) + WARNING_TICKS; }

    /** Returns progress in [0, 1], or -1 before warning finishes / after the sweep. */
    static double sweepProgress(int attackAge, int index) {
        int elapsed = attackAge - sweepStartAge(index);
        if (elapsed < 0 || elapsed >= SWEEP_TICKS) return -1;
        return (elapsed + 1.0) / SWEEP_TICKS;
    }

    /** Samples the requested once-per-attack variation from a caller-owned seed. */
    static Variation variation(long seed) {
        var random = new SplittableRandom(seed);
        return new Variation(random.nextDouble(0, 2), Math.toRadians(random.nextDouble(1, 30)));
    }

    /** Polygon/star rotation step in radians; a line repeats after a half turn. */
    static double angularStep(Pattern pattern) {
        return switch (pattern) {
            case LINE -> Math.PI;
            case TRIANGLE -> Math.PI * 2 / 3;
            case SQUARE -> Math.PI / 2;
            case STAR -> Math.PI * 4 / 5;
        };
    }

    /** Rotates a vector around the Ronin-to-current-player axis using Rodrigues' formula. */
    static Vec3 rotateAroundAxis(Vec3 vector, Vec3 ronin, Vec3 player, double radians) {
        if (!vector.finite() || !ronin.finite() || !player.finite() || !Double.isFinite(radians))
            throw new IllegalArgumentException("rotation inputs must be finite");
        Vec3 axis = player.subtract(ronin).normalized();
        if (axis.lengthSquared() == 0) return vector;
        double cosine = Math.cos(radians), sine = Math.sin(radians);
        Vec3 cross = new Vec3(axis.y * vector.z - axis.z * vector.y,
                axis.z * vector.x - axis.x * vector.z,
                axis.x * vector.y - axis.y * vector.x);
        double dot = axis.x * vector.x + axis.y * vector.y + axis.z * vector.z;
        return vector.scale(cosine).add(cross.scale(sine)).add(axis.scale(dot * (1 - cosine)));
    }

    /** True when a finite 3D segment touches or crosses an axis-aligned player box. */
    static boolean intersects(Segment segment, Box box) {
        if (segment == null || box == null || segment.from == null || segment.to == null
                || !box.finiteAndOrdered() || !segment.from.finite() || !segment.to.finite()) return false;
        double enter = 0, exit = 1;
        for (int axis = 0; axis < 3; axis++) {
            double start = switch (axis) { case 0 -> segment.from.x; case 1 -> segment.from.y; default -> segment.from.z; };
            double end = switch (axis) { case 0 -> segment.to.x; case 1 -> segment.to.y; default -> segment.to.z; };
            double min = switch (axis) { case 0 -> box.minX; case 1 -> box.minY; default -> box.minZ; };
            double max = switch (axis) { case 0 -> box.maxX; case 1 -> box.maxY; default -> box.maxZ; };
            double delta = end - start;
            if (Math.abs(delta) < 1e-12) {
                if (start < min || start > max) return false;
                continue;
            }
            double a = (min - start) / delta;
            double b = (max - start) / delta;
            if (a > b) { double swap = a; a = b; b = swap; }
            enter = Math.max(enter, a);
            exit = Math.min(exit, b);
            if (enter > exit) return false;
        }
        return true;
    }

    static Vec3 approachPoint(Vec3 origin, Vec3 direction, int segmentIndex) {
        checkIndex(segmentIndex);
        if (!origin.finite() || !direction.finite()) throw new IllegalArgumentException("point inputs must be finite");
        return origin.add(direction.normalized().scale(segmentIndex * APPROACH_STEP));
    }

    private static void checkIndex(int index) {
        if (index < 0 || index >= SEGMENT_COUNT) throw new IndexOutOfBoundsException(index);
    }
}
