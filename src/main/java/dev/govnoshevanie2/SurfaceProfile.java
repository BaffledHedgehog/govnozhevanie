package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;

/** Terrain surface: ignores tree canopies and water/ice cover, so oceans use their seabed. */
public final class SurfaceProfile {
    private SurfaceProfile() {}
    public static int[] capture(ChunkAccess chunk) {
        var heights = new int[256];
        var pos = new BlockPos.MutableBlockPos();
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            int y = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z);
            while (y > chunk.getMinY()) {
                pos.set(chunk.getPos().getMinBlockX() + x, y, chunk.getPos().getMinBlockZ() + z);
                var state = chunk.getBlockState(pos);
                if (state.isSolid() && state.getFluidState().isEmpty()
                        && !state.is(BlockTags.LOGS) && !state.is(BlockTags.LEAVES) && !state.is(BlockTags.ICE)
                        && !state.is(Blocks.SNOW) && !state.is(Blocks.SNOW_BLOCK)) break;
                y--;
            }
            heights[x * 16 + z] = y;
        }
        return heights;
    }
    public static int at(int[] heights, BlockPos pos) { return heights[(pos.getX() & 15) * 16 + (pos.getZ() & 15)]; }
}
