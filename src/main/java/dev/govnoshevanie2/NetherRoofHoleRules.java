package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;

/** Stable, stateless coordinates for one shaft per bounded Nether-roof cell. */
final class NetherRoofHoleRules {
    static final int CELL_BLOCKS = 4096;
    static final int SHAFT_MIN_Y = 123;
    static final int SHAFT_MAX_Y = 127;

    private NetherRoofHoleRules() {}

    static BlockPos candidate(long seed, long cellX, long cellZ) {
        return candidate(seed, cellX, cellZ, 0);
    }

    static BlockPos candidate(long seed, long cellX, long cellZ, int attempt) {
        long mixed = mix(seed ^ 0x6E6574686572486FL ^ mix(cellX * 0x9E3779B97F4A7C15L)
                ^ mix(cellZ * 0xC2B2AE3D27D4EB4FL) ^ mix((long)attempt * 0x165667B19E3779F9L));
        int offsetX = (int)Long.remainderUnsigned(mixed, CELL_BLOCKS);
        int offsetZ = (int)Long.remainderUnsigned(mix(mixed ^ 0xD6E8FEB86659FD93L), CELL_BLOCKS);
        int x = Math.toIntExact(Math.addExact(Math.multiplyExact(cellX, CELL_BLOCKS), offsetX));
        int z = Math.toIntExact(Math.addExact(Math.multiplyExact(cellZ, CELL_BLOCKS), offsetZ));
        return new BlockPos(x, SHAFT_MIN_Y, z);
    }

    static long mix(long value) {
        value = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
        value = (value ^ (value >>> 27)) * 0x94d049bb133111ebL;
        return value ^ (value >>> 31);
    }
}
