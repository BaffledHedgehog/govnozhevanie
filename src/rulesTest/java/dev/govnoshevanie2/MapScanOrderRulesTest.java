package dev.govnoshevanie2;

final class MapScanOrderRulesTest {
    static void run() {
        int[] coordinates = {0, 1, 36, 63, 64, 126, 127};
        for (int x : coordinates) for (int z : coordinates) {
            int origin = x | z << 7, count = 0, previous = -1;
            boolean[] seen = new boolean[MapScanOrder.PIXELS];
            require(MapScanOrder.pixel(0, origin) == origin, "first pixel must contain scanner");
            for (int i = 0; i < MapScanOrder.LENGTH; i++) {
                int pixel = MapScanOrder.pixel(i, origin);
                if (pixel < 0) continue;
                require(!seen[pixel], "duplicate pixel"); seen[pixel] = true; count++;
                int dx = (pixel & 127) - x, dz = (pixel >> 7) - z, radius = dx * dx + dz * dz;
                require(radius >= previous, "radial order moved backwards"); previous = radius;
            }
            require(count == 16384, "map boundary dropped pixels");
        }
        for (int scale : new int[]{1, 2, 4, 8, 16}) {
            require(MapScanOrder.origin(-1000, -1000, scale) == 64, "negative map center");
            require(MapScanOrder.origin(-1001, -1000, scale) == 63, "negative pixel uses floor division");
            require(MapScanOrder.origin(-1000 + 63 * scale, -1000, scale) == 127, "right edge");
            require(MapScanOrder.origin(-1000 - 64 * scale, -1000, scale) == 0, "left edge");
            require(MapScanOrder.origin(-1000 - 65 * scale, -1000, scale) == 0, "overlapping chunk clips to nearest map edge");
        }
        System.out.println("MapScanOrderRulesTest PASS: 49 origins, complete unique radial coverage, corners, negative coordinates and all map scales.");
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
