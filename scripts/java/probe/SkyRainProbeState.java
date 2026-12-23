package dev.govnoshevanie2.probe;

import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.state.level.WeatherRenderState;

/** Private rain fixture controls: weather/fog stay rainy when only geometry is hidden. */
public final class SkyRainProbeState {
    public static final boolean ENABLED = Boolean.getBoolean("gv2.skyBlockRain");
    public static boolean visible;
    public static int sample;
    private static final long[] CLOCKS = {706515L, 706518L, 706522L, 706528L};
    private static final Map<String, Object> captures = new LinkedHashMap<>();
    private static Map<String, Object> last;
    private SkyRainProbeState() {}
    public static long clock() { return CLOCKS[sample]; }
    public static void extracted(ClientLevel level, WeatherRenderState state) {
        if (!ENABLED) return;
        last = Map.of("rain_columns", state.rainColumns.size(), "snow_columns", state.snowColumns.size(),
                "intensity", state.intensity, "geometry_visible", visible,
                "animation_clock", clock(), "partial_tick", 0,
                "actual_game_time", level.getGameTime());
        if (!visible) { state.rainColumns.clear(); state.snowColumns.clear(); }
    }
    public static void capture() {
        String name = OrdinarySkyFrameCapture.sceneCaptureName();
        if (ENABLED && name != null && last != null) captures.put(name, last);
    }
    public static Map<String, Object> captures() { return Map.copyOf(captures); }
}
