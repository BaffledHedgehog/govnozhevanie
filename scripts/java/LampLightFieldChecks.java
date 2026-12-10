package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.PalettedContainer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Detached solver checks. This utility reads one already-loaded chunk and never writes to a world. */
public final class LampLightFieldChecks {
    private LampLightFieldChecks() {}

    /** Returns failed check names; an empty list means all detached solver checks passed. */
    public static List<String> run(PalettedContainer<BlockState> prototype) {
        ArrayList<String> failures = new ArrayList<>();
        PalettedContainer<BlockState> airPrototype = prototype.copy();
        fill(airPrototype, Blocks.AIR.defaultBlockState());

        var east = lineSnapshot(airPrototype, 0, 200, 8, 0, 0, List.of());
        var eastResult = LampLightField.solve(east, () -> false);
        check(failures, "distance-199-is-1", brightness(eastResult, 199, 0, 8) == 1);
        check(failures, "distance-200-is-0", brightness(eastResult, 200, 0, 8) == 0);

        var west = lineSnapshot(airPrototype, -200, -1, 8, 0, 0, List.of());
        var westResult = LampLightField.solve(west, () -> false);
        check(failures, "negative-coordinates-distance-199", brightness(westResult, -1, 0, 8) == 1);

        ArrayList<BlockPos> wall = new ArrayList<>();
        for (int z = 0; z < 16; z++) wall.add(new BlockPos(50, 0, z));
        var blocked = lineSnapshot(airPrototype, 0, 200, 8, 0, 0, wall);
        var blockedResult = LampLightField.solve(blocked, () -> false);
        check(failures, "solid-barrier-blocks", brightness(blockedResult, 199, 0, 8) == 0);

        var removedBarrier = lineSnapshot(airPrototype, 0, 200, 8, 0, 0, List.of());
        var restoredResult = LampLightField.solve(removedBarrier, () -> false);
        check(failures, "removed-barrier-restores-light", brightness(restoredResult, 199, 0, 8) == 1);

        var competing = snapshot(airPrototype, 0, 4, 8, 0, 0, List.of(),
                List.of(new BlockPos(4, 0, 8), new BlockPos(0, 0, 8)));
        var competingResult = LampLightField.solve(competing, () -> false);
        check(failures, "competing-sources-use-maximum", brightness(competingResult, 2, 0, 8) == 198);

        var outOfBoundsSource = snapshot(airPrototype, 0, 15, 8, 0, 0, List.of(),
                List.of(new BlockPos(0, 1, 8)));
        var boundedResult = LampLightField.solve(outOfBoundsSource, () -> false);
        check(failures, "min-max-height-bound", boundedResult != null && boundedResult.levels().isEmpty());

        var opaqueSource = snapshot(airPrototype, 0, 2, 8, 0, 0,
                List.of(new BlockPos(0, 0, 8)), List.of(new BlockPos(0, 0, 8)));
        var opaqueSection = opaqueSource.sections().get(SectionPos.asLong(0, 0, 0));
        BlockState poweredLamp = Content.ELECTRIC_LAMP.defaultBlockState()
                .setValue(BlockStateProperties.POWERED, true);
        opaqueSection.set(0, 0, 8, poweredLamp);
        var opaqueResult = LampLightField.solve(opaqueSource, () -> false);
        check(failures, "powered-lamp-emits", poweredLamp.getLightEmission() == 15
                && brightness(opaqueResult, 1, 0, 8) == 199);

        var partialSource = snapshot(airPrototype, 0, 2, 8, 0, 0,
                List.of(new BlockPos(0, 0, 8)), List.of(new BlockPos(0, 0, 8)));
        partialSource.sections().get(SectionPos.asLong(0, 0, 0))
                .set(0, 0, 8, Blocks.OAK_SLAB.defaultBlockState());
        var partialResult = LampLightField.solve(partialSource, () -> false);
        check(failures, "partial-face-does-not-seal-air", brightness(partialResult, 1, 0, 8) == 199);

        var singleFace=snapshot(airPrototype,0,2,8,0,2,List.of(),List.of(new BlockPos(0,0,8)));
        singleFace.sections().get(SectionPos.asLong(0,0,0)).set(0,1,8,Blocks.OAK_SLAB.defaultBlockState());
        var faceResult=LampLightField.solve(singleFace,()->false);
        check(failures,"one-full-face-stops-direct-light",brightness(faceResult,0,1,8)<199);
        check(failures,"shape-only-rotation-invalidates",ElectricLamps.differentLightProperties(Blocks.OAK_SLAB.defaultBlockState(),
                Blocks.OAK_SLAB.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE,net.minecraft.world.level.block.state.properties.SlabType.TOP)));

        var noSources = snapshot(airPrototype, 0, 15, 8, 0, 0, List.of(), List.of());
        var emptyResult = LampLightField.solve(noSources, () -> false);
        check(failures, "source-off-is-empty", emptyResult != null && emptyResult.levels().isEmpty());
        check(failures, "cancellation-discards-result", LampLightField.solve(east, () -> true) == null);
        return List.copyOf(failures);
    }

    private static LampLightField.Snapshot lineSnapshot(PalettedContainer<BlockState> prototype,
                                                         int minX, int maxX, int z, int minY, int maxY,
                                                         List<BlockPos> solids) {
        return snapshot(prototype, minX, maxX, z, minY, maxY, solids,
                List.of(new BlockPos(minX, minY, z)));
    }

    private static LampLightField.Snapshot snapshot(PalettedContainer<BlockState> prototype,
                                                     int minX, int maxX, int z, int minY, int maxY,
                                                     List<BlockPos> solids, List<BlockPos> sources) {
        HashMap<Long, PalettedContainer<BlockState>> sections = new HashMap<>();
        int minSectionX = minX >> 4;
        int maxSectionX = maxX >> 4;
        int sectionY = minY >> 4;
        int sectionZ = z >> 4;
        for (int sx = minSectionX; sx <= maxSectionX; sx++) {
            sections.put(SectionPos.asLong(sx, sectionY, sectionZ), prototype.copy());
        }
        for (BlockPos solid : solids) {
            PalettedContainer<BlockState> section = sections.get(SectionPos.asLong(solid));
            if (section != null) section.set(solid.getX() & 15, solid.getY() & 15,
                    solid.getZ() & 15, Blocks.STONE.defaultBlockState());
        }
        return new LampLightField.Snapshot(sections, sources, minY, maxY);
    }

    private static void fill(PalettedContainer<BlockState> container, BlockState state) {
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) container.set(x, y, z, state);
            }
        }
    }

    public static Map<String,Object> benchmark(PalettedContainer<BlockState> prototype) {
        var air=prototype.recreate();fill(air,Blocks.AIR.defaultBlockState());
        var sections=new HashMap<Long,PalettedContainer<BlockState>>();
        for(int x=-13;x<=12;x++)for(int y=-13;y<=12;y++)for(int z=-13;z<=12;z++)
            sections.put(SectionPos.asLong(x,y,z),air.copy());
        var result=LampLightField.solve(new LampLightField.Snapshot(sections,List.of(BlockPos.ZERO),-200,200),()->false);
        if(result.visited()!=10_587_199||brightness(result,199,0,0)!=1||brightness(result,200,0,0)!=0)
            throw new AssertionError("open-air radius-200 volume mismatch: "+result.visited());
        return Map.of("open_air_solve_ms",result.elapsedNanos()/1e6,"open_air_cells",result.visited(),"open_air_sections",result.levels().size(),
                "benchmark_thread",Thread.currentThread().getName());
    }

    private static int brightness(LampLightField.Result result, int x, int y, int z) {
        if (result == null) return 0;
        byte[] section = result.levels().get(SectionPos.asLong(x >> 4, y >> 4, z >> 4));
        if (section == null) return 0;
        int local = ((y & 15) << 8) | ((z & 15) << 4) | (x & 15);
        return Byte.toUnsignedInt(section[local]);
    }

    private static void check(List<String> failures, String name, boolean passed) {
        if (!passed) failures.add(name);
    }
}
