import com.google.gson.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Captures the server-generated Atlas surface and cave from the real vanilla client framebuffer. */
public final class NexusAtlasClientProbe implements ClientModInitializer {
    private static final Path WORK = Path.of(System.getProperty("gv2.nexusWork"));
    private final List<String> captures = new ArrayList<>();
    private final List<String> checks = new ArrayList<>();
    private int age, settle;
    private String phase = "";
    private boolean pending, finished;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (finished) return;
            try {
                if (++age > 6000) throw new AssertionError("atlas client timeout at " + phase);
                if (Files.exists(WORK.resolve("abort.txt"))) throw new AssertionError(Files.readString(WORK.resolve("abort.txt")));
                if (client.gui.screen() instanceof net.minecraft.client.gui.screens.DisconnectedScreen)
                    throw new AssertionError("atlas client disconnected");
                if (client.player == null || client.level == null || client.gui.overlay() != null
                        || !Files.exists(WORK.resolve("phase.json"))) return;
                JsonObject json;
                try { json = JsonParser.parseString(Files.readString(WORK.resolve("phase.json"))).getAsJsonObject(); }
                catch (java.nio.file.NoSuchFileException | java.nio.file.AccessDeniedException replacedBetweenTicks) { return; }
                String next = json.get("phase").getAsString();
                if (!next.equals(phase)) { phase = next; settle = 0; pending = false; }
                if (!phase.endsWith("preview") || pending) return;
                client.player.setYRot(json.get("yaw").getAsFloat());
                client.player.setXRot(json.get("pitch").getAsFloat());
                if (!client.gui.hud.isHidden()) client.gui.hud.toggle();
                if (++settle < 70) return;
                if (client.options.getEffectiveRenderDistance() < 4 || client.level.getChunkSource().getLoadedChunksCount() < 32)
                    throw new AssertionError("atlas camera lacks the bounded chunk view");
                if (!client.level.dimension().identifier().getPath().startsWith("nexus/"))
                    throw new AssertionError("atlas capture is not in the native Nexus dimension");
                var expected = new net.minecraft.world.phys.Vec3(json.get("x").getAsDouble(),
                        json.get("y").getAsDouble(), json.get("z").getAsDouble());
                if (client.player.position().distanceTo(expected) > 2)
                    throw new AssertionError("atlas player is not at the requested native camera position");
                if (phase.equals("atlas_boundary_preview")) verifyBiomeBoundary(client, json);
                pending = true;
                String captured = phase;
                String name = "nexus-atlas-" + System.getProperty("gv2.nexusRenderer", "vanilla") + "-"
                        + (phase.equals("atlas_boundary_preview") ? "boundary" : "cave") + ".png";
                Screenshot.grab(client.gameDirectory, name, client.gameRenderer.mainRenderTarget(), 1, ignored ->
                        client.execute(() -> {
                            try {
                                captures.add(name);
                                checks.add(captured + " captured from the native client framebuffer");
                                Files.writeString(WORK.resolve("command.txt"), captured + "_done");
                                if (captured.equals("atlas_cave_preview")) {
                                    finished = true;
                                    Files.writeString(WORK.resolve("client-result.json"), new Gson().toJson(Map.of(
                                            "passed", true, "checks", checks, "captures", captures)));
                                    client.stop();
                                }
                            } catch (Throwable failure) { fail(client, failure); }
                        }));
            } catch (Throwable failure) { fail(client, failure); }
        });
    }

    private void verifyBiomeBoundary(Minecraft client, JsonObject phase) {
        int y = phase.get("sample_y").getAsInt();
        String a = client.level.getNoiseBiome(Math.floorDiv(phase.get("x1").getAsInt(), 4),
                Math.floorDiv(y, 4), Math.floorDiv(phase.get("z1").getAsInt(), 4))
                .unwrapKey().orElseThrow().identifier().toString();
        String b = client.level.getNoiseBiome(Math.floorDiv(phase.get("x2").getAsInt(), 4),
                Math.floorDiv(y, 4), Math.floorDiv(phase.get("z2").getAsInt(), 4))
                .unwrapKey().orElseThrow().identifier().toString();
        if (a.equals(b)) throw new AssertionError("client did not receive distinct adjacent atlas biomes");
        checks.add("two adjacent atlas biomes decoded in the real client: " + a + " / " + b);
    }

    private void fail(Minecraft client, Throwable failure) {
        finished = true;
        failure.printStackTrace();
        try {
            Files.writeString(WORK.resolve("fail.txt"), failure.toString());
            Files.writeString(WORK.resolve("client-result.json"), new Gson().toJson(Map.of(
                    "passed", false, "error", failure.toString(), "phase", phase,
                    "checks", checks, "captures", captures)));
        } catch (Exception ignored) { }
        client.stop();
    }
}
