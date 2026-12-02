package dev.govnoshevanie2;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;

import java.util.ArrayList;

/** Small End-stone deposits placed entirely within the generating chunk. */
public final class UnreachableShaleFeature implements Feature {
    private static final int[][] DIRECTIONS = {{1,0,0},{-1,0,0},{0,1,0},{0,-1,0},{0,0,1},{0,0,-1}};

    @Override public MapCodec<? extends Feature> codec() { return OreGeneration.UNREACHABLE_CODEC; }

    @Override public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource ignored, BlockPos origin) {
        int chunkX = origin.getX() >> 4, chunkZ = origin.getZ() >> 4;
        int[] surface = SurfaceProfile.capture(level.getChunk(chunkX, chunkZ));
        int minY = level.getMinY();
        int maxSurfaceY = minY;
        for (int height : surface) if (height > maxSurfaceY) maxSurfaceY = height;
        if (maxSurfaceY <= minY) return false;
        ArrayList<BlockPos> placed = new ArrayList<>(OrePlacementPlan.UNREACHABLE_ATTEMPTS * 2);
        for (int attempt = 0; attempt < OrePlacementPlan.UNREACHABLE_ATTEMPTS; attempt++) {
            OrePlacementPlan.UnreachableAttempt plan = OrePlacementPlan.forUnreachableChunk(
                    level.getSeed(), chunkX, chunkZ, attempt, minY, maxSurfaceY);
            if (!OrePlacementPlan.keepUnreachableAttempt(plan.growthSeed())) continue;
            RandomSource random = RandomSource.create(plan.growthSeed());
            BlockPos start = new BlockPos(plan.x(), plan.y(), plan.z());
            if (!eligible(level, start) || !separatedFrom(placed, start)) continue;

            BlockPos second = null;
            if (plan.size() == 2) {
                int firstDirection = random.nextInt(DIRECTIONS.length);
                for (int offset = 0; offset < DIRECTIONS.length; offset++) {
                    int[] direction = DIRECTIONS[(firstDirection + offset) % DIRECTIONS.length];
                    BlockPos candidate = start.offset(direction[0], direction[1], direction[2]);
                    if ((candidate.getX() >> 4) != chunkX || (candidate.getZ() >> 4) != chunkZ
                            || !eligible(level, candidate) || !separatedFrom(placed, candidate)) continue;
                    second = candidate;
                    break;
                }
            }

            level.setBlock(start, Content.UNREACHABLE_SHALE.defaultBlockState(), 2);
            placed.add(start);
            if (second != null) {
                level.setBlock(second, Content.UNREACHABLE_SHALE.defaultBlockState(), 2);
                placed.add(second);
            }
        }
        return !placed.isEmpty();
    }

    private static boolean separatedFrom(ArrayList<BlockPos> placed, BlockPos candidate) {
        for (BlockPos other : placed) {
            if (Math.abs(other.getX() - candidate.getX()) <= 1
                    && Math.abs(other.getY() - candidate.getY()) <= 1
                    && Math.abs(other.getZ() - candidate.getZ()) <= 1) return false;
        }
        return true;
    }

    private static boolean eligible(WorldGenLevel level, BlockPos pos) {
        return level.getBiome(pos).is(OreGeneration.UNREACHABLE_BIOMES)
                && level.getBlockState(pos).is(net.minecraft.world.level.block.Blocks.END_STONE);
    }
}
