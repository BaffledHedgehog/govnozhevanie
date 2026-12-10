package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Finds a nearby safe destination without loading chunks or retaining world state. */
public final class SafeTeleport {
    private static final int MAX_ATTEMPTS = 32;

    private SafeTeleport() {}

    public static Vec3 find(ServerLevel level, LivingEntity entity, double radius, double minimumTravel,
                            Entity avoid, double minimumAvoidDistance) {
        if (!Double.isFinite(radius) || radius <= 0 || !Double.isFinite(minimumTravel) || minimumTravel < 0
                || !Double.isFinite(minimumAvoidDistance) || minimumAvoidDistance < 0) {
            return null;
        }

        AABB originBox = entity.getBoundingBox();
        if (!allTouchedChunksLoaded(level, originBox)) return null;

        Vec3 origin = entity.position();
        BlockPos originPos = BlockPos.containing(origin);
        boolean originSeesSky = level.canSeeSky(originPos);
        int originFloorY = originPos.getY();
        double radiusSquared = radius * radius;
        var random = entity.getRandom();

        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            double distance = Math.sqrt(random.nextDouble()) * radius;
            double angle = random.nextDouble() * Math.PI * 2.0;
            int x = (int) Math.floor(origin.x + Math.cos(angle) * distance);
            int z = (int) Math.floor(origin.z + Math.sin(angle) * distance);
            // Try the closest floor first instead of wasting six out of seven flat-ground rolls.
            for (int step = 0; step < 7; step++) {
                int dy = step == 0 ? 0 : ((step + 1) / 2) * (step % 2 == 1 ? 1 : -1);
                var destination = Vec3.atBottomCenterOf(new BlockPos(x, originFloorY + dy, z));
                double travelSquared = destination.distanceToSqr(origin);
                if (travelSquared > radiusSquared || travelSquared < minimumTravel * minimumTravel) continue;
                if (avoid != null && destination.distanceToSqr(avoid.position())
                        < minimumAvoidDistance * minimumAvoidDistance) continue;
                if (isSafe(level, entity, destination, originBox, originSeesSky, true)) return destination;
            }
        }
        return null;
    }

    /** Revalidate a deferred teleport against the current blocks before actually moving. */
    public static boolean isSafe(ServerLevel level, LivingEntity entity, Vec3 destination) {
        AABB originBox = entity.getBoundingBox();
        return allTouchedChunksLoaded(level, originBox) && isSafe(level, entity, destination, originBox,
                level.canSeeSky(entity.blockPosition()), true);
    }

    /** Emergency landing may cross a cave roof or return from below an End island. */
    public static boolean isSafeLanding(ServerLevel level, LivingEntity entity, Vec3 destination) {
        return isSafe(level, entity, destination, entity.getBoundingBox(), false, false);
    }

    private static boolean isSafe(ServerLevel level, LivingEntity entity, Vec3 destination, AABB originBox,
                                  boolean originSeesSky, boolean matchSky) {
        BlockPos feet = BlockPos.containing(destination), floor = feet.below();
        if (!level.getWorldBorder().isWithinBounds(feet) || !level.getWorldBorder().isWithinBounds(floor)) return false;
        if (destination.y < level.dimensionType().minY() || destination.y + entity.getBbHeight()
                > level.dimensionType().minY() + level.dimensionType().logicalHeight()) return false;
        BlockState floorState = loadedState(level, floor);
        if (floorState == null || !floorState.isFaceSturdy(level, floor, Direction.UP)
                || !floorState.getFluidState().isEmpty() || isHazard(floorState)) return false;
        Vec3 origin = entity.position();
        AABB box = originBox.move(destination.x - origin.x, destination.y - origin.y, destination.z - origin.z);
        return level.getWorldBorder().isWithinBounds(box) && allTouchedChunksLoaded(level, box)
                && bodyIsClear(level, box) && (!matchSky || level.canSeeSky(feet) == originSeesSky) && level.noCollision(entity, box);
    }

    private static boolean allTouchedChunksLoaded(ServerLevel level, AABB box) {
        int minChunkX = ((int) Math.floor(box.minX)) >> 4;
        int maxChunkX = ((int) Math.floor(Math.nextDown(box.maxX))) >> 4;
        int minChunkZ = ((int) Math.floor(box.minZ)) >> 4;
        int maxChunkZ = ((int) Math.floor(Math.nextDown(box.maxZ))) >> 4;
        var chunks = level.getChunkSource();
        for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
            for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                if (chunks.getChunkNow(chunkX, chunkZ) == null) return false;
            }
        }
        return true;
    }

    private static BlockState loadedState(ServerLevel level, BlockPos pos) {
        if (level.isOutsideBuildHeight(pos)) return null;
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null ? null : chunk.getBlockState(pos);
    }

    private static boolean bodyIsClear(ServerLevel level, AABB box) {
        int minX = (int) Math.floor(box.minX);
        int maxX = (int) Math.floor(Math.nextDown(box.maxX));
        int minY = (int) Math.floor(box.minY);
        int maxY = (int) Math.floor(Math.nextDown(box.maxY));
        int minZ = (int) Math.floor(box.minZ);
        int maxZ = (int) Math.floor(Math.nextDown(box.maxZ));
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    BlockState state = loadedState(level, new BlockPos(x, y, z));
                    if (state == null || !state.isAir() || !state.getFluidState().isEmpty()) return false;
                }
            }
        }
        return true;
    }

    private static boolean isHazard(BlockState state) {
        return state.is(Blocks.LAVA) || state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE)
                || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE)
                || state.is(Blocks.CACTUS) || state.is(Blocks.MAGMA_BLOCK);
    }
}
