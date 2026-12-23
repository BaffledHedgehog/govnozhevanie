package dev.govnoshevanie2.probe;

import net.minecraft.client.CloudStatus;
import net.minecraft.client.renderer.state.OptionsRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;
import java.util.Map;

/** Independent native render arguments, captured before the framebuffer post effect. */
public final class SkyCloudProbeState {
    private static Map<String, Object> frame = new LinkedHashMap<>();
    private static final Map<String, Map<String, Object>> CAPTURES = new LinkedHashMap<>();
    private static long prepareCalls;
    private SkyCloudProbeState() {}

    public static void extracted(LevelRenderState level, OptionsRenderState options) {
        frame = new LinkedHashMap<>();
        frame.put("extracted_height", finite(level.cloudHeight));
        frame.put("extracted_status", options.cloudStatus.name());
        frame.put("extracted_game_time", level.gameTime);
        frame.put("extracted_partial_tick", level.worldPartialTicks);
        frame.put("extracted_camera_y", level.cameraRenderState.pos.y);
        frame.put("native_prepare_called", false);
    }

    public static void prepared(int color, CloudStatus status, float height, int range,
                                Vec3 camera, long gameTime, float partialTick) {
        prepareCalls++;
        frame.put("native_prepare_called", true);
        frame.put("native_height", finite(height));
        frame.put("native_status", status.name());
        frame.put("native_game_time", gameTime);
        frame.put("native_partial_tick", partialTick);
        frame.put("native_range_chunks", range);
        frame.put("native_color", color);
        frame.put("native_camera_x", camera.x);
        frame.put("native_camera_y", camera.y);
        frame.put("native_camera_z", camera.z);
        frame.put("native_height_above_camera", Double.isFinite(height - camera.y) ? height - camera.y : "non_finite");
        frame.put("native_prepare_calls", prepareCalls);
    }

    public static void capture() {
        var name = OrdinarySkyFrameCapture.sceneCaptureName();
        if (name != null && CAPTURES.size() < 128) CAPTURES.putIfAbsent(name, Map.copyOf(frame));
    }

    public static Map<String, Map<String, Object>> captures() { return Map.copyOf(CAPTURES); }
    private static Object finite(float value) { return Float.isFinite(value) ? value : "non_finite"; }
}
