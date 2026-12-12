import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** Observes the moving vanilla bedrock packet state and captures two actual frames. */
public final class NetherRoofWaveVisualClientProbe implements ClientModInitializer {
    private final Path work = Path.of(System.getProperty("gv2.roofWaveWork"));
    private int age, stage, stable;
    private boolean auth, captured, capturePending;
    private int x, z, initialTop, finalTop;
    private double initialPlayerY;

    @Override public void onInitializeClient() { ClientTickEvents.END_CLIENT_TICK.register(this::tick); }

    private void tick(Minecraft mc) {
        try {
            if (++age > 2200) throw new AssertionError("roof wave client timeout stage=" + stage);
            if(Files.exists(work.resolve("server-result.json"))) {
                if(!Files.exists(work.resolve("result.json")))
                    write("result.json",Map.of("passed",false,"error",Files.readString(work.resolve("server-result.json"))));
                mc.stop();return;
            }
            if (mc.getCurrentServer() != null)
                mc.getCurrentServer().setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
            if (mc.player == null || mc.level == null || mc.gui.overlay() != null || mc.gui.screen() != null) return;
            if (!auth) {
                mc.player.connection.sendCommand("register gv2-isolated-render gv2-isolated-render");
                mc.player.connection.sendCommand("login gv2-isolated-render"); auth = true; return;
            }
            JsonObject data = readPhase();
            String phase = data.has("phase") ? data.get("phase").getAsString() : "waiting";
            // Only restart when the server explicitly invalidated the capture.
            // "ready" can still be in flight after we write initial-captured.
            if (phase.equals("ready") && stage == 1 && !Files.exists(work.resolve("before-top.txt"))) {
                stage = 0; stable = 0; capturePending = false;
            }
            if (phase.equals("ready") && stage == 0) {
                x = data.get("x").getAsInt(); z = data.get("z").getAsInt();
                initialTop = data.get("initial").getAsInt();
                if (!mc.level.hasChunkAt(new net.minecraft.core.BlockPos(x, initialTop, z))) return;
                mc.player.setXRot(32); mc.player.setYRot(0);
                int clientTop = surface(mc, x, z);
                if (clientTop < 128 || mc.player.getY() < clientTop + 1.0) { stable = 0; return; }
                if (clientTop != initialTop) { initialTop = clientTop; stable = 0; }
                if (++stable < 25 || capturePending) return;
                capturePending = true;
                capture(mc, "nether-roof-wave-before.png", () -> {
                    try {
                        int capturedTop = surface(mc, x, z);
                        if (capturedTop != initialTop) { initialTop = capturedTop; stable = 0; capturePending = false; return; }
                        initialPlayerY = mc.player.getY();
                        write("before-top.txt", Integer.toString(initialTop));
                        write("before-player-y.txt", Double.toString(initialPlayerY));
                        write("command.txt", "initial-captured"); stage = 1; stable = 0; capturePending = false;
                    }
                    catch (Exception error) { fail(error.toString()); }
                });
                return;
            }
            if (phase.equals("moved") && stage == 1) {
                int reportedTop = data.get("final").getAsInt();
                if (reportedTop <= initialTop) throw new AssertionError("server did not report an upward roof movement");
                if (reportedTop != finalTop) { finalTop = reportedTop; stable = 0; }
                int clientTop = surface(mc, x, z);
                if (clientTop != finalTop) { stable = 0; return; }
                if (mc.player.getY() < finalTop + 1.0 || mc.player.getY() <= initialPlayerY + .5) { stable = 0; return; }
                if (++stable < 25 || capturePending) return;
                capturePending = true;
                capture(mc, "nether-roof-wave-after.png", () -> {
                    try {
                        boolean passed = finalTop > initialTop && surface(mc, x, z) == finalTop
                                && mc.player.getY() >= finalTop + 1.0 && mc.player.getY() > initialPlayerY + .5;
                        write("result.json", Map.of("passed", passed, "initialClientTop", initialTop,
                                "finalClientTop", surface(mc, x, z), "playerY", mc.player.getY(),
                                "initialPlayerY", initialPlayerY,
                                "dimension", mc.level.dimension().identifier().toString()));
                        write("command.txt", "final-captured"); stage = 2;
                        capturePending = false;
                    } catch (Exception error) { fail(error.toString()); }
                });
            }
            if (stage == 2 && Files.exists(work.resolve("server-result.json"))) mc.stop();
        } catch (Throwable failure) { fail(failure.toString()); }
    }

    private int surface(Minecraft mc, int x, int z) {
        for (int y = mc.level.getMaxY() - 1; y >= 128; y--)
            if (mc.level.getBlockState(new net.minecraft.core.BlockPos(x, y, z)).is(Blocks.BEDROCK)) return y;
        return -1;
    }

    private JsonObject readPhase() {
        try { return JsonParser.parseString(Files.readString(work.resolve("phase.json"))).getAsJsonObject(); }
        catch (Exception ignored) { return new JsonObject(); }
    }

    private void capture(Minecraft mc, String name, Runnable done) {
        Screenshot.grab(mc.gameDirectory, name, mc.gameRenderer.mainRenderTarget(), 1,
                (Component ignored) -> mc.execute(done));
    }
    private void write(String name, Object value) throws Exception {
        Files.writeString(work.resolve(name), value instanceof String ? (String)value
                : new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(value));
    }
    private void fail(String reason) {
        try { write("result.json", Map.of("passed", false, "error", reason)); write("command.txt", "failed"); }
        catch (Exception ignored) {}
    }
}
