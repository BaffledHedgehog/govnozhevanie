package dev.govnoshevanie2;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Display;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Vanilla-client visual and render-state probe for the miner laser item display. */
public final class MinerLaserClientProbe implements ClientModInitializer {
    private static final Vec3 CAMERA = new Vec3(-600.0, 305.0, 478.0);
    private static final BlockPos CORE_BLOCK = new BlockPos(-600, 308, 484);
    private static final BlockPos BLOCKER = new BlockPos(-600, 306, 480);
    private static final Vec3 CORE = center(-600, 308, 484);
    private static final Vec3 TARGET_1 = center(-602, 303, 485);
    private static final Vec3 TARGET_2 = center(-598, 303, 485);
    private static final Identifier MODEL = Identifier.fromNamespaceAndPath("govnoshevanie2", "miner_laser");
    private static final int MAX_TICKS = 1200;
    private final JsonArray samples = new JsonArray();
    private int ticks;
    private int target1Frames;
    private int stableTarget2Ticks;
    private int displayCount;
    private boolean target1Stable;
    private boolean transitionObserved;
    private boolean interpolationObserved;
    private boolean target2Stable;
    private boolean initialCaptureRequested;
    private boolean initialCaptureComplete;
    private boolean transitionCaptureRequested;
    private boolean transitionCaptureComplete;
    private boolean stopped;
    private boolean sourceCorrect;
    private boolean fullBright;
    private boolean noShadow;
    private boolean glowDisabled;
    private boolean depthBlockerPresent;
    private boolean cameraCorrect;
    private Vec3 lastSource;
    private Vec3 lastEndpoint;
    private float lastProgress;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        System.out.println("[miner-laser-client] waiting for fixture displays");
    }

    private void tick(Minecraft minecraft) {
        if (stopped) return;
        if (++ticks > MAX_TICKS) {
            finish(minecraft, false, "timeout");
            return;
        }
        ServerData server = minecraft.getCurrentServer();
        if (server != null && server.getResourcePackStatus() != ServerData.ServerPackStatus.ENABLED) {
            server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        }
        if (minecraft.player == null || minecraft.level == null || !minecraft.level.hasChunkAt(CORE_BLOCK)) return;
        if (minecraft.gui.screen() instanceof net.minecraft.client.gui.screens.PauseScreen) {
            minecraft.gui.setScreen(null);
        }

        minecraft.player.setYRot(0.0F);
        minecraft.player.setXRot(0.0F);
        if (!minecraft.player.getAbilities().flying) {
            minecraft.player.getAbilities().flying = true;
            minecraft.player.onUpdateAbilities();
        }
        cameraCorrect = minecraft.player.position().distanceTo(CAMERA) < 0.30
                && Math.abs(minecraft.player.getYRot()) < 1.0F
                && Math.abs(minecraft.player.getXRot()) < 1.0F
                && minecraft.player.getAbilities().flying;

        List<Display.ItemDisplay> displays = new ArrayList<>();
        for (var entity : minecraft.level.entitiesForRendering()) {
            if (!(entity instanceof Display.ItemDisplay display)) continue;
            var itemState = display.itemRenderState();
            if (itemState == null || !MODEL.equals(itemState.itemStack().get(DataComponents.ITEM_MODEL))) continue;
            displays.add(display);
        }
        if (displays.isEmpty()) return;
        displayCount = displays.size();
        var beam = displays.stream().min(Comparator.comparingDouble(display -> display.position().distanceToSqr(CORE)))
                .orElseThrow();
        var render = beam.renderState();
        if (render == null) return;

        float progress = beam.calculateInterpolationProgress(1.0F);
        var transform = render.transformation().get(progress);
        Vector3f endpointOffset = transform.getMatrix().transformPosition(new Vector3f(0.0F, 0.0F, 0.5F));
        Vec3 source = beam.position();
        Vec3 endpoint = source.add(endpointOffset.x(), endpointOffset.y(), endpointOffset.z());
        lastSource = source;
        lastEndpoint = endpoint;
        lastProgress = progress;
        sourceCorrect = source.distanceTo(CORE) < 0.08;
        fullBright = render.brightnessOverride() == net.minecraft.util.Brightness.FULL_BRIGHT.pack();
        noShadow = Math.abs(render.shadowRadius().get(progress)) < 0.001F
                && Math.abs(render.shadowStrength().get(progress)) < 0.001F;
        glowDisabled = !beam.isCurrentlyGlowing();
        depthBlockerPresent = minecraft.level.getBlockState(BLOCKER).is(Blocks.OBSIDIAN);

        boolean atTarget1 = sourceCorrect && endpoint.distanceTo(TARGET_1) < 0.12 && progress >= 0.999F;
        boolean atTarget2 = sourceCorrect && endpoint.distanceTo(TARGET_2) < 0.12 && progress >= 0.999F;
        if (ticks >= 140 && atTarget1) {
            target1Stable = true;
            if (++target1Frames >= 10 && !initialCaptureRequested) {
                initialCaptureRequested = true;
                capture(minecraft, "miner-laser-depth-occlusion.png", () -> initialCaptureComplete = true);
            }
        }

        boolean betweenTargets = sourceCorrect
                && endpoint.distanceTo(TARGET_1) > 0.12 && endpoint.distanceTo(TARGET_2) > 0.12
                && Math.abs(source.distanceTo(endpoint) - CORE.distanceTo(TARGET_1)) < 0.55;
        boolean interpolating = progress > 0.02F && progress < 0.98F;
        if (initialCaptureComplete && betweenTargets) {
            transitionObserved = true;
            interpolationObserved |= interpolating;
            if (!transitionCaptureRequested) {
                transitionCaptureRequested = true;
                capture(minecraft, "miner-laser-transition.png", () -> transitionCaptureComplete = true);
            }
        }

        if (atTarget2 && transitionObserved) {
            stableTarget2Ticks++;
            if (stableTarget2Ticks >= 5) target2Stable = true;
        } else stableTarget2Ticks = 0;

        if (samples.size() < 40 && (ticks >= 140 || betweenTargets || atTarget2)) {
            JsonObject sample = new JsonObject();
            sample.addProperty("tick", ticks);
            sample.add("source", vectorJson(source));
            sample.add("endpoint", vectorJson(endpoint));
            sample.addProperty("interpolation_progress", progress);
            sample.addProperty("target1_distance", endpoint.distanceTo(TARGET_1));
            sample.addProperty("target2_distance", endpoint.distanceTo(TARGET_2));
            samples.add(sample);
        }

        if (target2Stable && transitionCaptureComplete) finish(minecraft, allChecksPass(), "completed");
    }

    private boolean allChecksPass() {
        return target1Stable && transitionObserved && interpolationObserved && target2Stable
                && displayCount > 0 && sourceCorrect && fullBright && noShadow && glowDisabled
                && depthBlockerPresent && cameraCorrect
                && lastEndpoint != null && lastEndpoint.distanceTo(TARGET_2) < 0.12;
    }

    private void capture(Minecraft minecraft, String filename, Runnable complete) {
        Screenshot.grab(minecraft.gameDirectory, filename, minecraft.gameRenderer.mainRenderTarget(), 1,
                (Component result) -> minecraft.execute(() -> {
                    System.out.println("[miner-laser-client] screenshot " + filename + ": " + result.getString());
                    complete.run();
                }));
    }

    private void finish(Minecraft minecraft, boolean passed, String reason) {
        if (stopped) return;
        stopped = true;
        JsonObject result = new JsonObject();
        result.addProperty("passed", passed);
        result.addProperty("reason", reason);
        result.addProperty("client_ticks", ticks);
        result.addProperty("display_count", displayCount);
        result.addProperty("model", MODEL.toString());
        result.addProperty("source_matches_core_center", sourceCorrect);
        result.addProperty("camera_at_fixture_position_yaw_pitch_flying", cameraCorrect);
        result.addProperty("stable_target1_seen", target1Stable);
        result.addProperty("transition_seen", transitionObserved);
        result.addProperty("interpolation_progress_seen", interpolationObserved);
        result.addProperty("stable_target2_seen", target2Stable);
        result.addProperty("full_bright", fullBright);
        result.addProperty("shadow_disabled", noShadow);
        result.addProperty("glow_disabled", glowDisabled);
        result.addProperty("depth_blocker_present", depthBlockerPresent);
        result.add("camera_position", minecraft.player == null ? null : vectorJson(minecraft.player.position()));
        result.add("expected_camera_position", vectorJson(CAMERA));
        result.add("expected_source", vectorJson(CORE));
        result.add("expected_target1", vectorJson(TARGET_1));
        result.add("expected_target2", vectorJson(TARGET_2));
        if (lastSource != null) result.add("last_source", vectorJson(lastSource));
        if (lastEndpoint != null) result.add("last_endpoint", vectorJson(lastEndpoint));
        result.addProperty("last_interpolation_progress", lastProgress);
        result.addProperty("screenshots", "screenshots/miner-laser-depth-occlusion.png, screenshots/miner-laser-transition.png");
        result.add("samples", samples);
        System.out.println("GV2_MINER_LASER_CLIENT " + result);
        Screenshot.grab(minecraft.gameDirectory, "miner-laser-final.png", minecraft.gameRenderer.mainRenderTarget(), 1,
                (Component screenshotResult) -> minecraft.execute(() -> {
                    result.addProperty("final_screenshot", "screenshots/miner-laser-final.png");
                    result.addProperty("final_screenshot_result", screenshotResult.getString());
                    try {
                        Files.writeString(minecraft.gameDirectory.toPath().resolve("miner-laser-client-result.json"), result.toString());
                    } catch (Exception failure) {
                        failure.printStackTrace();
                    }
                    minecraft.stop();
                }));
    }

    private static Vec3 center(int x, int y, int z) { return new Vec3(x + 0.5, y + 0.5, z + 0.5); }

    private static JsonObject vectorJson(Vec3 value) {
        JsonObject json = new JsonObject();
        json.addProperty("x", value.x);
        json.addProperty("y", value.y);
        json.addProperty("z", value.z);
        return json;
    }
}
