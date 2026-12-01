package dev.govnoshevanie2;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Drives ordinary jump input and records piston motion and Grim position corrections. */
public final class PistonJumpClientProbe implements ClientModInitializer {
    private static final Path WORK = Path.of(System.getProperty("gv2.jumpWork", "../.tools/piston-jump-check"))
            .toAbsolutePath().normalize();
    private static final Path SERVER_READY = WORK.resolve("server-ready.json");
    private static final Path CLIENT_READY = WORK.resolve("client-ready.json");
    private static final Path STATE = WORK.resolve("state.json");
    private static final Path ACK = WORK.resolve("client-ack.json");
    private static final Path RESULT = WORK.resolve("client-result.json");
    private static final List<TrialResult> TRIALS = new ArrayList<>(7);
    private static final List<String> CORRECTIONS = new ArrayList<>(32);
    private static String runId;
    private static String stage = "";
    private static int trialIndex = -1;
    private static int ticks, settledTicks, stageTicks, jumpHeld, trialCorrections, settledCorrections, flightCorrections;
    private static int trialSamples, groundedSamples, movingBlockEntitiesPeak;
    private static double baselineY, maxY, minY;
    private static boolean readyWritten, finished, sawMovingLodestone, authenticated, baselineOnGround, armedAckWritten;

    @Override public void onInitializeClient() {
        ClientTickEvents.START_CLIENT_TICK.register(PistonJumpClientProbe::tick);
        System.out.println("[piston-jump-client] waiting for isolated server fixture");
    }

    /** Called by the isolated mixin; setup and trial teleports are excluded by stage. */
    public static void recordCorrection(int packetId, double x, double y, double z) {
        if (finished) return;
        if (stage.equals("trial")) {
            trialCorrections++;
            System.out.println("[piston-jump-client] correction trial="+trialIndex+" age="+stageTicks+" id="+packetId+" xyz="+x+","+y+","+z);
            if (stageTicks >= 40) settledCorrections++;
            CORRECTIONS.add("trial," + trialIndex + "," + ticks + "," + packetId + "," + x + "," + y + "," + z);
        } else if (stage.equals("flight")) {
            flightCorrections++;
            CORRECTIONS.add("flight," + ticks + "," + packetId + "," + x + "," + y + "," + z);
        }
    }

    private static void tick(Minecraft mc) {
        if (finished) return;
        ticks++;
        if (ticks > 6000) { finish(mc, "TIMEOUT"); return; }
        ServerData server = mc.getCurrentServer();
        if (server != null && server.getResourcePackStatus() != ServerData.ServerPackStatus.ENABLED)
            server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if (mc.player == null || mc.level == null) { settledTicks = 0; return; }
        if (mc.player.isDeadOrDying()) { mc.player.respawn(); return; }
        if (mc.gui.screen() != null || mc.gui.overlay() != null) {
            releaseJump(mc); settledTicks = 0; return;
        }
        if (!authenticated) {
            mc.player.connection.sendCommand("register gv2-isolated-render gv2-isolated-render");
            mc.player.connection.sendCommand("login gv2-isolated-render");
            authenticated = true;
        }

        if (runId == null) {
            JsonObject ready = read(SERVER_READY);
            if (ready == null || !ready.has("runId")) return;
            runId = ready.get("runId").getAsString();
        }
        if (!readyWritten) {
            if (++settledTicks < 60) return;
            JsonObject marker = json("runId", runId);
            marker.addProperty("settledTicks", settledTicks);
            marker.addProperty("clientTick", ticks);
            write(CLIENT_READY, marker);
            readyWritten = true;
            System.out.println("[piston-jump-client] stable client marker written");
        }

        JsonObject command = read(STATE);
        if (command != null && command.has("runId") && runId.equals(command.get("runId").getAsString())) {
            String nextStage = command.get("stage").getAsString();
            int nextTrial = command.get("trial").getAsInt();
            if (nextStage.equals("armed") && trialIndex != nextTrial && !hasResult(nextTrial)) {
                stage = "armed"; trialIndex = nextTrial; stageTicks = 0; armedAckWritten = false;
                trialSamples = groundedSamples = trialCorrections = 0;
                movingBlockEntitiesPeak = 0;
                sawMovingLodestone = false;
            } else if (nextStage.equals("trial") && trialIndex == nextTrial && !hasResult(nextTrial) && !stage.equals("trial")) {
                stage = "trial"; trialIndex = nextTrial; stageTicks = 0; jumpHeld = 0;
                trialCorrections = settledCorrections = 0;
            } else if (nextStage.equals("flight") && !stage.equals("flight")) {
                releaseJump(mc); stage = "flight"; stageTicks = 0; flightCorrections = 0;
                System.out.println("[piston-jump-client] positive flight control started");
            }
        }

        if (stage.equals("armed")) {
            stageTicks++;
            if (!armedAckWritten && stageTicks >= 20 && (mc.player.onGround() || stageTicks >= 40)) {
                baselineY = mc.player.getY(); maxY = baselineY; minY = baselineY;
                baselineOnGround = mc.player.onGround();
                writeAck("armed", trialIndex);
                armedAckWritten = true;
            }
        } else if (stage.equals("trial")) {
            stageTicks++;
            observeMovingLodestone(mc);
            double y = mc.player.getY();
            maxY = Math.max(maxY, y); minY = Math.min(minY, y);
            trialSamples++;
            if (mc.player.onGround()) groundedSamples++;
            if (trialIndex != 2 && trialIndex != 3 && trialIndex != 5 && trialIndex != 6 && stageTicks <= 2) {
                mc.options.keyJump.setDown(true);
                jumpHeld++;
            } else releaseJump(mc);
            if (stageTicks >= 100) completeTrial(mc);
        } else if (stage.equals("flight")) {
            stageTicks++;
            releaseJump(mc);
            if (stageTicks > 10 && stageTicks <= 190) {
                var velocity = mc.player.getDeltaMovement();
                mc.player.setDeltaMovement(velocity.x, .35, velocity.z);
            }
            if (stageTicks >= 200) finish(mc, "CAPTURED");
        } else {
            releaseJump(mc);
        }
    }

    private static void observeMovingLodestone(Minecraft mc) {
        int movingCount = 0;
        for (int x = 72; x <= 74; x++) for (int y = 249; y <= 274; y++) {
            BlockPos pos = new BlockPos(x, y, 50);
            if (mc.level.getBlockEntity(pos) instanceof PistonMovingBlockEntity moving
                    && (moving.getMovedState().is(Blocks.LODESTONE)
                    || moving.getMovedState().is(Blocks.STONE)
                    || moving.getMovedState().is(Blocks.NOTE_BLOCK)
                    && moving.getMovedState().getValue(NoteBlock.NOTE) > 0)) {
                sawMovingLodestone = true;
                movingCount++;
            }
        }
        movingBlockEntitiesPeak = Math.max(movingBlockEntitiesPeak, movingCount);
    }

    private static void completeTrial(Minecraft mc) {
        releaseJump(mc);
        double rise = maxY - baselineY;
        JsonObject result = new JsonObject();
        result.addProperty("index", trialIndex);
        result.addProperty("direction", trialIndex < 2 ? "east" : "up");
        result.addProperty("action", (trialIndex == 1 || trialIndex == 4) ? "retract" : "extend");
        result.addProperty("moved_block", trialIndex == 3 ? "govnoshevanie2:serenotenous_ore"
                : trialIndex >= 5 ? "minecraft:stone" : "minecraft:lodestone");
        result.addProperty("stack_height", trialIndex == 5 ? 13 : trialIndex == 6 ? 20 : 1);
        result.addProperty("jump_input_ticks", jumpHeld);
        result.addProperty("jump_requested", trialIndex != 2 && trialIndex != 3 && trialIndex != 5 && trialIndex != 6);
        result.addProperty("baseline_y", baselineY);
        result.addProperty("max_y", maxY);
        result.addProperty("min_y", minY);
        result.addProperty("rise", rise);
        result.addProperty("samples", trialSamples);
        result.addProperty("grounded_samples", groundedSamples);
        result.addProperty("baseline_on_ground", baselineOnGround);
        result.addProperty("moving_lodestone_be_observed", sawMovingLodestone);
        result.addProperty("moving_block_entities_peak", movingBlockEntitiesPeak);
        result.addProperty("correction_packets", trialCorrections);
        result.addProperty("settled_correction_packets", settledCorrections);
        result.addProperty("passed", baselineOnGround && rise > .8 && trialCorrections == 0
                && settledCorrections == 0 && sawMovingLodestone);
        TRIALS.add(new TrialResult(result));
        System.out.println("[piston-jump-client] trial=" + trialIndex + " rise=" + rise
                + " corrections=" + trialCorrections + " settled_corrections=" + settledCorrections
                + " moving_lodestone=" + sawMovingLodestone);
        stage = "waiting"; stageTicks = 0;
        writeAck("trial_done", trialIndex);
    }

    private static void writeAck(String ackStage, int index) {
        JsonObject ack = json("runId", runId);
        ack.addProperty("stage", ackStage); ack.addProperty("trial", index); ack.addProperty("clientTick", ticks);
        write(ACK, ack);
    }

    private static boolean hasResult(int index) {
        return TRIALS.stream().anyMatch(trial -> trial.json.get("index").getAsInt() == index);
    }

    private static void finish(Minecraft mc, String reason) {
        if (finished) return;
        finished = true;
        releaseJump(mc);
        JsonObject result = new JsonObject();
        result.addProperty("runId", runId == null ? "none" : runId);
        result.addProperty("status", reason);
        result.addProperty("clientTicks", ticks);
        result.addProperty("flightCorrectionPackets", flightCorrections);
        result.addProperty("positiveFlightObserved", flightCorrections > 0);
        JsonArray trialArray = new JsonArray();
        for (TrialResult trial : TRIALS) trialArray.add(trial.json);
        result.add("trials", trialArray);
        result.add("corrections", new com.google.gson.Gson().toJsonTree(CORRECTIONS));
        write(RESULT, result);
        JsonObject ack = json("runId", runId == null ? "none" : runId);
        ack.addProperty("stage", "complete"); ack.addProperty("clientTick", ticks);
        write(ACK, ack);
        long passingTrials = TRIALS.stream().filter(t -> t.json.get("passed").getAsBoolean()).count();
        System.out.println("[piston-jump-client] " + reason + " trials=" + TRIALS.size()
                + " passed=" + passingTrials + " flightCorrections=" + flightCorrections);
        mc.stop();
    }

    private static void releaseJump(Minecraft mc) { mc.options.keyJump.setDown(false); }
    private static JsonObject json(String key, String value) { JsonObject result = new JsonObject(); result.addProperty(key, value); return result; }
    private static JsonObject read(Path path) {
        try { return JsonParser.parseString(Files.readString(path)).getAsJsonObject(); }
        catch (Exception ignored) { return null; }
    }
    private static void write(Path path, JsonObject json) {
        try { Files.createDirectories(path.getParent()); Files.writeString(path, json.toString()); }
        catch (Exception error) { System.err.println("[piston-jump-client] marker_write_failed=" + error); }
    }
    private record TrialResult(JsonObject json) {}
}
