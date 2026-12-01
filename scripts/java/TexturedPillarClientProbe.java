package dev.govnoshevanie2;

import com.google.gson.JsonObject;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Holds native jump and use input during the server fixture, then records reconciliation. */
public final class TexturedPillarClientProbe implements ClientModInitializer {
    private static final Path CSV = Path.of("textured-pillar-client.csv");
    private static final List<String> rows = new ArrayList<>(240), corrections = new ArrayList<>(64);
    private static final List<String> audioStarts = new ArrayList<>(64);
    private static final List<String> receivedSoundPackets = new ArrayList<>(64);
    private static final Set<String> observedPlacementUpdates = new LinkedHashSet<>();
    private static int ticks, startupTicks, readyTicks, minimumCount = 64, emptyHeldTicks;
    private static boolean finished, started, authenticated, resourcePackReady;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(TexturedPillarClientProbe::tick);
        System.out.println("[textured-pillar-client] waiting for fixture");
    }

    public static void recordCorrection(int id, double x, double y, double z) {
        if (started && !finished) corrections.add(ticks + "," + id + "," + x + "," + y + "," + z);
    }

    public static void recordAudioStart(String event, String result, String source,
                                        double x, double y, double z) {
        if (!started || finished || audioStarts.size() >= 512 || x < 7 || x > 21 || y < 197 || y > 215 || z < 6 || z > 11) return;
        audioStarts.add(ticks + "," + event + "," + result + "," + source + "," + x + "," + y + "," + z);
    }

    public static void recordBlockUpdate(BlockPos pos, boolean air) {
        if (!started || finished || air || observedPlacementUpdates.size() >= 32) return;
        if (pos.getX() == 8 && pos.getZ() == 8 && pos.getY() >= 201 && pos.getY() <= 212
                || pos.getZ() == 8 && pos.getY() == 200 && (pos.getX() == 14 || pos.getX() == 18)) {
            observedPlacementUpdates.add(pos.toShortString());
        }
    }

    public static void recordServerSoundPacket(String event, double x, double y, double z) {
        if (!started || finished || receivedSoundPackets.size() >= 512 || x < 7 || x > 21 || y < 197 || y > 215 || z < 6 || z > 11) return;
        receivedSoundPackets.add(ticks + "," + event + "," + x + "," + y + "," + z);
    }

    private static void tick(Minecraft mc) {
        if (finished) return;
        startupTicks++;
        if (!started && startupTicks > 3000) { finish(mc, "STARTUP_TIMEOUT"); return; }
        var player = mc.player;
        if (player == null || mc.level == null || mc.gameMode == null) return;
        if (!started && (player.getY() < 195 || player.getY() > 215)) return;
        if (!authenticated) {
            player.connection.sendCommand("register gv2-isolated-render gv2-isolated-render");
            player.connection.sendCommand("login gv2-isolated-render");
            authenticated = true;
        }
        ServerData server = mc.getCurrentServer();
        if (server != null && server.getResourcePackStatus() != ServerData.ServerPackStatus.ENABLED)
            server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        var readyPosition = Math.abs(player.getX() - 8.5) < .2 && Math.abs(player.getY() - 201) < .2
                && Math.abs(player.getZ() - 8.5) < .2;
        var fixtureItemPresent = !player.getInventory().getItem(0).isEmpty();
        var packLoaded = mc.getResourceManager().getResource(
                net.minecraft.resources.Identifier.fromNamespaceAndPath("govnoshevanie2", "models/block/miner_core.json")).isPresent();
        var uiReady = mc.gui.screen() == null && mc.gui.overlay() == null;
        if (!started) {
            if (server != null && readyPosition && fixtureItemPresent && packLoaded && uiReady) readyTicks++;
            else readyTicks = 0;
            if (readyTicks < 20) return;
            player.setYRot(0); player.setYHeadRot(0); player.setXRot(88);
            try {
                Files.writeString(mc.gameDirectory.toPath().getParent().resolve("textured-pillar-client-ready"), "ready");
            } catch (Exception error) { throw new RuntimeException(error); }
            started = true;
            resourcePackReady = packLoaded;
            ticks = 0;
            System.out.println("GV2_TEXTURED_PILLAR_CLIENT_READY position=" + player.position()
                    + " pack=" + packLoaded + " settled_ticks=" + readyTicks);
            return;
        }
        ticks++;
        if (ticks > 500) { finish(mc, "TIMEOUT"); return; }
        var stack = player.getInventory().getItem(0);
        minimumCount = Math.min(minimumCount, stack.getCount());
        if (ticks < 165) {
            mc.options.keyJump.setDown(true);
            mc.options.keyUse.setDown(true);
            player.setYRot(0); player.setYHeadRot(0); player.setXRot(88);
            if (ticks == 115) player.getInventory().setSelectedSlot(1);
            if (ticks == 119) player.getInventory().setSelectedSlot(0);
            if (ticks >= 115 && ticks <= 119 && stack.isEmpty()) emptyHeldTicks++;
        } else {
            mc.options.keyJump.setDown(false); mc.options.keyUse.setDown(false);
        }
        BlockPos feet = BlockPos.containing(player.getX(), player.getY() - .01, player.getZ());
        var state = mc.level.getBlockState(feet);
        rows.add(ticks + "," + player.getX() + "," + player.getY() + "," + player.getZ() + ","
                + player.onGround() + "," + stack.getCount() + "," + !state.getCollisionShape(mc.level, feet,
                CollisionContext.of(player)).isEmpty() + "," + BuiltInRegistries.BLOCK.getKey(state.getBlock()));
        if (ticks >= 220) finish(mc, "CAPTURED");
    }

    private static void finish(Minecraft mc, String status) {
        if (finished) return;
        finished = true;
        mc.options.keyJump.setDown(false); mc.options.keyUse.setDown(false);
        try {
            List<String> output = new ArrayList<>(rows.size() + 1);
            output.add("status=" + status + ",ticks=" + ticks + ",corrections=" + corrections.size()
                    + ",minimum_selected_count=" + minimumCount + ",empty_ticks_during_slot_switch=" + emptyHeldTicks);
            output.add("tick,x,y,z,on_ground,client_selected_count,feet_collision,feet_block");
            output.addAll(rows);
            output.add("audio_tick,event,result,source,x,y,z");
            output.addAll(audioStarts);
            output.add("server_sound_packet_tick,event,x,y,z");
            output.addAll(receivedSoundPackets);
            Files.write(CSV, output);
            JsonObject result = new JsonObject(); result.addProperty("status", status); result.addProperty("ticks", ticks);
            result.addProperty("resource_pack_ready", resourcePackReady);
            result.addProperty("settled_ready_ticks", readyTicks);
            result.addProperty("server_correction_packets", corrections.size());
            result.addProperty("minimum_selected_count", minimumCount);
            result.addProperty("empty_ticks_during_slot_switch", emptyHeldTicks);
            result.addProperty("actual_audio_starts_near_test", audioStarts.stream()
                    .filter(row -> row.contains(",STARTED,")).count());
            result.addProperty("audio_start_attempts_near_test", audioStarts.size());
            result.addProperty("successful_client_placement_updates", observedPlacementUpdates.size());
            result.addProperty("placement_sound_starts", audioStarts.stream()
                    .filter(row -> row.contains(".place,STARTED,")).count());
            result.addProperty("server_sound_packets_near_test", receivedSoundPackets.size());
            result.add("server_sound_packets", new com.google.gson.Gson().toJsonTree(receivedSoundPackets));
            result.add("audio_starts", new com.google.gson.Gson().toJsonTree(audioStarts));
            result.add("observed_placement_updates", new com.google.gson.Gson().toJsonTree(observedPlacementUpdates));
            result.add("corrections", new com.google.gson.Gson().toJsonTree(corrections));
            Files.writeString(Path.of("textured-pillar-client.json"), result.toString());
        } catch (Exception error) { error.printStackTrace(); }
        System.out.println("GV2_TEXTURED_PILLAR_CLIENT " + status + " ticks=" + ticks
                + " corrections=" + corrections.size() + " minCount=" + minimumCount + " emptySwitch=" + emptyHeldTicks);
        mc.stop();
    }
}
