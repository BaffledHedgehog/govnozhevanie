package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.govnoshevanie2.probe.OrdinarySkyFrameCapture;
import dev.govnoshevanie2.probe.VoxySparseBiomeEvidence;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.CloudStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Proves far sky-block surfaces render from Voxy LOD after their vanilla chunks unload. */
public final class VoxySkyClientProbe implements ClientModInitializer {
    private static final Path WORK = Path.of(System.getProperty("gv2.voxySkyWork"));
    private static final int CLOUD_RANGE = Integer.getInteger("gv2.voxySkyCloudRange",128);
    private static final boolean CLOUDS = Boolean.getBoolean("gv2.voxySkyClouds");
    private static final double TARGET_Y = CLOUDS ? 241.5 : 281.5;
    private static final float VIEW_PITCH = CLOUDS ? -27.0f : 0.0f;
    private static final int[] PANEL_X = {-72, -24, 24, 72};
    private static final int PANEL_Z = 252;
    private static final int[] REFERENCE_X = {-16, -5, 6, 15};
    private static final int[] REFERENCE_Z = {60, 62, 56, 51};
    private static final List<String> PANEL_IDS = List.of("day_sky_block", "night_sky_block", "sky_block", "end_sky_block");
    private final List<Map<String, Object>> visits = new ArrayList<>();
    private final List<Map<String, Object>> lodEvidence = new ArrayList<>();
    private final Map<String, Map<String, Object>> cameras = new LinkedHashMap<>();
    private Minecraft minecraft;
    private String phase = "";
    private int age, stage, settleTicks, phaseWait;
    private boolean capturePending, capturingOff;
    private int offSettle;
    private String captureBase;
    private boolean completedReload;
    private CompletableFuture<Void> reload;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        System.out.println("[voxy-sky-client] waiting for distant-surface fixture");
    }

    private void tick(Minecraft client) {
        minecraft = client;
        if (client.player == null || client.level == null || client.gui.overlay() != null) return;
        try {
            if (++age > 12_000) throw new AssertionError("Voxy sky client timeout in phase " + phase);
            String next = readPhase();
            if (next.equals("failed")) throw new AssertionError("server fixture failed");
            if (!next.equals(phase)) {
                phase = next; stage = settleTicks = phaseWait = 0;
                capturePending = false; capturingOff=false; offSettle=0; reload = null;
                if(CLOUD_RANGE<2||CLOUD_RANGE>128)throw new AssertionError("cloud range outside 2..128: "+CLOUD_RANGE);
                client.options.cloudRange().set(CLOUD_RANGE);
                if(CLOUDS)client.options.cloudStatus().set(CloudStatus.FANCY);
            }
            if (phase.equals("waiting")) return;
            if (!FabricLoader.getInstance().isModLoaded("voxy")
                    || !FabricLoader.getInstance().isModLoaded("govnoshevanie2-voxy-compat"))
                throw new AssertionError("Voxy and its compatibility mod must both load");
            if (Files.exists(WORK.resolve("server-result.json"))) {
                finish(client);
                return;
            }
            if (phase.equals("bare_day") || phase.equals("bare_night")) { bareReference(client); return; }
            if (phase.startsWith("visit_")) { visit(client); return; }
            if (phase.equals("native_day") || phase.equals("native_night")) { nativeReference(client); return; }
            if (phase.equals("references_cleared")) { referencesCleared(client); return; }
            if (phase.equals("lod_day") || phase.equals("lod_night")) { distantLod(client); return; }
        } catch (Throwable failure) { fail(client, failure); }
    }

    private void finish(Minecraft client) throws Exception {
        JsonObject server = JsonParser.parseString(Files.readString(WORK.resolve("server-result.json"))).getAsJsonObject();
        if (!server.get("passed").getAsBoolean()) throw new AssertionError("server cleanup failed: " + server);
        int sparseSeeded = VoxySparseBiomeEvidence.seeded.get();
        int sparseCompleted = VoxySparseBiomeEvidence.completed.get();
        int sparseNegativeNpes = VoxySparseBiomeEvidence.negativeControlNpes.get();
        if (sparseSeeded == 0 || sparseCompleted != sparseSeeded || sparseNegativeNpes != sparseSeeded)
            throw new AssertionError("sparse biome bake regression missing: seeded=" + sparseSeeded
                    + " completed=" + sparseCompleted + " negativeNpes=" + sparseNegativeNpes);
        JsonObject result = new JsonObject();
        result.addProperty("passed", visits.size() == 4 && cameras.size() == (CLOUDS?28:10)
                && lodEvidence.size() == 3 && completedReload);
        result.addProperty("voxy_mod_expected", "voxy-0.2.20-beta");
        result.addProperty("compat_mod_expected", "govnoshevanie2-voxy-compat");
        result.addProperty("voxy_loaded", true);
        result.addProperty("compat_loaded", true);
        result.addProperty("native_target_chunks_unloaded_for_lod_captures", true);
        result.addProperty("resource_pack_reloaded", completedReload);
        result.addProperty("sparse_biome_holes_seeded", sparseSeeded);
        result.addProperty("sparse_biome_bakes_completed", sparseCompleted);
        result.addProperty("unsafe_null_biome_control_npes", sparseNegativeNpes);
        result.add("visits", new Gson().toJsonTree(visits));
        result.add("lod_chunk_evidence", new Gson().toJsonTree(lodEvidence));
        result.add("camera_metadata", new Gson().toJsonTree(cameras));
        result.add("server_fixture", server);
        writeAtomically(WORK.resolve("client-result.json"), result.toString());
        client.stop();
    }

    private void visit(Minecraft client) throws Exception {
        int index = Integer.parseInt(phase.substring("visit_".length()));
        if (index < 0 || index >= PANEL_X.length) throw new AssertionError("invalid Voxy visit phase: " + phase);
        int cx = PANEL_X[index] >> 4, cz = PANEL_Z >> 4;
        var chunk = client.level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
        if (chunk == null) {
            phaseWait++;
            if (phaseWait > 300) throw new AssertionError("visit chunk never reached FULL: " + cx + "," + cz);
            return;
        }
        var panelPos = new BlockPos(PANEL_X[index], (int)TARGET_Y, PANEL_Z);
        String panelState = BuiltInRegistries.BLOCK.getKey(client.level.getBlockState(panelPos).getBlock()).toString();
        if (client.level.getBlockState(panelPos).isAir()) {
            if (++phaseWait > 300) throw new AssertionError("visited FULL chunk did not contain its marker panel: "
                    + panelPos + " = " + panelState);
            return;
        }
        if (stage == 0) {
            visits.add(Map.of("index", index, "chunk_x", cx, "chunk_z", cz,
                    "chunk_full", true, "panel", PANEL_IDS.get(index), "panel_state", panelState));
            stage = 1; settleTicks = 0;
        }
        if (stage == 1 && ++settleTicks >= 120) { stage = 2; command("visit_" + index + "_done"); }
    }

    private void nativeReference(Minecraft client) throws Exception {
        if (stage >= 2) return;
        if (!"minecraft:overworld".equals(client.level.dimension().identifier().toString()))
            throw new AssertionError("native reference in wrong dimension: " + client.level.dimension());
        for (int i = 0; i < PANEL_IDS.size(); i++) {
            int cx = REFERENCE_X[i] >> 4, cz = REFERENCE_Z[i] >> 4;
            if (client.level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false) == null) {
                if (++phaseWait > 200) throw new AssertionError("native reference chunk is not FULL: " + cx + "," + cz);
                return;
            }
            var pos = new BlockPos(REFERENCE_X[i], referenceY(i), REFERENCE_Z[i]);
            String actual = BuiltInRegistries.BLOCK.getKey(client.level.getBlockState(pos).getBlock()).toString();
            if (client.level.getBlockState(pos).isAir()) {
                if (++phaseWait > 200) throw new AssertionError("native marker panel missing: " + pos + " = " + actual);
                return;
            }
        }
        setView(client, 0, VIEW_PITCH);
        for (int i = 0; i < REFERENCE_X.length; i++) assertReferenceRay(client, i);
        if (++settleTicks < 35) return;
        if (!capturePending) {
            capturePending = true;
            capture(phase.equals("native_day") ? "voxy-native-day.png" : "voxy-native-night.png");
            return;
        }
        if (!captureComplete()) return;
        capturePending = false;
        stage = 2;
        command(phase.equals("native_day") ? "native_day_done" : "native_night_done");
    }

    private void referencesCleared(Minecraft client) throws Exception {
        setView(client, 0, VIEW_PITCH);
        for (int i = 0; i < REFERENCE_X.length; i++)
            for (int y = referenceY(i)-2; y < referenceY(i)+4; y++) for (int x = REFERENCE_X[i] - 3; x < REFERENCE_X[i] + 3; x++)
                if (!client.level.getBlockState(new BlockPos(x, y, REFERENCE_Z[i])).isAir()) {
                    if (++phaseWait > 200) throw new AssertionError("native reference panel was not removed at " + x + "," + y);
                    return;
                }
        if (++settleTicks >= 10) command("references_cleared_done");
    }

    private void assertReferenceRay(Minecraft client, int index) {
        var target = new BlockPos(REFERENCE_X[index], referenceY(index), REFERENCE_Z[index]);
        Vec3 camera = client.gameRenderer.mainCamera().position();
        BlockHitResult hit = client.level.clip(new ClipContext(camera, Vec3.atCenterOf(target),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, client.player));
        if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(target))
            throw new AssertionError("native reference ray missed its panel: " + target + " hit "
                    + hit.getType() + " at " + hit.getBlockPos());
    }

    private void distantLod(Minecraft client) throws Exception {
        if (stage >= 3) return;
        setView(client, 0, VIEW_PITCH);
        for (int i = 0; i < REFERENCE_X.length; i++)
            for (int y = referenceY(i)-2; y < referenceY(i)+4; y++) for (int x = REFERENCE_X[i] - 3; x < REFERENCE_X[i] + 3; x++)
            if (!client.level.getBlockState(new BlockPos(x, y, REFERENCE_Z[i])).isAir())
                throw new AssertionError("near reference panel could occlude LOD crop at " + x + "," + y);
        var unloaded = new ArrayList<String>();
        for (int i = 0; i < PANEL_X.length; i++) {
            int cx = PANEL_X[i] >> 4, cz = PANEL_Z >> 4;
            if (client.level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false) == null)
                unloaded.add(i + ":" + cx + "," + cz);
        }
        if (unloaded.size() != PANEL_X.length) {
            if (++phaseWait > 240) throw new AssertionError("distant target chunks remain FULL after return: " + unloaded);
            settleTicks = 0;
            return;
        }
        if (stage == 0 && !capturePending && settleTicks == 0)
            lodEvidence.add(Map.of("phase", phase, "all_panel_center_chunks_not_full", true,
                    "unloaded_chunks", List.copyOf(unloaded)));
        if (capturePending) {
            if (captureComplete()) {
                capturePending = false; stage++;
                if (phase.equals("lod_day") && stage == 1) {
                    reload = client.reloadResourcePacks(); settleTicks = 0; return;
                }
                if (phase.equals("lod_day") && stage == 2) {
                    stage = 3; command("lod_day_done"); return;
                }
                if (phase.equals("lod_night")) { stage = 3; command("lod_night_done"); return; }
            }
            return;
        }
        if (phase.equals("lod_day") && stage == 1) {
            if (reload == null || !reload.isDone()) return;
            reload.join();
            completedReload = true;
            if (++settleTicks < 60) return;
            lodEvidence.add(Map.of("phase", "lod_day_after_reload", "all_panel_center_chunks_not_full", true,
                    "unloaded_chunks", List.copyOf(unloaded)));
            capturePending = true;
            capture("voxy-lod-day-after-reload.png");
            return;
        }
        if (++settleTicks < 100) return;
        capturePending = true;
        if (phase.equals("lod_day")) capture("voxy-lod-day.png");
        else capture("voxy-lod-night.png");
    }

    private static int referenceY(int index) {
        double eye=151.62;
        return CLOUDS?(int)Math.round(eye+(TARGET_Y-eye)*(REFERENCE_Z[index]-1.0)/(PANEL_Z-1.0)-.5):281;
    }
    private void bareReference(Minecraft client) throws Exception {
        if(stage>=2)return;
        setView(client,0,VIEW_PITCH);
        if(++settleTicks<80)return;
        if(!capturePending){capturePending=true;capture("voxy-"+phase.replace('_','-')+".png");return;}
        if(!captureComplete())return;
        capturePending=false;stage=2;command(phase+"_done");
    }
    private boolean captureComplete() {
        if(offSettle>0){
            if(--offSettle==0)frameCapture(captureBase+"-clouds-off");
            return false;
        }
        if(!OrdinarySkyFrameCapture.complete())return false;
        if(CLOUDS&&!capturingOff){
            minecraft.options.cloudStatus().set(CloudStatus.OFF);
            capturingOff=true;offSettle=30;return false;
        }
        if(CLOUDS)minecraft.options.cloudStatus().set(CloudStatus.FANCY);
        capturingOff=false;return true;
    }
    private void setView(Minecraft client, float yaw, float pitch) {
        client.player.setYRot(yaw); client.player.yRotO = yaw;
        client.player.setXRot(pitch); client.player.xRotO = pitch;
    }
    private void capture(String name) {
        captureBase=name.endsWith(".png")?name.substring(0,name.length()-4):name;
        frameCapture(captureBase);
    }
    private void frameCapture(String name) {
        Vec3 pos = minecraft.gameRenderer.mainCamera().position();
        String base = name.endsWith(".png") ? name.substring(0, name.length() - 4) : name;
        Map<String, Object> metadata = Map.of("x", pos.x, "y", pos.y, "z", pos.z,
                "yaw", minecraft.gameRenderer.mainCamera().yRot(),
                "pitch", minecraft.gameRenderer.mainCamera().xRot(),
                "fov", minecraft.gameRenderer.mainCamera().getFov(),
                "cloud_status",minecraft.options.cloudStatus().get().name(),
                "cloud_range_chunks",minecraft.options.cloudRange().get(),
                "game_time",minecraft.level.getGameTime());
        cameras.put(base + "-before.png", metadata);
        cameras.put(base + "-after.png", metadata);
        OrdinarySkyFrameCapture.begin(base);
    }
    private String readPhase() {
        try { return JsonParser.parseString(Files.readString(WORK.resolve("phase.json"))).getAsJsonObject()
                .get("phase").getAsString(); }
        catch (Exception ignored) { return "waiting"; }
    }
    private void command(String value) throws Exception { writeAtomically(WORK.resolve("command.txt"), value); }
    private static void writeAtomically(Path target, String value) throws Exception {
        Path temp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.writeString(temp, value);
        Files.move(temp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }
    private void fail(Minecraft client, Throwable failure) {
        try {
            JsonObject result = new JsonObject(); result.addProperty("passed", false);
            result.addProperty("reason", failure.toString()); result.add("visits", new Gson().toJsonTree(visits));
            writeAtomically(WORK.resolve("client-result.json"), result.toString());
            writeAtomically(WORK.resolve("command.txt"), "fail");
        } catch (Exception ignored) {}
        System.err.println("[voxy-sky-client] failed: " + failure);
        client.stop();
    }
}
