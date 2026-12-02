package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.renderer.GameRenderer;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.level.Level;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.zip.ZipFile;

/** Captures the same End view with the server pack pipeline on and off. */
public final class EndSkyComparisonClientProbe implements ClientModInitializer {
    private static final String DISABLE_FLAG = "gv2.endSky.disableEndOfFrame";
    private static final Identifier NATIVE_END_OF_FRAME = Identifier.withDefaultNamespace("end_of_frame");
    private static final Identifier DEPTH_ALPHA_DEBUG = Identifier.fromNamespaceAndPath("gv2_end_sky_probe", "depth_alpha_debug");
    private static final Identifier IDENTITY_DEBUG = Identifier.fromNamespaceAndPath("gv2_end_sky_probe", "identity_debug");
    private static final Identifier EXTRACT_DEBUG = Identifier.fromNamespaceAndPath("gv2_end_sky_probe", "extract_debug");
    private static final Identifier END_SKY = Identifier.withDefaultNamespace("textures/environment/end_sky.png");
    private static final Identifier END_SKY_VERTEX = Identifier.withDefaultNamespace("shaders/core/position_tex_color.vsh");
    private static final Identifier END_SKY_FRAGMENT = Identifier.withDefaultNamespace("shaders/core/position_tex_color.fsh");
    private static final Identifier ENTITY_FRAGMENT = Identifier.withDefaultNamespace("shaders/core/entity.fsh");
    private static final Identifier ITEM_FRAGMENT = Identifier.withDefaultNamespace("shaders/core/item.fsh");
    private final Map<String, Object> result = new LinkedHashMap<>();
    private Path work;
    private int ticks, stage, stableTicks;
    private boolean authenticated, clientReady, done, guiHidden;
    private volatile boolean activeShotDone, baselineShotDone, debugShotDone;
    private long capturedClock;
    private String capturedPosition;
    private String capturedRotation;
    private Map<String, Object> nativeAssets;

    @Override public void onInitializeClient() { ClientTickEvents.END_CLIENT_TICK.register(this::tick); }

    private void tick(Minecraft mc) {
        if (done) return;
        if (++ticks > 1200) { finish(mc, "FAIL", "timeout at stage " + stage); return; }
        if (work == null) work = mc.gameDirectory.toPath().getParent();
        var server = mc.getCurrentServer();
        if (server != null) server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if (mc.player == null || mc.level == null || mc.gui.screen() != null || mc.gui.overlay() != null) {
            stableTicks = 0;
            return;
        }
        if (!authenticated) {
            mc.player.connection.sendCommand("register gv2-isolated-render gv2-isolated-render");
            mc.player.connection.sendCommand("login gv2-isolated-render");
            authenticated = true;
            return;
        }
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        if (!guiHidden) {
            KeyMapping.click(InputConstants.getKey("key.keyboard.f1"));
            guiHidden = true;
        }
        mc.options.keyUp.setDown(false);
        mc.options.keyDown.setDown(false);
        mc.options.keyLeft.setDown(false);
        mc.options.keyRight.setDown(false);
        mc.options.keyShift.setDown(false);
        if (!clientReady) {
            try { Files.writeString(work.resolve("end-sky-client-ready"), "ready"); clientReady = true; }
            catch (Exception failure) { finish(mc, "FAIL", failure.toString()); return; }
        }
        if (stage == 10) {
            if (fresh("end-sky-server-restored")) finish(mc, "CAPTURED", "same-view End captures and depth/alpha probe saved");
            return;
        }
        if (mc.level.dimension() != Level.END) { stableTicks = 0; return; }
        mc.player.setYRot(0.0F);
        mc.player.setXRot(-30.0F);
        mc.player.setOldRot();
        stableTicks++;
        if (stage == 0) {
            if (!fresh("end-sky-end-ready") || stableTicks < 30) return;
            try {
                nativeAssets = compareResourceBytes(mc);
                capturedClock = mc.level.getOverworldClockTime();
                capturedPosition = mc.player.position().toString();
                capturedRotation = mc.player.getYRot() + "," + mc.player.getXRot();
                result.put("dimension", mc.level.dimension().identifier().toString());
                var dimensionType = mc.level.dimensionType();
                result.put("dimension_type_key", mc.level.dimensionTypeRegistration().unwrapKey()
                        .map(Object::toString).orElse("unkeyed"));
                result.put("dimension_skybox", dimensionType.skybox().getSerializedName());
                result.put("dimension_type_attributes", dimensionType.attributes().toString());
                result.put("dimension_has_skylight", dimensionType.hasSkyLight());
                result.put("dimension_has_ceiling", dimensionType.hasCeiling());
                result.put("dimension_ambient_light", dimensionType.ambientLight());
                var camera = mc.gameRenderer.mainCamera();
                result.put("camera_position", camera.position().toString());
                result.put("camera_block_position", camera.blockPosition().toString());
                result.put("camera_fluid_fog_type", camera.getFluidInCamera().toString());
                result.put("camera_detached", camera.isDetached());
                result.put("render_distance_chunks", mc.options.renderDistance().get());
                result.put("effective_render_distance_chunks", mc.options.getEffectiveRenderDistance());
                result.put("position", capturedPosition);
                result.put("rotation_yaw_pitch", capturedRotation);
                result.put("overworld_clock", capturedClock);
                result.put("post_effect_id", GameRenderer.END_OF_FRAME_POST_EFFECT.toString());
                var activeEffects = mc.gameRenderer.getAppliedPostEffects().stream().map(Identifier::toString).toList();
                result.put("applied_post_effects_allpack", activeEffects);
                if (!activeEffects.contains(GameRenderer.END_OF_FRAME_POST_EFFECT.toString())) {
                    throw new IllegalStateException("minecraft:end_of_frame is not active in the packed view");
                }
                result.put("assets", nativeAssets);
                result.put("end_of_frame_resource", inspectResource(mc,
                        Identifier.withDefaultNamespace("post_effect/end_of_frame.json")));
                Screenshot.grab(mc.gameDirectory, "end-sky-allpack.png", mc.gameRenderer.mainRenderTarget(), 1,
                        message -> activeShotDone = true);
                stage = 1;
            } catch (Throwable failure) { finish(mc, "FAIL", failure.toString()); }
            return;
        }
        if (stage == 1) {
            if (!activeShotDone) return;
            // The mixin removes only minecraft:end_of_frame from GameRenderer's effect list.
            System.setProperty(DISABLE_FLAG, "true");
            stage = 2;
            return;
        }
        if (stage == 2) {
            if (mc.level.getOverworldClockTime() != capturedClock
                    || !mc.player.position().toString().equals(capturedPosition)
                    || !(mc.player.getYRot() + "," + mc.player.getXRot()).equals(capturedRotation)) {
                System.clearProperty(DISABLE_FLAG);
                finish(mc, "FAIL", "view or time changed between captures");
                return;
            }
            var baselineEffects = mc.gameRenderer.getAppliedPostEffects().stream().map(Identifier::toString).toList();
            result.put("applied_post_effects_without_end_of_frame", baselineEffects);
            if (baselineEffects.contains(GameRenderer.END_OF_FRAME_POST_EFFECT.toString())) {
                System.clearProperty(DISABLE_FLAG);
                finish(mc, "FAIL", "test mixin did not remove the end-of-frame chain for baseline");
                return;
            }
            Screenshot.grab(mc.gameDirectory, "end-sky-no-end-of-frame.png", mc.gameRenderer.mainRenderTarget(), 1,
                    message -> baselineShotDone = true);
            stage = 3;
            return;
        }
        if (stage == 3 && baselineShotDone) {
            GameRenderer.END_OF_FRAME_POST_EFFECT = DEPTH_ALPHA_DEBUG;
            stage = 4;
            return;
        }
        if (stage == 4) {
            var applied = mc.gameRenderer.getAppliedPostEffects().stream().map(Identifier::toString).toList();
            result.put("applied_post_effects_depth_alpha_debug", applied);
            if (!applied.contains(DEPTH_ALPHA_DEBUG.toString())) {
                finish(mc, "FAIL", "depth/alpha diagnostic post chain did not load");
                return;
            }
            Screenshot.grab(mc.gameDirectory, "end-sky-depth-alpha-debug.png", mc.gameRenderer.mainRenderTarget(), 1,
                    message -> debugShotDone = true);
            stage = 5;
            return;
        }
        if (stage == 5 && debugShotDone) {
            try {
                result.put("depth_alpha_debug", analyzeDebugImages(
                        mc.gameDirectory.toPath().resolve("screenshots/end-sky-no-end-of-frame.png"),
                        mc.gameDirectory.toPath().resolve("screenshots/end-sky-depth-alpha-debug.png")));
                GameRenderer.END_OF_FRAME_POST_EFFECT = IDENTITY_DEBUG;
                stage = 6;
                return;
            } catch (Throwable failure) { finish(mc, "FAIL", failure.toString()); }
        }
        if (stage == 6) {
            var applied = mc.gameRenderer.getAppliedPostEffects().stream().map(Identifier::toString).toList();
            if (!applied.contains(IDENTITY_DEBUG.toString())) {
                finish(mc, "FAIL", "identity diagnostic post chain did not load");
                return;
            }
            activeShotDone = false;
            Screenshot.grab(mc.gameDirectory, "end-sky-identity-debug.png", mc.gameRenderer.mainRenderTarget(), 1,
                    message -> activeShotDone = true);
            stage = 7;
            return;
        }
        if (stage == 7 && activeShotDone) {
            try {
                result.put("identity_comparison", analyzeIdentityImages(
                        mc.gameDirectory.toPath().resolve("screenshots/end-sky-no-end-of-frame.png"),
                        mc.gameDirectory.toPath().resolve("screenshots/end-sky-identity-debug.png")));
                GameRenderer.END_OF_FRAME_POST_EFFECT = EXTRACT_DEBUG;
                stage = 8;
                return;
            } catch (Throwable failure) { finish(mc, "FAIL", failure.toString()); }
        }
        if (stage == 8) {
            var applied = mc.gameRenderer.getAppliedPostEffects().stream().map(Identifier::toString).toList();
            if (!applied.contains(EXTRACT_DEBUG.toString())) {
                finish(mc, "FAIL", "extract-only diagnostic post chain did not load");
                return;
            }
            baselineShotDone = false;
            Screenshot.grab(mc.gameDirectory, "end-sky-extract-debug.png", mc.gameRenderer.mainRenderTarget(), 1,
                    message -> baselineShotDone = true);
            stage = 9;
            return;
        }
        if (stage == 9 && baselineShotDone) {
            try {
                result.put("extract_only", analyzeExtractImage(
                        mc.gameDirectory.toPath().resolve("screenshots/end-sky-extract-debug.png")));
                GameRenderer.END_OF_FRAME_POST_EFFECT = NATIVE_END_OF_FRAME;
                System.clearProperty(DISABLE_FLAG);
                Files.writeString(work.resolve("end-sky-client-finished"), "captures and diagnostic readback saved");
                stage = 10;
            } catch (Throwable failure) { finish(mc, "FAIL", failure.toString()); }
        }
    }

    private Map<String, Object> analyzeIdentityImages(Path baselinePath, Path identityPath) throws Exception {
        BufferedImage baseline = ImageIO.read(baselinePath.toFile());
        BufferedImage identity = ImageIO.read(identityPath.toFile());
        if (baseline == null || identity == null || baseline.getWidth() != identity.getWidth()
                || baseline.getHeight() != identity.getHeight()) {
            throw new IllegalStateException("Identity and baseline screenshots have different dimensions");
        }
        long changed = 0;
        long totalDelta = 0;
        int maxDelta = 0;
        for (int y = 0; y < baseline.getHeight(); y++) {
            for (int x = 0; x < baseline.getWidth(); x++) {
                int a = baseline.getRGB(x, y), b = identity.getRGB(x, y);
                int delta = Math.max(Math.abs((a >>> 16 & 0xFF) - (b >>> 16 & 0xFF)),
                        Math.max(Math.abs((a >>> 8 & 0xFF) - (b >>> 8 & 0xFF)), Math.abs((a & 0xFF) - (b & 0xFF))));
                if (delta > 1) changed++;
                totalDelta += delta;
                maxDelta = Math.max(maxDelta, delta);
            }
        }
        long pixels = (long) baseline.getWidth() * baseline.getHeight();
        return Map.of("pixels_changed_over_1", changed, "mean_max_channel_delta", totalDelta / (double) pixels,
                "max_channel_delta", maxDelta, "pixel_count", pixels);
    }

    private Map<String, Object> analyzeExtractImage(Path path) throws Exception {
        BufferedImage image = ImageIO.read(path.toFile());
        if (image == null) throw new IllegalStateException("Missing extract-only screenshot");
        long nonBlack = 0;
        long[] sums = new long[3];
        int minX = image.getWidth(), minY = image.getHeight(), maxX = -1, maxY = -1;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int color = image.getRGB(x, y);
                int red = color >>> 16 & 0xFF, green = color >>> 8 & 0xFF, blue = color & 0xFF;
                if (Math.max(red, Math.max(green, blue)) <= 2) continue;
                nonBlack++;
                sums[0] += red; sums[1] += green; sums[2] += blue;
                minX = Math.min(minX, x); minY = Math.min(minY, y);
                maxX = Math.max(maxX, x); maxY = Math.max(maxY, y);
            }
        }
        return Map.of("non_black_pixels", nonBlack, "mean_rgb_over_non_black", nonBlack == 0 ? new double[] {0, 0, 0}
                        : new double[] {sums[0] / (double) nonBlack, sums[1] / (double) nonBlack, sums[2] / (double) nonBlack},
                "bounds", nonBlack == 0 ? "empty" : minX + "," + minY + ".." + maxX + "," + maxY);
    }

    private Map<String, Object> analyzeDebugImages(Path scenePath, Path debugPath) throws Exception {
        BufferedImage scene = ImageIO.read(scenePath.toFile());
        BufferedImage debug = ImageIO.read(debugPath.toFile());
        if (scene == null || debug == null || scene.getWidth() != debug.getWidth()
                || scene.getHeight() != debug.getHeight()) {
            throw new IllegalStateException("The baseline and GPU debug screenshots have different dimensions");
        }
        long[] counts = new long[256];
        long[] depthPositive = new long[256];
        long[] bright08 = new long[256];
        long[] depthHistogram = new long[65536];
        int[] depthMin = new int[256];
        int[] depthMax = new int[256];
        Arrays.fill(depthMin, Integer.MAX_VALUE);
        double[] brightSum = new double[256];
        for (int y = 0; y < debug.getHeight(); y++) {
            for (int x = 0; x < debug.getWidth(); x++) {
                int gpu = debug.getRGB(x, y);
                int marker = gpu & 0xFF;
                if (!isLaserMarker(marker)) continue;
                int depth16 = (gpu >>> 16 & 0xFF) | ((gpu >>> 8 & 0xFF) << 8);
                int color = scene.getRGB(x, y);
                int brightnessByte = Math.max(color >>> 16 & 0xFF,
                        Math.max(color >>> 8 & 0xFF, color & 0xFF));
                counts[marker]++;
                if (depth16 > 0) depthPositive[marker]++;
                if (brightnessByte >= 204) bright08[marker]++;
                depthHistogram[depth16]++;
                depthMin[marker] = Math.min(depthMin[marker], depth16);
                depthMax[marker] = Math.max(depthMax[marker], depth16);
                brightSum[marker] += brightnessByte / 255.0;
            }
        }
        long total = 0, positive = 0, bright = 0;
        for (int marker = 0; marker < 256; marker++) {
            total += counts[marker]; positive += depthPositive[marker]; bright += bright08[marker];
        }
        Map<String, Object> byMarker = new TreeMap<>();
        for (int marker = 0; marker < 256; marker++) {
            if (counts[marker] == 0) continue;
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("count", counts[marker]);
            data.put("depth_positive_count", depthPositive[marker]);
            data.put("depth_min_16bit", depthMin[marker]);
            data.put("depth_max_16bit", depthMax[marker]);
            data.put("depth_min", depthMin[marker] / 65535.0);
            data.put("depth_max", depthMax[marker] / 65535.0);
            data.put("scene_rgb_max_ge_0_8", bright08[marker]);
            data.put("mean_scene_rgb_max", brightSum[marker] / counts[marker]);
            byMarker.put(Integer.toString(marker), data);
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("width", debug.getWidth());
        summary.put("height", debug.getHeight());
        summary.put("marker_pixel_count", total);
        summary.put("marker_pixels_with_positive_depth", positive);
        summary.put("marker_pixels_with_scene_rgb_max_ge_0_8", bright);
        summary.put("depth_quantiles_16bit", Map.of("p50", quantile(depthHistogram, total, 0.50),
                "p90", quantile(depthHistogram, total, 0.90), "p99", quantile(depthHistogram, total, 0.99)));
        summary.put("by_alpha_marker", byMarker);
        summary.put("debug_channel_encoding", "R/G=depth uint16 little-endian; B=scene alpha byte; A=opaque");
        return summary;
    }

    private int quantile(long[] histogram, long total, double percentile) {
        if (total == 0) return 0;
        long target = Math.max(1, (long) Math.ceil(total * percentile));
        long cumulative = 0;
        for (int depth = 0; depth < histogram.length; depth++) {
            cumulative += histogram[depth];
            if (cumulative >= target) return depth;
        }
        return 65535;
    }

    private boolean isLaserMarker(int marker) {
        return marker == 1 || marker == 2 || marker == 4 || (marker >= 16 && marker <= 35);
    }

    private Map<String, Object> compareResourceBytes(Minecraft mc) throws Exception {
        Path jarPath = Path.of(System.getProperty("gv2.endSky.clientJar"));
        Map<String, Object> assets = new LinkedHashMap<>();
        try (ZipFile jar = new ZipFile(jarPath.toFile())) {
            for (var entry : Map.of("end_sky_texture", END_SKY,
                    "end_sky_vertex", END_SKY_VERTEX,
                    "end_sky_fragment", END_SKY_FRAGMENT,
                    "entity_fragment_control", ENTITY_FRAGMENT,
                    "item_fragment_control", ITEM_FRAGMENT).entrySet()) {
                Resource active = mc.getResourceManager().getResource(entry.getValue())
                        .orElseThrow(() -> new IllegalStateException("Missing effective resource " + entry.getValue()));
                String activeHash;
                try (InputStream stream = active.open()) { activeHash = sha256(stream.readAllBytes()); }
                String jarName = "assets/minecraft/" + entry.getValue().getPath();
                var nativeEntry = Optional.ofNullable(jar.getEntry(jarName))
                        .orElseThrow(() -> new IllegalStateException("Missing native client asset " + jarName));
                String nativeHash;
                try (InputStream stream = jar.getInputStream(nativeEntry)) { nativeHash = sha256(stream.readAllBytes()); }
                Map<String, Object> compared = new LinkedHashMap<>();
                compared.put("resource", entry.getValue().toString());
                compared.put("active_pack", active.sourcePackId());
                compared.put("active_sha256", activeHash);
                compared.put("client_jar_sha256", nativeHash);
                compared.put("matches_client_jar", activeHash.equals(nativeHash));
                assets.put(entry.getKey(), compared);
            }
        }
        return assets;
    }

    private Map<String, Object> inspectResource(Minecraft mc, Identifier id) throws Exception {
        Resource resource = mc.getResourceManager().getResource(id)
                .orElseThrow(() -> new IllegalStateException("Missing effective resource " + id));
        String hash;
        try (InputStream stream = resource.open()) { hash = sha256(stream.readAllBytes()); }
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("resource", id.toString());
        metadata.put("active_pack", resource.sourcePackId());
        metadata.put("active_sha256", hash);
        return metadata;
    }

    private static String sha256(byte[] bytes) throws Exception {
        return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private boolean fresh(String name) {
        try { return Files.getLastModifiedTime(work.resolve(name)).toMillis() >= started; }
        catch (Exception ignored) { return false; }
    }

    private final long started = System.currentTimeMillis();

    private void finish(Minecraft mc, String status, String detail) {
        if (done) return;
        done = true;
        System.clearProperty(DISABLE_FLAG);
        GameRenderer.END_OF_FRAME_POST_EFFECT = NATIVE_END_OF_FRAME;
        mc.options.keyUp.setDown(false);
        mc.options.keyDown.setDown(false);
        mc.options.keyLeft.setDown(false);
        mc.options.keyRight.setDown(false);
        mc.options.keyShift.setDown(false);
        result.put("status", status);
        result.put("detail", detail);
        result.put("stage", stage);
        result.put("ticks", ticks);
        try { Files.writeString(work.resolve("end-sky-client.json"),
                new GsonBuilder().setPrettyPrinting().create().toJson(result)); }
        catch (Exception failure) { failure.printStackTrace(); }
        mc.stop();
    }
}
