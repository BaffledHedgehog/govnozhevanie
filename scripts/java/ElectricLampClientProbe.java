import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.network.chat.Component;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Observes server-sent vanilla block light and captures the hall before and after power-off. */
public final class ElectricLampClientProbe implements ClientModInitializer {
    private static final Path WORK = Path.of(System.getProperty("gv2.lampVisualWork"));
    private static final BlockPos FAR = new BlockPos(56, 252, 4);
    private static final BlockPos SUN_SAMPLE = new BlockPos(9, 202, 8);
    private static final boolean SUN_MODE = Boolean.getBoolean("gv2.sunVisual");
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
    private String lastSunPhase = "";
    private int sunPhaseStableTicks;
    private boolean attackStarted;
    private int reconnectAt, rejoinedLit = -1, rejoinedMoon = -1, moonRestored = -1;
    private static final BlockPos SUN_DISPLAY = new BlockPos(10, 200, 7);

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        System.out.println("[electric-lamp-client] waiting for powered hall");
    }

    private void tick(Minecraft client) {
        minecraft = client;
        if (finishing) return;
        if (++ticks > MAX_TICKS) { fail("timeout stage=" + stage); return; }
        if (reconnectAt > 0) {
            if (ticks >= reconnectAt) {
                reconnectAt = 0;
                var server = new net.minecraft.client.multiplayer.ServerData("Light regression", "127.0.0.1:25577",
                        net.minecraft.client.multiplayer.ServerData.Type.OTHER);
                server.setResourcePackStatus(net.minecraft.client.multiplayer.ServerData.ServerPackStatus.ENABLED);
                net.minecraft.client.gui.screens.ConnectScreen.startConnecting(new net.minecraft.client.gui.screens.TitleScreen(),
                        client, net.minecraft.client.multiplayer.resolver.ServerAddress.parseString(server.ip), server, false, null);
            }
            return;
        }
        if (client.level == null || !client.level.hasChunkAt(SUN_MODE ? SUN_SAMPLE : FAR)) return;
        if (SUN_MODE) { tickSun(client); return; }
        String phase = readPhase();
        if (phase.startsWith("failed")) { fail("server fixture failed"); return; }
        int light = client.level.getBrightness(LightLayer.BLOCK, FAR);

        if (phase.equals("on") && stage <= 1) {
            stage = 1;
            if (light == 15) onStableTicks++; else onStableTicks = 0;
            if (onStableTicks >= 40) {
                onBrightness = light;
                capture("electric-lamp-on.png", () -> writeCommand("rejoin-lit"));
                stage = 20;
            }
            return;
        }
        if (phase.equals("rejoin-lit") && stage == 20) { reconnect(client); stage = 21; onStableTicks = 0; return; }
        if (phase.equals("rejoin-lit") && stage == 21) {
            if (light == 15) onStableTicks++; else onStableTicks = 0;
            if (onStableTicks >= 60) { rejoinedLit = light; writeCommand("edit"); stage = 2; }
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
                capture("electric-lamp-off.png", () -> writeCommand("moon"));
                stage = 30;
            }
        }
        if (phase.equals("moon-on") && stage == 30) {
            if (light == 0) offStableTicks++; else offStableTicks = 0;
            if (offStableTicks >= 80) { writeCommand("rejoin-moon"); stage = 31; }
        }
        if (phase.equals("rejoin-moon") && stage == 31) { reconnect(client); stage = 32; offStableTicks = 0; return; }
        if (phase.equals("rejoin-moon") && stage == 32) {
            if (light == 0) offStableTicks++; else offStableTicks = 0;
            if (offStableTicks >= 60) { rejoinedMoon = light; writeCommand("moon-off"); stage = 33; }
        }
        if (phase.equals("moon-off") && stage == 33) {
            if (light == 14) offStableTicks++; else offStableTicks = 0;
            if (offStableTicks >= 100) { moonRestored = light; finishPassed(); }
        }
    }

    private void reconnect(Minecraft client) {
        reconnectAt = ticks + 20;
        client.disconnect(new net.minecraft.client.gui.screens.TitleScreen(), false);
    }

    private void tickSun(Minecraft client) {
        if (!client.level.hasChunkAt(SUN_SAMPLE)) return;
        JsonObject phaseData;
        try { phaseData = JsonParser.parseString(Files.readString(WORK.resolve("phase.json"))).getAsJsonObject(); }
        catch (Exception ignored) { return; }
        String phase = phaseData.get("phase").getAsString();
        if (phase.startsWith("failed")) { releaseAttack(client); fail("sun server fixture failed"); return; }
        if (phase.equals("break-sun") || phase.equals("break-moon")) {
            if (client.level.getBlockState(SUN_DISPLAY).isAir()) { releaseAttack(client); return; }
            if (!attackStarted) {
                String model = phase.equals("break-sun") ? "sun_block" : "moon_block";
                String modelId = "govnoshevanie2:block/" + model;
                if (!modelId.equals(phaseData.get("display_model").getAsString())
                        || !customBlockModelLoaded(client, model)
                        || !carrierReferencesCustomModel(client, modelId)) {
                    fail("placed custom block model was not loaded: " + modelId); return;
                }
                client.options.keyAttack.setDown(true);
                net.minecraft.client.KeyMapping.click(client.options.keyAttack.getDefaultKey());
                attackStarted = true;
            } else client.options.keyAttack.setDown(true);
            return;
        }
        releaseAttack(client);
        if (!phase.equals(lastSunPhase)) { lastSunPhase = phase; sunPhaseStableTicks = 0; }
        if (++sunPhaseStableTicks < 20) return;
        if (phase.equals("sun-asset") && stage == 0) {
            if (client.level.getBlockState(SUN_DISPLAY).isAir()) return;
            var itemModel = client.player == null ? null : client.player.getMainHandItem().get(DataComponents.ITEM_MODEL);
            if (!Identifier.fromNamespaceAndPath("govnoshevanie2", "sun_block").equals(itemModel)
                    || !"govnoshevanie2:block/sun_block".equals(phaseData.get("display_model").getAsString())
                    || !customBlockModelLoaded(client, "sun_block")
                    || !carrierReferencesCustomModel(client, "govnoshevanie2:block/sun_block")) {
                fail("Sun item or placed custom full-cube model was not loaded"); return;
            }
            int sky = client.level.getBrightness(LightLayer.SKY, SUN_SAMPLE);
            int block = client.level.getBrightness(LightLayer.BLOCK, SUN_SAMPLE);
            if (phaseData.get("sky_field").getAsInt() != 60) { fail("sun asset source field was not ready"); return; }
            stage++;
            capture("sun-asset.png", () -> {
                try {
                    JsonObject result = new JsonObject();
                    result.addProperty("passed", true);
                    result.add("asset", sample(sky, block, "sun-asset.png", phaseData));
                    writeAtomically(WORK.resolve("result.json"), result.toString());
                    writeCommand("asset-done");
                } catch (Exception error) { fail("sun asset capture failed: " + error); }
            });
            return;
        }
        if (phase.equals("sun-broken") && stage == 5) {
            if (!client.level.getBlockState(SUN_DISPLAY).isAir()) { fail("client did not receive broken SUN_BLOCK"); return; }
            capture("sun-broken.png", () -> {
                try { writeCommand("break-moon"); stage = 6; }
                catch (Exception error) { fail("SUN mining result write failed: " + error); }
            });
            return;
        }
        if (phase.equals("moon-broken") && stage == 6) {
            if (!client.level.getBlockState(SUN_DISPLAY).isAir()) { fail("client did not receive broken MOON_BLOCK"); return; }
            capture("moon-broken.png", () -> {
                try {
                    JsonObject result = JsonParser.parseString(Files.readString(WORK.resolve("result.json"))).getAsJsonObject();
                    result.addProperty("sun_client_block_air", true);
                    result.addProperty("moon_client_block_air", true);
                    result.addProperty("passed", true);
                    result.addProperty("reason", "completed");
                    writeAtomically(WORK.resolve("result.json"), result.toString());
                    writeCommand("all-mining-captured");
                    finishing = true;
                    minecraft.execute(minecraft::stop);
                } catch (Exception error) { fail("MOON mining result write failed: " + error); }
            });
            return;
        }
        String[] phases = {"night-off", "night-on", "day-off", "day-on"};
        int phaseIndex = stage - 1;
        if (phaseIndex < 0 || phaseIndex >= phases.length || !phase.equals(phases[phaseIndex])) return;
        int sky = client.level.getBrightness(LightLayer.SKY, SUN_SAMPLE);
        int block = client.level.getBrightness(LightLayer.BLOCK, SUN_SAMPLE);
        boolean on = phase.equals("night-on") || phase.equals("day-on");
        int expectedField = on ? 63 : 0;
        if (phaseData.get("sky_field").getAsInt() != expectedField) {
            fail("unexpected server SUN field during " + phase); return;
        }
        if (on && (phaseData.get("packet_sky").getAsInt() != 15 || sky != 15
                || phaseData.get("packet_block").getAsInt() != 15 || block != 15)) {
            fail("SUN sky/block packet and client nibbles did not reach 15 during " + phase); return;
        }
        if (!on && block != 0) { fail("SUN-off fixture changed block light during " + phase + ": " + block); return; }
        JsonObject phaseSnapshot = phaseData;
        String screenshot = "sun-" + phase + ".png";
        int completedStage = phaseIndex;
        stage++;
        capture(screenshot, () -> {
            try {
                JsonObject result;
                Path resultPath = WORK.resolve("result.json");
                result = JsonParser.parseString(Files.readString(resultPath)).getAsJsonObject();
                result.add(phases[completedStage].replace('-', '_'), sample(sky, block, screenshot, phaseSnapshot));
                if (completedStage < phases.length - 1) {
                    writeAtomically(resultPath, result.toString());
                    writeCommand(completedStage == 0 || completedStage == 2 ? "sun-on" : "sun-off");
                } else {
                    writeAtomically(resultPath, result.toString());
                    writeCommand("break-sun");
                    stage = 5;
                }
            } catch (Exception error) { fail("sun visual result failed: " + error); }
        });
    }

    private JsonObject sample(int sky, int block, String screenshot, JsonObject phase) {
        JsonObject result = new JsonObject();
        result.addProperty("sky", sky);
        result.addProperty("block", block);
        result.add("server_extended_sky", phase.get("sky_field"));
        result.add("server_packet_sky", phase.get("packet_sky"));
        result.add("server_packet_block", phase.get("packet_block"));
        result.add("time_of_day", phase.get("time_of_day"));
        if (phase.has("display_model")) result.add("display_model", phase.get("display_model"));
        result.addProperty("screenshot", "screenshots/" + screenshot);
        return result;
    }

    private boolean customBlockModelLoaded(Minecraft client, String name) {
        Identifier id = Identifier.fromNamespaceAndPath("govnoshevanie2", "models/block/" + name + ".json");
        var resource = client.getResourceManager().getResource(id);
        if (resource.isEmpty()) return false;
        try (var input = resource.get().open()) {
            JsonObject model = JsonParser.parseString(new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8))
                    .getAsJsonObject();
            if (name.equals("sun_block")) {
                var element = model.getAsJsonArray("elements").get(0).getAsJsonObject();
                var from = element.getAsJsonArray("from");
                var to = element.getAsJsonArray("to");
                return element.get("light_emission").getAsInt() == 15
                        && "up".equals(element.get("shade_direction_override").getAsString())
                        && from.get(0).getAsInt() == 0 && from.get(1).getAsInt() == 0 && from.get(2).getAsInt() == 0
                        && to.get(0).getAsInt() == 16 && to.get(1).getAsInt() == 16 && to.get(2).getAsInt() == 16;
            }
            return "minecraft:block/cube_all".equals(model.get("parent").getAsString())
                    && "govnoshevanie2:block/moon_block".equals(model.getAsJsonObject("textures").get("all").getAsString());
        } catch (Exception ignored) { return false; }
    }

    private boolean carrierReferencesCustomModel(Minecraft client, String modelId) {
        Identifier carrier = BuiltInRegistries.BLOCK.getKey(client.level.getBlockState(SUN_DISPLAY).getBlock());
        Identifier stateResource = Identifier.fromNamespaceAndPath(carrier.getNamespace(),
                "blockstates/" + carrier.getPath() + ".json");
        var resource = client.getResourceManager().getResource(stateResource);
        if (resource.isEmpty()) return false;
        try (var input = resource.get().open()) {
            JsonObject state = JsonParser.parseString(new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8))
                    .getAsJsonObject();
            return containsModel(state, modelId);
        } catch (Exception ignored) { return false; }
    }

    private boolean containsModel(com.google.gson.JsonElement element, String modelId) {
        if (element.isJsonObject()) {
            var object = element.getAsJsonObject();
            if (object.has("model") && modelId.equals(object.get("model").getAsString())) return true;
            for (var entry : object.entrySet()) if (containsModel(entry.getValue(), modelId)) return true;
        } else if (element.isJsonArray()) {
            for (var child : element.getAsJsonArray()) if (containsModel(child, modelId)) return true;
        }
        return false;
    }

    private void releaseAttack(Minecraft client) {
        if (client.options != null) client.options.keyAttack.setDown(false);
        attackStarted = false;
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
                && ticksAfterEdit >= 60 && rejoinedLit == 15 && rejoinedMoon == 0 && moonRestored == 14);
        result.addProperty("block_light_after_lamp_reconnect", rejoinedLit);
        result.addProperty("block_light_after_moon_reconnect", rejoinedMoon);
        result.addProperty("block_light_after_moon_removal", moonRestored);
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
        if (minecraft != null && SUN_MODE) releaseAttack(minecraft);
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
