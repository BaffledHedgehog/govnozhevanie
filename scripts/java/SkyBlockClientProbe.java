import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.CloudStatus;
import net.minecraft.resources.Identifier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import dev.govnoshevanie2.probe.OrdinarySkyFrameCapture;
import dev.govnoshevanie2.probe.SkyBlockClientState;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Captures the same real-client scene while slowly orbiting its view direction. */
public final class SkyBlockClientProbe implements ClientModInitializer {
    private static final Path WORK = Path.of(System.getProperty("gv2.skyBlockWork"));
    private static final boolean SHIELD_TEST = Boolean.getBoolean("gv2.skyBlockShield");
    private static final boolean MAP_TEST = Boolean.getBoolean("gv2.skyBlockMap");
    private static final boolean CLOUDS_TEST = Boolean.getBoolean("gv2.skyBlockClouds");
    private static final boolean ANGULAR_TEST = SHIELD_TEST || MAP_TEST;
    private static final int ANGLE_COUNT = 24;
    private static final List<String> captures = new ArrayList<>();
    private static final Map<String, Object> cameraMetadata = new LinkedHashMap<>();
    private Minecraft minecraft;
    private String phase = "";
    private int age, stage;
    private int settleTicks;
    private int netherReadyWait;
    private final Map<String, Object> netherFixtureChecks = new LinkedHashMap<>();
    private boolean capturePending, finished, viewApplied;
    private float savedYaw, savedPitch;
    private float fixtureYaw, fixturePitch;
    private boolean fixturePoseSaved;
    private Identifier savedGraph;
    private CloudStatus savedCloudStatus;
    private boolean cloudStatusSet;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        System.out.println("[sky-block-client] waiting for server fixture");
    }

    private void tick(Minecraft client) {
        minecraft = client;
        if (finished) return;
        try {
            if (CLOUDS_TEST && !cloudStatusSet) {
                savedCloudStatus = client.options.cloudStatus().get();
                client.options.cloudStatus().set(CloudStatus.FANCY);
                cloudStatusSet = true;
            }
            if (++age > 2400) throw new AssertionError("client timeout phase=" + phase);
            if (client.player == null || client.level == null) return;
            if (client.gui.overlay() != null) return;
            // The first client ticks can precede extraction of the new camera
            // after login/teleport. Never record old spawn coordinates or FOV=0
            // as metadata for a later framebuffer capture.
            var renderedCamera=client.gameRenderer.mainCamera();
            if(renderedCamera.getFov()<20
                    || renderedCamera.position().distanceToSqr(client.player.getEyePosition())>.0025
                    || Math.abs(net.minecraft.util.Mth.wrapDegrees(renderedCamera.yRot()-client.player.getYRot()))>.1
                    || Math.abs(renderedCamera.xRot()-client.player.getXRot())>.1)return;
            if (ANGULAR_TEST) {
                client.player.setNoGravity(true);
                client.player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            }
            String next = readPhase();
            if (next.equals("failed")) throw new AssertionError("server fixture failed");
            if (!next.equals(phase)) {
                phase = next; stage = 0; capturePending = false; viewApplied = false; settleTicks = 0;
                netherReadyWait = 0;
                savedYaw = client.player.getYRot(); savedPitch = client.player.getXRot();
                if (phase.equals("day_pair") && !fixturePoseSaved) {
                    fixtureYaw = savedYaw; fixturePitch = savedPitch; fixturePoseSaved = true;
                }
                savedGraph = net.minecraft.client.renderer.GameRenderer.END_OF_FRAME_POST_EFFECT;
            }
            if (phase.equals("waiting")) return;
            if (phase.equals("cloud_warmup") || phase.equals("cloud_phase_warmup")) {
                if (++settleTicks == 40) writeCommand(phase.equals("cloud_warmup")
                        ? "cloud_warmup_done" : "cloud_phase_ready");
                return;
            }
            if (phase.equals("night_angles")) {
                if (capturePending) {
                    if (OrdinarySkyFrameCapture.complete()) {
                        captures.add(angleCaptureName(stage) + "-before.png");
                        captures.add(angleCaptureName(stage) + "-after.png");
                        capturePending = false;
                        stage++;
                        viewApplied = false;
                        if (stage == ANGLE_COUNT) writeCommand("night_angles_done");
                    }
                    return;
                }
                if (stage < ANGLE_COUNT) {
                    net.minecraft.client.renderer.GameRenderer.END_OF_FRAME_POST_EFFECT = savedGraph;
                    int yawStep = stage % 8;
                    float[] pitches = {-60.0f, 0.0f, 60.0f};
                    float yaw = fixtureYaw + yawStep * 45.0f;
                    float pitch = pitches[stage / 8];
                    if (!viewApplied) {
                        setStaticView(client, yaw, pitch);
                        viewApplied = true;
                        settleTicks = 0;
                        return;
                    }
                    if (++settleTicks < 3) return;
                    beginPair(angleCaptureName(stage));
                    capturePending = true;
                }
                return;
            }
            if (phase.equals("day_pair") || phase.equals("night_pair")) {
                if (capturePending) {
                    if (OrdinarySkyFrameCapture.complete()) {
                        String stem = phase.equals("day_pair") ? "day" : "night";
                        captures.add(captureName(stem, stage));
                        capturePending = false;
                        stage++;
                        viewApplied = false;
                        if (stage == 1) net.minecraft.client.renderer.GameRenderer.END_OF_FRAME_POST_EFFECT = savedGraph;
                        if (stage == 10) writeCommand(stem + "_done");
                    }
                    return;
                }
                if (stage < 10) {
                    if (stage == 0) net.minecraft.client.renderer.GameRenderer.END_OF_FRAME_POST_EFFECT = null;
                    else net.minecraft.client.renderer.GameRenderer.END_OF_FRAME_POST_EFFECT = savedGraph;
                    // Seven gently stepped views plus a return to the opening direction expose seams,
                    // edge tearing and temporal instability through the whole horizon sweep.
                    int orbit = stage - 2;
                    float yaw = stage < 2 || orbit == 7 ? savedYaw : savedYaw - 24f + orbit * 8f;
                    if (!viewApplied) {
                        setStaticView(client, yaw, savedPitch);
                        viewApplied = true;
                        settleTicks = 0;
                        return;
                    }
                    // Login/equipping animates a two-handed map through the view.
                    // Let the initial pose settle before comparing native/pack frames.
                    if (++settleTicks < (stage == 0 && phase.equals("day_pair") ? 40 : 3)) return;
                    String stem = phase.equals("day_pair") ? "day" : "night";
                    begin(captureName(stem, stage));
                    capturePending = true;
                }
                return;
            }
            if (phase.equals("reference_day") || phase.equals("reference_night") || phase.equals("reference_end")) {
                if (!capturePending && Files.exists(WORK.resolve("server-result.json"))) {
                    JsonObject result = JsonParser.parseString(Files.readString(WORK.resolve("server-result.json"))).getAsJsonObject();
                    if (!result.get("passed").getAsBoolean()) throw new AssertionError("server fixture failed: " + result);
                    restoreCloudStatus(client); client.stop(); finished = true;
                    return;
                }
                if (capturePending) {
                    if (OrdinarySkyFrameCapture.complete()) {
                        captures.add(referenceName());
                        capturePending = false;
                        net.minecraft.client.renderer.GameRenderer.END_OF_FRAME_POST_EFFECT = savedGraph;
                        JsonObject report = new JsonObject();
                        report.addProperty("passed", captures.size() == (CLOUDS_TEST ? 23 : 25) + (ANGULAR_TEST ? ANGLE_COUNT * 2 : 0)
                                && (!CLOUDS_TEST || client.options.cloudStatus().get() == CloudStatus.FANCY));
                        report.addProperty("native_end_reference_frame", captures.contains("sky-reference-end.png"));
                        report.addProperty("moving_orbit_frames", 16);
                        report.addProperty("shield_angle_frames", SHIELD_TEST ? ANGLE_COUNT : 0);
                        report.addProperty("map_angle_frames", MAP_TEST ? ANGLE_COUNT : 0);
                        report.addProperty("offhand_shield_active", SHIELD_TEST);
                        report.addProperty("filled_map_mainhand", MAP_TEST);
                        report.addProperty("cloud_status_fancy", !CLOUDS_TEST || client.options.cloudStatus().get() == CloudStatus.FANCY);
                        report.addProperty("ordinary_reference_pairs", 2);
                        report.addProperty("ordinary_reference_is_pack_vs_native", true);
                        report.addProperty("paired_clock_frames", true);
                        report.addProperty("same_camera_direction_reference_frames", true);
                        report.addProperty("framebuffer_capture", "Minecraft main render target after end-of-frame post effect");
                        report.add("captures", new com.google.gson.Gson().toJsonTree(captures));
                        report.add("camera_metadata", new com.google.gson.Gson().toJsonTree(cameraMetadata));
                        report.add("nether_fixture_checks", new com.google.gson.Gson().toJsonTree(netherFixtureChecks));
                        writeAtomically(WORK.resolve("result.json"), report.toString());
                        writeCommand(phase.equals("reference_day") ? "reference_day_done" : phase.equals("reference_night") ? "reference_night_done" : "finish");
                    }
                } else if (stage == 0 && age % 10 == 0) {
                    net.minecraft.client.renderer.GameRenderer.END_OF_FRAME_POST_EFFECT = null;
                    SkyBlockClientState.nativeEndReference = phase.equals("reference_end");
                    setStaticView(client, fixturePoseSaved ? fixtureYaw : savedYaw,
                            fixturePoseSaved ? fixturePitch : savedPitch);
                    viewApplied = true;
                    settleTicks = 0;
                    stage = 1;
                } else if (stage == 1 && viewApplied && ++settleTicks >= 3) {
                    begin(referenceName());
                    capturePending = true;
                    stage = 2;
                }
                return;
            }
            if (phase.equals("nether_day") || phase.equals("nether_night")) {
                String stem = phase.equals("nether_day") ? "nether-day" : "nether-night";
                if (capturePending) {
                    if (OrdinarySkyFrameCapture.complete()) {
                        captures.add(stem + ".png");
                        capturePending = false;
                        net.minecraft.client.renderer.GameRenderer.END_OF_FRAME_POST_EFFECT = savedGraph;
                        writeCommand(phase + "_done");
                    }
                    return;
                }
                if (stage == 0) {
                    String issue = netherSceneReadinessIssue(client);
                    if (issue != null) {
                        if (++netherReadyWait > 200)
                            throw new AssertionError("Nether fixture never became visible: " + issue);
                        return;
                    }
                    net.minecraft.client.renderer.GameRenderer.END_OF_FRAME_POST_EFFECT = savedGraph;
                    setStaticView(client, fixturePoseSaved ? fixtureYaw : savedYaw,
                            fixturePoseSaved ? fixturePitch : savedPitch);
                    stage = 1;
                    settleTicks = 0;
                    return;
                }
                String issue = netherSceneReadinessIssue(client);
                if (issue != null) {
                    if (++netherReadyWait > 200)
                        throw new AssertionError("Nether fixture became unavailable before capture: " + issue);
                    settleTicks = 0;
                    return;
                }
                if (++settleTicks >= 80) {
                    assertNetherPanelRay(client, new BlockPos(8, 100, 13));
                    assertNetherPanelRay(client, new BlockPos(10, 100, 13));
                    netherFixtureChecks.put(phase, Map.of("ready_wait_ticks", netherReadyWait,
                            "stable_mesh_wait_ticks", settleTicks, "dimension", "minecraft:the_nether",
                            "loaded_chunk", "0,0", "panels", List.of("night_sky_block", "sky_block"),
                            "camera_clear_to_both_panels", true));
                    begin(stem + ".png");
                    capturePending = true;
                }
                return;
            }
            if (Files.exists(WORK.resolve("server-result.json"))) {
                JsonObject result = JsonParser.parseString(Files.readString(WORK.resolve("server-result.json"))).getAsJsonObject();
                if (!result.get("passed").getAsBoolean()) throw new AssertionError("server fixture failed: " + result);
                restoreCloudStatus(client); client.stop(); finished = true;
            }
        } catch (Throwable failure) { fail(client, failure); }
    }

    private String referenceName() {
        return phase.equals("reference_day") ? "sky-reference-day.png" : phase.equals("reference_night")
                ? "sky-reference-night.png" : "sky-reference-end.png";
    }
    private void restoreCloudStatus(Minecraft client) {
        if (cloudStatusSet) {
            client.options.cloudStatus().set(savedCloudStatus);
            cloudStatusSet = false;
        }
    }
    private void setStaticView(Minecraft client, float yaw, float pitch) {
        client.player.setYRot(yaw);
        client.player.yRotO = yaw;
        client.player.setXRot(pitch);
        client.player.xRotO = pitch;
    }
    private void begin(String name) {
        var camera = minecraft.gameRenderer.mainCamera();
        var position = camera.position();
        cameraMetadata.put(name, Map.of("x", position.x, "y", position.y, "z", position.z,
                "yaw", camera.yRot(), "pitch", camera.xRot(), "fov", camera.getFov()));
        OrdinarySkyFrameCapture.beginAfter(name, () -> {});
    }
    private void beginPair(String name) {
        var camera = minecraft.gameRenderer.mainCamera();
        var position = camera.position();
        cameraMetadata.put(name, Map.of("x", position.x, "y", position.y, "z", position.z,
                "yaw", camera.yRot(), "pitch", camera.xRot(), "fov", camera.getFov()));
        OrdinarySkyFrameCapture.begin(name);
    }
    private String netherSceneReadinessIssue(Minecraft client) {
        if (!"minecraft:the_nether".equals(client.level.dimension().identifier().toString()))
            return "player is in " + client.level.dimension().identifier();
        Vec3 playerPosition = client.player.position();
        if (playerPosition.distanceToSqr(8.5, 97.0, 8.5) > 0.25)
            return "player position is " + playerPosition;
        if (client.level.getChunkSource().getChunk(0, 0, ChunkStatus.FULL, false) == null)
            return "Nether chunk 0,0 is not FULL on the client";
        var nightState = client.level.getBlockState(new BlockPos(8, 100, 13));
        if (nightState.isAir()) return "night panel has not arrived in the client chunk yet";
        var currentState = client.level.getBlockState(new BlockPos(10, 100, 13));
        if (currentState.isAir()) return "current-sky panel has not arrived in the client chunk yet";
        if (nightState.equals(currentState))
            return "both sky panels project to the same carrier state: " + nightState;
        netherFixtureChecks.put(phase + "_projected_panel_states", Map.of(
                "night", BuiltInRegistries.BLOCK.getKey(nightState.getBlock()) + " " + nightState,
                "current", BuiltInRegistries.BLOCK.getKey(currentState.getBlock()) + " " + currentState));
        return null;
    }
    private void assertNetherPanelRay(Minecraft client, BlockPos panel) {
        Vec3 camera = client.gameRenderer.mainCamera().position();
        Vec3 target = Vec3.atCenterOf(panel);
        BlockHitResult hit = client.level.clip(new ClipContext(camera, target,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, client.player));
        if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(panel))
            throw new AssertionError("Nether camera ray to panel " + panel + " hit "
                    + hit.getType() + " at " + hit.getBlockPos());
    }
    private static String angleCaptureName(int stage) { return String.format("night-angle-%02d", stage); }
    private static String captureName(String stem, int stage) {
        return stem + (stage == 0 ? "-native.png" : stage == 1 ? "-pack.png" : "-orbit-" + (stage - 2) + ".png");
    }
    private String readPhase() {
        try { return JsonParser.parseString(Files.readString(WORK.resolve("phase.json"))).getAsJsonObject()
                .get("phase").getAsString(); }
        catch (Exception ignored) { return "waiting"; }
    }
    private void writeCommand(String value) throws Exception { writeAtomically(WORK.resolve("command.txt"), value); }
    private static void writeAtomically(Path target, String value) throws Exception {
        Path temp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.writeString(temp, value);
        Files.move(temp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }
    private void fail(Minecraft client, Throwable failure) {
        try {
            JsonObject result = new JsonObject(); result.addProperty("passed", false);
            result.addProperty("reason", failure.toString());
            writeAtomically(WORK.resolve("client-result.json"), result.toString());
            writeAtomically(WORK.resolve("command.txt"), "fail");
        } catch (Exception ignored) {}
        restoreCloudStatus(client);
        System.err.println("[sky-block-client] failed: " + failure);
        client.stop();
    }
}
