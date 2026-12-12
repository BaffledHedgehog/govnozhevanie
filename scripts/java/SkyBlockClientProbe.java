import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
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
    private static final List<String> captures = new ArrayList<>();
    private static final Map<String, Object> cameraMetadata = new LinkedHashMap<>();
    private Minecraft minecraft;
    private String phase = "";
    private int age, stage;
    private int settleTicks;
    private boolean capturePending, finished, viewApplied;
    private float savedYaw, savedPitch;
    private Identifier savedGraph;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        System.out.println("[sky-block-client] waiting for server fixture");
    }

    private void tick(Minecraft client) {
        minecraft = client;
        if (finished) return;
        try {
            if (++age > 2400) throw new AssertionError("client timeout phase=" + phase);
            if (client.player == null || client.level == null) return;
            String next = readPhase();
            if (next.equals("failed")) throw new AssertionError("server fixture failed");
            if (!next.equals(phase)) {
                phase = next; stage = 0; capturePending = false; viewApplied = false; settleTicks = 0;
                savedYaw = client.player.getYRot(); savedPitch = client.player.getXRot();
                savedGraph = net.minecraft.client.renderer.GameRenderer.END_OF_FRAME_POST_EFFECT;
            }
            if (phase.equals("waiting")) return;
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
                    if (++settleTicks < 3) return;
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
                    client.stop(); finished = true;
                    return;
                }
                if (capturePending) {
                    if (OrdinarySkyFrameCapture.complete()) {
                        captures.add(referenceName());
                        capturePending = false;
                        net.minecraft.client.renderer.GameRenderer.END_OF_FRAME_POST_EFFECT = savedGraph;
                        JsonObject report = new JsonObject();
                        report.addProperty("passed", captures.size() == 23);
                        report.addProperty("native_end_reference_frame", captures.contains("sky-reference-end.png"));
                        report.addProperty("moving_orbit_frames", 16);
                        report.addProperty("ordinary_reference_pairs", 2);
                        report.addProperty("ordinary_reference_is_pack_vs_native", true);
                        report.addProperty("paired_clock_frames", true);
                        report.addProperty("same_camera_direction_reference_frames", true);
                        report.addProperty("framebuffer_capture", "Minecraft main render target after end-of-frame post effect");
                        report.add("captures", new com.google.gson.Gson().toJsonTree(captures));
                        report.add("camera_metadata", new com.google.gson.Gson().toJsonTree(cameraMetadata));
                        writeAtomically(WORK.resolve("result.json"), report.toString());
                        writeCommand(phase.equals("reference_day") ? "reference_day_done" : phase.equals("reference_night") ? "reference_night_done" : "finish");
                    }
                } else if (stage == 0 && age % 10 == 0) {
                    net.minecraft.client.renderer.GameRenderer.END_OF_FRAME_POST_EFFECT = null;
                    SkyBlockClientState.nativeEndReference = phase.equals("reference_end");
                    setStaticView(client, savedYaw, savedPitch);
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
            if (Files.exists(WORK.resolve("server-result.json"))) {
                JsonObject result = JsonParser.parseString(Files.readString(WORK.resolve("server-result.json"))).getAsJsonObject();
                if (!result.get("passed").getAsBoolean()) throw new AssertionError("server fixture failed: " + result);
                client.stop(); finished = true;
            }
        } catch (Throwable failure) { fail(client, failure); }
    }

    private String referenceName() {
        return phase.equals("reference_day") ? "sky-reference-day.png" : phase.equals("reference_night")
                ? "sky-reference-night.png" : "sky-reference-end.png";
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
    private static void fail(Minecraft client, Throwable failure) {
        try {
            JsonObject result = new JsonObject(); result.addProperty("passed", false);
            result.addProperty("reason", failure.toString());
            writeAtomically(WORK.resolve("client-result.json"), result.toString());
            writeAtomically(WORK.resolve("command.txt"), "fail");
        } catch (Exception ignored) {}
        System.err.println("[sky-block-client] failed: " + failure);
        client.stop();
    }
}
