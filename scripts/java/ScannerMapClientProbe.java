package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;

/** Tracks every applied map patch and screenshots the live copied frame at two raster stages. */
public final class ScannerMapClientProbe implements ClientModInitializer {
    private record PacketState(int mapId, long crc32, int painted, long clientTick, boolean patch) {}
    private record ServerState(int sequence, long serverTick, int cursor, int painted, long crc32) {}
    private static final List<PacketState> PACKETS = new ArrayList<>(64);
    private Path work;
    private MapId mapId;
    private int phase, authAge, ticks, captureDelay;
    private boolean earlyCaptured, finalCaptured, screenshotPending, done;
    private String failure;

    @Override public void onInitializeClient() { ClientTickEvents.END_CLIENT_TICK.register(this::tick); }

    public static void recordMapPacket(ClientboundMapItemDataPacket packet) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null) return;
        MapItemSavedData data = client.level.getMapData(packet.mapId());
        if (data == null) return;
        PacketState state = new PacketState(packet.mapId().id(), crc(data.colors), painted(data.colors),
                client.level.getGameTime(), packet.colorPatch().isPresent());
        synchronized (PACKETS) {
            PACKETS.add(state);
            if (PACKETS.size() > 256) PACKETS.removeFirst();
        }
    }

    private void tick(Minecraft client) {
        if (done) return;
        try {
            if (++ticks > 1800) throw new AssertionError("scanner map client timeout");
            if (work == null) work = Path.of(System.getProperty("gv2.scannerMapWork"));
            if (client.player == null || client.level == null || client.gui.screen() != null) return;
            var server = client.getCurrentServer();
            if (server != null) server.setResourcePackStatus(
                    net.minecraft.client.multiplayer.ServerData.ServerPackStatus.ENABLED);
            if (phase == 0) {
                client.player.connection.sendCommand("register gv2-isolated-render gv2-isolated-render");
                phase = 1; authAge = 0; return;
            }
            if (phase == 1 && ++authAge >= 25) {
                client.player.connection.sendCommand("login gv2-isolated-render");
                phase = 2; authAge = 0; return;
            }
            if (phase == 2 && ++authAge >= 25) {
                client.player.connection.sendChat("gv2_scanner_map_ready");
                phase = 3; return;
            }
            if (phase == 3) {
                Path fixture = work.resolve("scanner-map-fixture-ready.json");
                if (!Files.exists(fixture)) return;
                JsonObject config = JsonParser.parseString(Files.readString(fixture)).getAsJsonObject();
                mapId = new MapId(config.get("map_id").getAsInt());
                client.player.setYRot(0);
                client.player.setXRot(90);
                if (findViewFrame(client) == null || client.level.getMapData(mapId) == null) return;
                Files.writeString(work.resolve("scanner-map-client-ready"), "ready");
                phase = 4;
                return;
            }
            if (phase == 4) {
                if (Files.exists(work.resolve("scanner-map-client-failed")))
                    throw new AssertionError(Files.readString(work.resolve("scanner-map-client-failed")));
                List<ServerState> states = readServerStates();
                List<PacketState> packets = packetSnapshot();
                List<Integer> matched = matchServerStates(states, packets);
                if (!earlyCaptured && matched.size() >= 10) {
                    captureDelay = 3;
                    phase = 5;
                } else if (earlyCaptured && Files.exists(work.resolve("scanner-map-server-done.json"))
                        && matched.size() >= 30) {
                    validateSequence(states, matched, packets);
                    captureDelay = 3;
                    phase = 7;
                }
                return;
            }
            if (phase == 5) {
                if (screenshotPending) return;
                if (--captureDelay > 0) return;
                screenshotPending = true;
                takeScreenshot(client, "scanner-map-early.png", () -> {
                    screenshotPending = false;
                    earlyCaptured = true;
                    phase = 4;
                });
                return;
            }
            if (phase == 7) {
                if (screenshotPending) return;
                if (--captureDelay > 0) return;
                screenshotPending = true;
                takeScreenshot(client, "scanner-map-final.png", () -> {
                    screenshotPending = false;
                    finalCaptured = true;
                    writeResult(client);
                });
            }
        } catch (Throwable error) {
            fail(client, error.toString());
        }
    }

    private ItemFrame findViewFrame(Minecraft client) {
        for (var entity : client.level.entitiesForRendering())
            if (entity instanceof ItemFrame frame && mapId.equals(frame.getItem().get(DataComponents.MAP_ID))) return frame;
        return null;
    }

    private List<PacketState> packetSnapshot() {
        synchronized (PACKETS) { return List.copyOf(PACKETS); }
    }

    private List<ServerState> readServerStates() throws Exception {
        Path path = work.resolve("scanner-map-states.jsonl");
        if (!Files.exists(path)) return List.of();
        List<ServerState> result = new ArrayList<>(30);
        for (String line : Files.readAllLines(path)) {
            if (result.size() >= 30) throw new AssertionError("server state log exceeded its 30-line bound");
            JsonObject row = JsonParser.parseString(line).getAsJsonObject();
            result.add(new ServerState(row.get("sequence").getAsInt(), row.get("server_tick").getAsLong(),
                    row.get("cursor").getAsInt(), row.get("painted").getAsInt(), row.get("crc32").getAsLong()));
        }
        return result;
    }

    /** Return the index of the unique received packet matching each ordered server raster. */
    private List<Integer> matchServerStates(List<ServerState> states, List<PacketState> packets) {
        List<Integer> matches = new ArrayList<>(states.size());
        int nextPacket = 0;
        for (ServerState state : states) {
            int found = -1;
            for (int i = nextPacket; i < packets.size(); i++) {
                PacketState packet = packets.get(i);
                if (packet.mapId() == mapId.id() && packet.patch() && packet.crc32() == state.crc32()) {
                    found = i;
                    break;
                }
            }
            if (found < 0) break;
            matches.add(found);
            nextPacket = found + 1;
        }
        return matches;
    }

    private void validateSequence(List<ServerState> states, List<Integer> matches, List<PacketState> packets) {
        if (states.size() != 30 || matches.size() != 30) throw new AssertionError("expected 30 ordered client patch matches");
        long previousTick = -1;
        int previousCursor = 0, previousPainted = 0;
        long previousCrc = -1;
        for (int i = 0; i < states.size(); i++) {
            ServerState state = states.get(i);
            if (state.sequence() != i + 1 || (previousTick >= 0 && state.serverTick() != previousTick + 1)
                    || state.cursor() - previousCursor != 20 || state.painted() - previousPainted != 20
                    || state.crc32() == previousCrc)
                throw new AssertionError("invalid consecutive 20-pixel server history at " + (i + 1));
            PacketState packet = packets.get(matches.get(i));
            if (packet.crc32() != state.crc32() || packet.painted() != state.painted())
                throw new AssertionError("received map patch differs from server raster state " + (i + 1));
            previousTick = state.serverTick(); previousCursor = state.cursor();
            previousPainted = state.painted(); previousCrc = state.crc32();
        }
    }

    private void takeScreenshot(Minecraft client, String filename, Runnable doneCallback) {
        Screenshot.grab(client.gameDirectory, filename, client.gameRenderer.mainRenderTarget(), 1,
                result -> doneCallback.run());
    }

    private void writeResult(Minecraft client) {
        try {
            List<ServerState> states = readServerStates();
            List<PacketState> packets = packetSnapshot();
            List<Integer> matches = matchServerStates(states, packets);
            validateSequence(states, matches, packets);
            JsonArray packetJson = new JsonArray();
            for (int index : matches) {
                PacketState packet = packets.get(index);
                JsonObject entry = new JsonObject();
                entry.addProperty("map_id", packet.mapId()); entry.addProperty("client_tick", packet.clientTick());
                entry.addProperty("painted", packet.painted()); entry.addProperty("crc32", packet.crc32());
                packetJson.add(entry);
            }
            JsonObject result = new JsonObject();
            result.addProperty("status", "PASS");
            result.addProperty("map_id", mapId.id());
            result.addProperty("matched_changed_packets", matches.size());
            result.addProperty("early_capture", earlyCaptured);
            result.addProperty("final_capture", finalCaptured);
            result.add("matched_packets", packetJson);
            Files.writeString(work.resolve("scanner-map-client-result.json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(result) + "\n");
            Files.writeString(work.resolve("scanner-map-client-done"), "done");
            done = true;
            client.stop();
        } catch (Throwable error) { fail(client, error.toString()); }
    }

    private void fail(Minecraft client, String message) {
        if (done) return;
        done = true;
        failure = message;
        try {
            JsonObject result = new JsonObject(); result.addProperty("status", "FAIL");
            result.addProperty("error", failure);
            Files.writeString(work.resolve("scanner-map-client-result.json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(result) + "\n");
            Files.writeString(work.resolve("scanner-map-client-failed"), failure);
        } catch (Exception ignored) { }
        client.stop();
    }

    private static int painted(byte[] colors) {
        int count = 0;
        for (byte value : colors) if ((value & 255) / 4 != 0) count++;
        return count;
    }

    private static long crc(byte[] data) {
        CRC32 crc = new CRC32(); crc.update(data); return crc.getValue();
    }
}
