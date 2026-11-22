package dev.serenoteny;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;
import java.util.ArrayList;

/** Generation-local state only. Never crosses its own chunk or uses a shared random/cache. */
public final class SurfaceOreFeature implements Feature {
    private static final int[][] DIRECTIONS = {{1,0,0},{-1,0,0},{0,1,0},{0,-1,0},{0,0,1},{0,0,-1}};
    @Override public MapCodec<? extends Feature> codec() { return OreGeneration.CODEC; }
    @Override public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource ignored, BlockPos origin) {
        int chunkX = origin.getX() >> 4, chunkZ = origin.getZ() >> 4;
        var plan = OrePlacementPlan.forChunk(level.getSeed(), chunkX, chunkZ);
        if (plan == null) return false;
        var random = RandomSource.create(plan.growthSeed());
        var surface = SurfaceProfile.capture(level.getChunk(chunkX, chunkZ));
        int target = plan.size(), x = plan.x(), z = plan.z();
        int y = surface[(x & 15) * 16 + (z & 15)] - plan.initialDepth();
        var start = new BlockPos(x, y, z);
        if (!eligible(level, start, surface)) return false;
        var patch = new ArrayList<BlockPos>(30);
        patch.add(start);
        // Bounded connected growth, staged before writes: never leave undersized deposits.
        for (int tries = 0; patch.size() < target && tries < 1500; tries++) {
            var base = patch.get(random.nextInt(patch.size()));
            var d = DIRECTIONS[random.nextInt(DIRECTIONS.length)];
            var next = base.offset(d[0], d[1], d[2]);
            if ((next.getX() >> 4) != chunkX || (next.getZ() >> 4) != chunkZ || patch.contains(next)) continue;
            if (eligible(level, next, surface)) patch.add(next);
        }
        if (patch.size() < target) return false;
        for (var pos : patch) level.setBlock(pos, Content.ORE.defaultBlockState(), 2);
        return true;
    }
    private static boolean eligible(WorldGenLevel level, BlockPos pos, int[] surface) {
        if (!level.getBiome(pos).is(OreGeneration.BIOMES)) return false;
        int depth = SurfaceProfile.at(surface, pos) - pos.getY();
        if (depth < 0 || depth > 10) return false;
        var state = level.getBlockState(pos);
        return state.is(Blocks.STONE) || state.is(Blocks.DEEPSLATE) || state.is(Blocks.GRANITE)
                || state.is(Blocks.DIORITE) || state.is(Blocks.ANDESITE) || state.is(Blocks.TUFF);
    }
}
