import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.LightLayer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Observes server-sent vanilla block light and captures the hall before and after power-off. */
public final class ElectricLampClientProbe implements ClientModInitializer {
    private static final Path WORK = Path.of(System.getProperty("gv2.lampVisualWork"));
    private static final BlockPos FAR = new BlockPos(56, 252, 4);
    private static final int MAX_TICKS = 2400;
    private int ticks;
    private int onStableTicks;
    private int editedStableTicks;
    private int offStableTicks;
    private int ticksAfterEdit;
    private int onBrightness = -1;
    private int editedMinimum = 15;
    private int offBrightness = -1;
    private int nearOff = -1, nearSky = -1;
    private int stage;
    private boolean finishing;
    private Minecraft minecraft;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        System.out.println("[electric-lamp-client] waiting for powered hall");
    }

    private void tick(Minecraft client) {
        minecraft = client;
        if (finishing) return;
        if (++ticks > MAX_TICKS) { fail("timeout stage=" + stage); return; }
        if (client.level == null || !client.level.hasChunkAt(FAR)) return;
        String phase = readPhase();
        if (phase.startsWith("failed")) { fail("server fixture failed"); return; }
        int light = client.level.getBrightness(LightLayer.BLOCK, FAR);

        if (phase.equals("on") && stage <= 1) {
            stage = 1;
            if (light == 15) onStableTicks++; else onStableTicks = 0;
            if (onStableTicks >= 40) {
                onBrightness = light;
                capture("electric-lamp-on.png", () -> writeCommand("edit"));
                stage = 2;
            }
            return;
        }
        if (phase.equals("edited") && stage == 2) {
            stage = 3;
            editedStableTicks = 0;
            ticksAfterEdit = 0;
        }
        if (phase.equals("edited") && stage == 3) {
            ticksAfterEdit++;
            editedMinimum = Math.min(editedMinimum, light);
            if (light != 15) { fail("far block light changed after edit: " + light); return; }
            if (++editedStableTicks >= 60) {
                writeCommand("off");
                stage = 4;
            }
            return;
        }
        if (phase.equals("off") && stage == 4) {
            stage = 5;
            offStableTicks = 0;
        }
        if (phase.equals("off") && stage == 5) {
            if (light == 0) offStableTicks++; else offStableTicks = 0;
            if (offStableTicks >= 40) {
                offBrightness = light;
                nearOff = client.level.getBrightness(LightLayer.BLOCK, new BlockPos(18,252,4));
                nearSky = client.level.getBrightness(LightLayer.SKY, new BlockPos(18,252,4));
                if(nearOff!=0){fail("near block light did not clear: "+nearOff);return;}
                capture("electric-lamp-off.png", this::finishPassed);
                stage = 6;
            }
        }
    }

    private String readPhase() {
        try { return JsonParser.parseString(Files.readString(WORK.resolve("phase.json")))
                .getAsJsonObject().get("phase").getAsString(); }
        catch (Exception ignored) { return "waiting"; }
    }

    private void capture(String name, Runnable afterCapture) {
        Screenshot.grab(minecraft.gameDirectory, name, minecraft.gameRenderer.mainRenderTarget(), 1,
                (Component result) -> minecraft.execute(() -> {
                    afterCapture.run();
                }));
    }

    private void writeCommand(String command) {
        try { writeAtomically(WORK.resolve("command.txt"), command); }
        catch (Exception error) { fail("IPC command write failed: " + error); }
    }

    private void finishPassed() {
        JsonObject result = new JsonObject();
        result.addProperty("passed", onBrightness == 15 && editedMinimum == 15 && offBrightness == 0
                && ticksAfterEdit >= 60);
        result.addProperty("reason", "completed");
        result.addProperty("far_position", FAR.toShortString());
        result.addProperty("block_light_on", onBrightness);
        result.addProperty("block_light_after_edit_min", editedMinimum);
        result.addProperty("stable_ticks_after_edit", ticksAfterEdit);
        result.addProperty("block_light_off", offBrightness);
        result.addProperty("near_block_light_off", nearOff);
        result.addProperty("near_sky_light", nearSky);
        result.addProperty("on_screenshot", "screenshots/electric-lamp-on.png");
        result.addProperty("off_screenshot", "screenshots/electric-lamp-off.png");
        finish(result);
    }

    private void fail(String reason) {
        if (finishing) return;
        JsonObject result = new JsonObject();
        result.addProperty("passed", false);
        result.addProperty("reason", reason);
        result.addProperty("phase", readPhase());
        result.addProperty("ticks", ticks);
        result.addProperty("block_light_on", onBrightness);
        result.addProperty("block_light_after_edit_min", editedMinimum);
        result.addProperty("block_light_off", offBrightness);
        finish(result);
    }

    private void finish(JsonObject result) {
        if (finishing) return;
        finishing = true;
        try {
            Files.createDirectories(WORK);
            writeAtomically(WORK.resolve("result.json"), result.toString());
        } catch (Exception error) {
            System.err.println("[electric-lamp-client] result write failed: " + error);
        }
        System.out.println("[electric-lamp-client] " + result);
        if (minecraft != null) minecraft.execute(minecraft::stop);
    }

    private static void writeAtomically(Path target, String contents) throws Exception {
        Path temporary = target.resolveSibling(target.getFileName() + ".tmp");
        Files.writeString(temporary, contents);
        try { Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
