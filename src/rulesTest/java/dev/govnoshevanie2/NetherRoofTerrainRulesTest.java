package dev.govnoshevanie2;

final class NetherRoofTerrainRulesTest {
    static void run() {
        int maxY = 384;
        boolean foundTaper = false;
        for (int x = -256; x < 256; x++) for (int z = -256; z < 256; z++) {
            int surface = NetherRoofTerrainRules.surfaceY(0x1234ABCDL, x, z, maxY);
            require(surface == NetherRoofTerrainRules.surfaceY(0x1234ABCDL, x, z, maxY), "unstable roof surface");
            require(surface >= 128 && surface < maxY, "surface outside build bounds");
            boolean spike = NetherRoofTerrainRules.isSpikeColumn(0x1234ABCDL, x, z, maxY);
            int dynamic = NetherRoofTerrainRules.dynamicSurfaceY(0x1234ABCDL, x, z, 17, maxY, surface);
            if (spike) {
                foundTaper = true;
                require(dynamic == surface,
                        "dynamic wave moved a static spike column");
            } else {
                require(surface <= 127 + NetherRoofTerrainRules.NORMAL_MAX_ABOVE_ROOF,
                        "ordinary terrain exceeded 15 blocks above the roof");
                require(dynamic >= 128 && dynamic <= 127 + NetherRoofTerrainRules.NORMAL_MAX_ABOVE_ROOF,
                        "dynamic low terrain outside bounds");
            }
        }
        require(foundTaper, "expected a multiblock spike footprint");

        boolean foundCeilingPeak = false;
        for (int cx = -80; cx < 80 && !foundCeilingPeak; cx++) for (int cz = -80; cz < 80; cz++) {
            var spike = NetherRoofTerrainRules.spikeAtCell(0x1234ABCDL, cx, cz, maxY);
            if (spike == null || spike.height() < maxY - 1 - NetherRoofTerrainRules.ROOF_Y) continue;
            require(NetherRoofTerrainRules.surfaceY(0x1234ABCDL, spike.x(), spike.z(), maxY) == maxY - 1,
                    "ceiling spike did not reach world maximum");
            foundCeilingPeak = true;
            break;
        }
        require(foundCeilingPeak, "expected a rare ceiling-reaching spike");
        for (int x = -96; x <= 96; x += 16) for (int z = -96; z <= 96; z += 16) {
            int fixed = NetherRoofTerrainRules.surfaceY(73, x, z, maxY);
            int previous = NetherRoofTerrainRules.dynamicSurfaceY(73, x, z, 0, maxY, fixed);
            for (long phase = 1; phase <= 96; phase++) {
                int current = NetherRoofTerrainRules.dynamicSurfaceY(73, x, z, phase, maxY, fixed);
                require(Math.abs(current - previous) <= 1, "terrain phase moved more than one block");
                require(current == NetherRoofTerrainRules.dynamicSurfaceY(73, x, z, phase, maxY, fixed),
                        "phase was randomly reseeded");
                previous = current;
            }
        }
        require(NetherRoofTerrainRules.surfaceY(1, -1, -1, 140) < 140, "short build height overflow");
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
