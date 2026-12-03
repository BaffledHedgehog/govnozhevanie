package dev.govnoshevanie2;

import java.util.Arrays;

/** One shared radial offset table for every scanner position, without per-machine sorted arrays. */
final class MapScanOrder {
    static final int PIXELS = 128 * 128;
    static final int SCAN_LIMIT = 4096, LOOKAHEAD_PIXELS = 240;
    private static final int WIDTH = 255, RADIUS = 127;
    private static final short[] OFFSETS = offsets();
    static final int LENGTH = OFFSETS.length;
    private MapScanOrder() {}

    static int origin(int block, int center, int scale) {
        return Math.clamp(64 + Math.floorDiv(block - center, scale), 0, 127);
    }

    /** Returns -1 when this radial offset falls outside the map. */
    static int pixel(int index, int origin) {
        int offset = Short.toUnsignedInt(OFFSETS[index]);
        int x = (origin & 127) + offset % WIDTH - RADIUS;
        int z = (origin >> 7) + offset / WIDTH - RADIUS;
        return x < 0 || x > 127 || z < 0 || z > 127 ? -1 : x | z << 7;
    }

    private static short[] offsets() {
        int[] sorted = new int[WIDTH * WIDTH];
        for (int z = -RADIUS; z <= RADIUS; z++) for (int x = -RADIUS; x <= RADIUS; x++) {
            int index = (z + RADIUS) * WIDTH + x + RADIUS;
            sorted[index] = ((x * x + z * z) << 16) | index;
        }
        Arrays.sort(sorted);
        short[] result = new short[sorted.length];
        for (int i = 0; i < sorted.length; i++) result[i] = (short) sorted[i];
        return result;
    }
}
