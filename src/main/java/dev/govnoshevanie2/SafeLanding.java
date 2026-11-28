package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;

/** Bounded safe-floor searches that only inspect already-loaded chunks. */
public final class SafeLanding {
    private static final int MAX_NEARBY_RADIUS = 2;

    private SafeLanding() {}

    /** Finds a safe landing below the Nether roof, preferring the player's current column. */
    public static Optional<Vec3> findBelowRoof(ServerLevel level, Vec3 origin) {
        if (!Double.isFinite(origin.x) || !Double.isFinite(origin.z)) return Optional.empty();
        int x = BlockPos.containing(origin).getX();
        int z = BlockPos.containing(origin).getZ();
        Optional<Vec3> result = findColumnBelowRoof(level, x, z);
        if (result.isPresent()) return result;

        // Only inspect a small fixed neighborhood, and only if its chunks are already loaded.
        for (int radius = 1; radius <= MAX_NEARBY_RADIUS; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    result = findColumnBelowRoof(level, x + dx, z + dz);
                    if (result.isPresent()) return result;
                }
            }
        }
        return Optional.empty();
    }

    /** A safe landing has two literal air blocks above a sturdy, non-hazardous floor. */
    public static boolean isSafe(ServerLevel level, BlockPos feet) {
        if (level.isOutsideBuildHeight(feet) || level.isOutsideBuildHeight(feet.above())
                || level.isOutsideBuildHeight(feet.below())
                || !level.getWorldBorder().isWithinBounds(feet)
                || !level.getWorldBorder().isWithinBounds(feet.below())) return false;
        BlockState lower = loadedState(level, feet);
        BlockState upper = loadedState(level, feet.above());
        BlockState floor = loadedState(level, feet.below());
        if (lower == null || upper == null || floor == null) return false;
        return lower.isAir() && lower.getFluidState().isEmpty()
                && upper.isAir() && upper.getFluidState().isEmpty()
                && floor.getFluidState().isEmpty() && floor.isFaceSturdy(level, feet.below(), Direction.UP)
                && !isHazard(floor);
    }

    /** Checks one already-loaded column for its highest safe landing below the roof. */
    public static Optional<Vec3> findInColumnBelowRoof(ServerLevel level, int x, int z) {
        if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) return Optional.empty();
        int top = Math.min(126, level.dimensionType().minY() + level.dimensionType().logicalHeight() - 2);
        int bottom = level.dimensionType().minY() + 1;
        for (int feetY = top; feetY >= bottom; feetY--) {
            BlockPos feet = new BlockPos(x, feetY, z);
            if (isSafe(level, feet)) return Optional.of(Vec3.atBottomCenterOf(feet));
        }
        return Optional.empty();
    }

    private static Optional<Vec3> findColumnBelowRoof(ServerLevel level, int x, int z) {
        return findInColumnBelowRoof(level, x, z);
    }

    private static BlockState loadedState(ServerLevel level, BlockPos pos) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null ? null : chunk.getBlockState(pos);
    }

    private static boolean isHazard(BlockState state) {
        return state.is(net.minecraft.world.level.block.Blocks.LAVA)
                || state.is(net.minecraft.world.level.block.Blocks.FIRE)
                || state.is(net.minecraft.world.level.block.Blocks.SOUL_FIRE)
                || state.is(net.minecraft.world.level.block.Blocks.CAMPFIRE)
                || state.is(net.minecraft.world.level.block.Blocks.SOUL_CAMPFIRE)
                || state.is(net.minecraft.world.level.block.Blocks.CACTUS)
                || state.is(net.minecraft.world.level.block.Blocks.MAGMA_BLOCK);
    }
}
