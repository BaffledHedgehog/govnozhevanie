package dev.govnoshevanie2;

import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/** Local projectile work: geometric skips select distant cells without visiting the whole volume. */
final class DarkstBlockPull {
    static final int RANGE = 48;
    static final double DAMAGE_RADIUS = 5;
    private static final int[][] SHELLS = shells();
    @FunctionalInterface interface Candidate { void accept(BlockPos pos); }
    private DarkstBlockPull() {}

    static double chance(double distance) {
        if (distance <= DAMAGE_RADIUS) return 1;
        if (distance >= RANGE) return 0;
        return Math.pow(DAMAGE_RADIUS / distance, 6) * (RANGE - distance) / (RANGE - DAMAGE_RADIUS);
    }

    static void tick(ServerLevel level, Vec3 point, LongSet moved) {
        candidates(point, level.getRandom(), source -> {
            if (moved.contains(source.asLong())) return;
            Vec3 offset = point.subtract(Vec3.atCenterOf(source));
            double x = Math.abs(offset.x), y = Math.abs(offset.y), z = Math.abs(offset.z);
            Direction direction = x >= y && x >= z ? (offset.x > 0 ? Direction.EAST : Direction.WEST)
                    : y >= z ? (offset.y > 0 ? Direction.UP : Direction.DOWN)
                    : (offset.z > 0 ? Direction.SOUTH : Direction.NORTH);
            BlockPos destination = source.relative(direction);
            if (Vec3.atCenterOf(destination).distanceToSqr(point) >= Vec3.atCenterOf(source).distanceToSqr(point)) return;
            if (SafeBlockRelocation.move(level, source, direction)) moved.add(destination.asLong());
        });
    }

    static void candidates(Vec3 point, RandomSource random, Candidate visitor) {
        BlockPos origin = BlockPos.containing(point);
        for (int ring = 0; ring <= RANGE; ring++) {
            int[] offsets = SHELLS[ring];
            // A cell centre can differ from the projectile's fractional position by sqrt(3)/2.
            double upper = chance(Math.max(0, ring - Math.sqrt(.75)));
            double logMiss = upper < 1 ? Math.log1p(-upper) : 0;
            for (int index = 0; index < offsets.length; index++) {
                if (upper < 1) {
                    double skip = Math.floor(Math.log1p(-random.nextDouble()) / logMiss);
                    if (skip >= offsets.length - index) break;
                    index += (int) skip;
                }
                int packed = offsets[index];
                int x = (packed & 127) - RANGE, y = ((packed >> 7) & 127) - RANGE;
                int z = ((packed >> 14) & 127) - RANGE;
                double dx = origin.getX() + x + .5 - point.x;
                double dy = origin.getY() + y + .5 - point.y;
                double dz = origin.getZ() + z + .5 - point.z;
                double probability = chance(Math.sqrt(dx * dx + dy * dy + dz * dz));
                if (probability > 0 && (probability >= upper || random.nextDouble() < probability / upper))
                    visitor.accept(origin.offset(x, y, z));
            }
        }
    }

    private static int[][] shells() {
        int[][] result = new int[RANGE + 1][];
        result[0] = new int[1];
        for (int r = 1; r <= RANGE; r++) result[r] = new int[24 * r * r + 2];
        int[] counts = new int[RANGE + 1];
        for (int x = -RANGE; x <= RANGE; x++) for (int y = -RANGE; y <= RANGE; y++)
            for (int z = -RANGE; z <= RANGE; z++) {
                int ring = Math.max(Math.abs(x), Math.max(Math.abs(y), Math.abs(z)));
                result[ring][counts[ring]++] = (x + RANGE) | ((y + RANGE) << 7) | ((z + RANGE) << 14);
            }
        return result;
    }
}
