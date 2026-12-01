package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import java.util.Arrays;

/** Vanilla terrain colors, dominant scale samples, height slope and water-depth shading. */
final class MapRaster {
    enum CacheResult { READY, PENDING, MISSING }
    static final class Sample {
        final int[] counts = new int[64];
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        MapColor color;
        double height, water;
    }
    private MapRaster() {}
    static void sample(ServerLevel level, LevelChunk chunk, int x, int z, int scale, Sample result) {
        Arrays.fill(result.counts, 0);
        double height = 0, depth = 0;
        for (int dx = 0; dx < scale; dx++) for (int dz = 0; dz < scale; dz++) {
            int bx = x + dx, bz = z + dz;
            int y = Math.max(level.getMinY(), chunk.getHeight(Heightmap.Types.WORLD_SURFACE, bx & 15, bz & 15));
            var pos = result.pos.set(bx, y, bz);
            var state = chunk.getBlockState(pos);
            while (y > level.getMinY() && state.getMapColor(level, pos) == MapColor.NONE) {
                pos.setY(--y); state = chunk.getBlockState(pos);
            }
            if (!state.getFluidState().isEmpty()) {
                int below = y - 1;
                while (below >= level.getMinY() && !chunk.getBlockState(result.pos.setY(below)).getFluidState().isEmpty()) {
                    depth++; below--;
                }
                pos.setY(y);
                state = surfaceState(level, state, pos);
            }
            var color = state.getMapColor(level, pos);
            result.counts[color.id]++; height += y;
        }
        int winner = 0;
        for (int i = 1; i < result.counts.length; i++) if (result.counts[i] > result.counts[winner]) winner = i;
        result.color = MapColor.byId(winner);
        result.height = height / (scale * scale);
        result.water = depth / (scale * scale);
    }

    /** Same fluid correction used by MapItem.getCorrectStateForFluidBlock. */
    static BlockState surfaceState(BlockGetter level, BlockState state, BlockPos pos) {
        var fluid = state.getFluidState();
        return !fluid.isEmpty() && !state.isFaceSturdy(level, pos, Direction.UP)
                ? fluid.createLegacyBlock() : state;
    }

    /** Samples exact base-pixel colors from persisted columns, retaining the native histogram tie rule. */
    static CacheResult sampleCached(ServerLevel level, int x, int z, int scale, Sample result) {
        Arrays.fill(result.counts, 0);
        return MapSurfaceCache.sample(level, x, z, scale, result);
    }

    static byte packed(MapItemSavedData map, int px, int pz, Sample current, Sample north) {
        double slope = (current.height - north.height) * 4 / ((1 << map.scale) + 4)
                + (((px + pz) & 1) - .5) * .4;
        MapColor.Brightness brightness = slope > .6 ? MapColor.Brightness.HIGH
                : slope < -.6 ? MapColor.Brightness.LOW : MapColor.Brightness.NORMAL;
        if (current.color == MapColor.WATER) {
            double shade = current.water * .1 + ((px + pz) & 1) * .2;
            brightness = shade < .5 ? MapColor.Brightness.HIGH
                    : shade > .9 ? MapColor.Brightness.LOW : MapColor.Brightness.NORMAL;
        }
        return current.color.getPackedId(brightness);
    }
}
