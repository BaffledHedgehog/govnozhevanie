package dev.govnoshevanie2.cameraprobe;

import com.google.gson.GsonBuilder;
import dev.govnoshevanie2.probe.OrdinarySkyFrameCapture;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Rapid, API-driven camera turns paired around the real end-of-frame post graph. */
public final class PhantomCameraMotionClient implements ClientModInitializer {
    private static final float[][] VIEWS = {
            {0, -90}, {25, -85}, {-25, -75}, {55, -65}, {-55, -60}, {0, -90}
    };
    private static final float[][] BODY_OFFSETS = {
            {0, 0}, {10, 0}, {-10, 0}, {0, 0}, {-20, -5}, {0, 0}
    };
    private static final int[] ZOOM_FOV = {110, 70, 30, 10, 30, 110};
    private static final boolean ZOOM = Boolean.getBoolean("gv2.phantomCameraMotionZoom");
    private static final int BODY_KIND = Integer.getInteger("gv2.phantomCameraMotionBodyKind", 0);
    private final Path work = Path.of(System.getProperty("gv2.phantomCameraMotionWork"));
    private final List<String> captures = new ArrayList<>();
    private final List<Integer> fovValues = new ArrayList<>();
    private final List<Integer> requestedFovValues = new ArrayList<>();
    private final List<String> angles = new ArrayList<>();
    private int ticks, view, readyTicks;
    private boolean ready, waitingForPair, done;
    private Integer oldFov;
    private float bodyYaw, bodyPitch;

    @Override public void onInitializeClient() {
        if (ZOOM) System.setProperty("gv2.phantomZoomFovHits", "0");
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(Minecraft minecraft) {
        if (done) {
            // Let the server restore the player's live state before disconnect
            // triggers its final player-data save.
            if (Files.exists(work.resolve("server-result.json"))) minecraft.stop();
            return;
        }
        try {
            if (++ticks > 1800) throw new AssertionError("camera-motion client timed out");
            if (minecraft.player == null || minecraft.level == null || minecraft.gui.screen() != null
                    || minecraft.gui.overlay() != null) return;
            if (oldFov == null) oldFov = minecraft.options.fov().get();
            if (!ready) {
                if (!Files.exists(work.resolve("ready.txt"))) return;
                if (BODY_KIND != 0) {
                    String[] direction = Files.readString(work.resolve("ready.txt")).trim().split(",");
                    if (direction.length != 2) throw new IllegalStateException("missing celestial camera direction");
                    bodyYaw = Float.parseFloat(direction[0]);
                    bodyPitch = Float.parseFloat(direction[1]);
                }
                if (++readyTicks < 20) return; // Wait after server setup for the private glyphs to arrive.
                ready = true;
            }
            if (waitingForPair) {
                if (!OrdinarySkyFrameCapture.complete()) return;
                captures.add(OrdinarySkyFrameCapture.beforeName());
                captures.add(OrdinarySkyFrameCapture.afterName());
                waitingForPair = false;
                view++;
            }
            if (view >= VIEWS.length) {
                done = true;
                var result = new LinkedHashMap<String, Object>();
                result.put("error", null);
                result.put("views", VIEWS.length);
                result.put("angles_yaw_pitch", angles);
                result.put("paired_frames", captures);
                result.put("zoom", ZOOM);
                result.put("options_fov_values", fovValues);
                result.put("camera_fov_override_values", requestedFovValues);
                result.put("camera_fov_override_hits", Integer.getInteger("gv2.phantomZoomFovHits", 0));
                result.put("body_kind", BODY_KIND);
                result.put("body_anchor_yaw_pitch", BODY_KIND == 0 ? List.of() : List.of(bodyYaw, bodyPitch));
                restoreFov(minecraft);
                Files.writeString(work.resolve("result.json"),
                        new GsonBuilder().setPrettyPrinting().create().toJson(result));
                return;
            }
            float yaw, pitch;
            if (BODY_KIND == 0) {
                yaw = VIEWS[view][0];
                pitch = VIEWS[view][1];
            } else {
                yaw = bodyYaw + BODY_OFFSETS[view][0];
                pitch = bodyPitch + BODY_OFFSETS[view][1];
            }
            if (ZOOM) {
                minecraft.options.fov().set(ZOOM_FOV[view]);
                System.setProperty("gv2.phantomZoomFov", Integer.toString(ZOOM_FOV[view]));
                requestedFovValues.add(ZOOM_FOV[view]);
            }
            fovValues.add(minecraft.options.fov().get());
            angles.add(yaw + "," + pitch);
            minecraft.player.setYRot(yaw);
            minecraft.player.setXRot(pitch);
            minecraft.player.setOldRot();
            OrdinarySkyFrameCapture.begin(String.format("phantom-camera-motion-%02d", view));
            waitingForPair = true;
        } catch (Throwable failure) {
            finish(minecraft, failure.toString());
        }
    }

    private void finish(Minecraft minecraft, String error) {
        if (done) return;
        done = true;
        try {
            restoreFov(minecraft);
            Files.writeString(work.resolve("result.json"), new GsonBuilder().setPrettyPrinting().create()
                    .toJson(Map.of("error", error, "views_completed", view, "paired_frames", captures)));
        } catch (Exception writeFailure) { writeFailure.printStackTrace(); }
        minecraft.stop();
    }

    private void restoreFov(Minecraft minecraft) {
        System.clearProperty("gv2.phantomZoomFov");
        if (oldFov != null) {
            minecraft.options.fov().set(oldFov);
            oldFov = null;
        }
    }
}
