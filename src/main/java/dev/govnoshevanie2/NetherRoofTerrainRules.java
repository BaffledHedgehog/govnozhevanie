package dev.govnoshevanie2;

/** Stateless, bounded-height surface selection for the Nether roof bedrock field. */
final class NetherRoofTerrainRules {
    static final int ROOF_Y = 127;
    static final int NORMAL_MAX_ABOVE_ROOF = 15;
    private static final int GRID_BLOCKS = 48, SPIKE_CELL_BLOCKS = 256, SPIKE_RADIUS_MAX = 8, PHASE_GRID = 48;

    private NetherRoofTerrainRules() {}

    /** Returns the top bedrock Y. Normal terrain stays within 15 blocks of the roof. */
    static int surfaceY(long seed, int x, int z, int maxY) {
        if (maxY <= ROOF_Y + 1) return maxY - 1;
        double broad = noise(seed ^ 0x4E65746865724C6FL, x, z, GRID_BLOCKS);
        double detail = noise(seed ^ 0x526F6F6654657272L, x, z, 17);
        int height = ROOF_Y + 1 + (int)Math.round(5.5 + broad * 5.0 + detail * 2.5);
        int top = Math.max(ROOF_Y + 1, Math.min(ROOF_Y + NORMAL_MAX_ABOVE_ROOF, Math.min(maxY - 1, height)));
        int baseX = Math.floorDiv(x, SPIKE_CELL_BLOCKS), baseZ = Math.floorDiv(z, SPIKE_CELL_BLOCKS);
        for (int cx = baseX - 1; cx <= baseX + 1; cx++) for (int cz = baseZ - 1; cz <= baseZ + 1; cz++) {
            Spike spike = spikeAtCell(seed, cx, cz, maxY);
            if (spike == null) continue;
            int dx = x - spike.x, dz = z - spike.z;
            double distance = Math.sqrt((double)dx * dx + (double)dz * dz);
            if (distance > spike.radius) continue;
            int spikeTop = ROOF_Y + (int)Math.ceil(spike.height * (spike.radius + 1.0 - distance)
                    / (spike.radius + 1.0));
            top = Math.max(top, Math.min(maxY - 1, spikeTop));
        }
        return top;
    }

    /** True across the whole taper so no part of a static spike moves with the hills. */
    static boolean isSpikeColumn(long seed, int x, int z, int maxY) {
        int baseX = Math.floorDiv(x, SPIKE_CELL_BLOCKS), baseZ = Math.floorDiv(z, SPIKE_CELL_BLOCKS);
        for (int cx = baseX - 1; cx <= baseX + 1; cx++) for (int cz = baseZ - 1; cz <= baseZ + 1; cz++) {
            Spike spike = spikeAtCell(seed, cx, cz, maxY);
            if (spike == null) continue;
            int dx = x - spike.x, dz = z - spike.z;
            if ((long)dx * dx + (long)dz * dz <= (long)spike.radius * spike.radius) return true;
        }
        return false;
    }

    static Spike spikeAtCell(long seed, int cellX, int cellZ, int maxY) {
        long hash = mix(seed ^ 0x5350494B45524F4FL ^ ((long)cellX * 0x9E3779B97F4A7C15L)
                ^ ((long)cellZ * 0xC2B2AE3D27D4EB4FL));
        if (Long.remainderUnsigned(hash, 8) != 0) return null;
        int x = cellX * SPIKE_CELL_BLOCKS + SPIKE_RADIUS_MAX
                + (int)Long.remainderUnsigned(mix(hash ^ 0xA0761D6478BD642FL), SPIKE_CELL_BLOCKS - 2L * SPIKE_RADIUS_MAX);
        int z = cellZ * SPIKE_CELL_BLOCKS + SPIKE_RADIUS_MAX
                + (int)Long.remainderUnsigned(mix(hash ^ 0xE7037ED1A0B428DBL), SPIKE_CELL_BLOCKS - 2L * SPIKE_RADIUS_MAX);
        int radius = 3 + (int)Long.remainderUnsigned(mix(hash ^ 0x8EBC6AF09C88C6E3L), 6);
        long heightHash = mix(hash ^ 0x589965CC75374CC3L);
        int height = Long.remainderUnsigned(heightHash, 16) == 0
                ? Math.max(1, maxY - 1 - ROOF_Y)
                : 20 + (int)Long.remainderUnsigned(heightHash >>> 1, 81);
        return new Spike(x, z, radius, Math.min(height, Math.max(1, maxY - 1 - ROOF_Y)));
    }

    record Spike(int x, int z, int radius, int height) {}

    /** Smooth time-varying low terrain; all spike columns retain their static heights. */
    static int dynamicSurfaceY(long seed, int x, int z, long phase, int maxY, int staticSurface) {
        if (staticSurface >= maxY - 1 || isSpikeColumn(seed, x, z, maxY)) return staticSurface;
        double wave = noise3(seed ^ 0x44594E414D49434CL, x, z, phase);
        int height = staticSurface + (int)Math.round(wave * 4.0);
        return Math.max(ROOF_Y + 1, Math.min(ROOF_Y + NORMAL_MAX_ABOVE_ROOF, height));
    }

    private static double noise3(long seed, int x, int z, long phase) {
        int gx = Math.floorDiv(x, 80), gz = Math.floorDiv(z, 80);
        long gt = Math.floorDiv(phase, PHASE_GRID);
        double fx = smooth(Math.floorMod(x, 80) / 80.0), fz = smooth(Math.floorMod(z, 80) / 80.0);
        double ft = smooth(Math.floorMod(phase, PHASE_GRID) / (double)PHASE_GRID);
        return lerp(lerp2(seed, gx, gz, gt, fx, fz), lerp2(seed, gx, gz, gt + 1, fx, fz), ft);
    }

    private static double lerp2(long seed, int gx, int gz, long gt, double fx, double fz) {
        double a = value3(seed, gx, gz, gt), b = value3(seed, gx + 1, gz, gt);
        double c = value3(seed, gx, gz + 1, gt), d = value3(seed, gx + 1, gz + 1, gt);
        return lerp(lerp(a, b, fx), lerp(c, d, fx), fz);
    }

    private static double value3(long seed, int x, int z, long phase) {
        long hash = mix(seed ^ ((long)x * 0x9E3779B97F4A7C15L)
                ^ ((long)z * 0xC2B2AE3D27D4EB4FL) ^ (phase * 0x165667B19E3779F9L));
        return (Long.remainderUnsigned(hash, 2_000_001L) / 1_000_000.0) - 1.0;
    }

    private static double noise(long seed, int x, int z, int spacing) {
        int gx = Math.floorDiv(x, spacing), gz = Math.floorDiv(z, spacing);
        double fx = smooth(Math.floorMod(x, spacing) / (double)spacing);
        double fz = smooth(Math.floorMod(z, spacing) / (double)spacing);
        double a = value(seed, gx, gz), b = value(seed, gx + 1, gz);
        double c = value(seed, gx, gz + 1), d = value(seed, gx + 1, gz + 1);
        return lerp(lerp(a, b, fx), lerp(c, d, fx), fz);
    }

    private static double value(long seed, int x, int z) {
        long hash = mix(seed ^ ((long)x * 0x9E3779B97F4A7C15L) ^ ((long)z * 0xC2B2AE3D27D4EB4FL));
        return (Long.remainderUnsigned(hash, 2_000_001L) / 1_000_000.0) - 1.0;
    }

    private static double smooth(double value) { return value * value * (3.0 - 2.0 * value); }
    private static double lerp(double a, double b, double t) { return a + (b - a) * t; }
    private static long mix(long value) {
        value = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
        value = (value ^ (value >>> 27)) * 0x94d049bb133111ebL;
        return value ^ (value >>> 31);
    }
}
