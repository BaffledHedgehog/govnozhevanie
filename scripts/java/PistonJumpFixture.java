package dev.govnoshevanie2;

import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Disposable native-piston and Grim correction fixture for a vanilla client. */
public final class PistonJumpFixture implements ModInitializer {
    private static final String PLAYER_NAME = "GV2BloomTest";
    private static final int X = 72, Z = 50, FLOOR_Y = 248;
    private static final List<Trial> TRIALS = List.of(
            new Trial(Direction.EAST, false), new Trial(Direction.EAST, true),
            new Trial(Direction.UP, false), new Trial(Direction.UP, true));
    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final List<ChunkPos> addedForceload = new ArrayList<>(1);
    private final JsonArray serverTrialReports = new JsonArray();
    private JsonObject preFlightGrimState = new JsonObject();
    private JsonObject activeGrimBefore = new JsonObject();
    private Path work, stateFile, readyFile, ackFile, resultFile;
    private String runId;
    private MinecraftServer server;
    private ServerLevel level, returnLevel;
    private ServerPlayer player;
    private Vec3 returnPosition;
    private float returnYaw, returnPitch;
    private GameType returnMode;
    private boolean returnFlying, returnMayfly;
    private boolean fixtureWritten, finished, prepared, arming, active, flight;
    private boolean serverBaselineGrounded, grimMonitored;
    private double serverBaselineY, serverMaxY, serverMinY;
    private int age, trialIndex = -1, phaseTicks;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(this::start);
        ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> { if (stopping == server) cleanup(); });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, ignored) -> {
            if (handler.player == player && server != null) server.execute(() -> {
                if (matching(resultFile, "runId", runId)) finish("CAPTURED");
                else cleanup();
            });
        });
        System.out.println("[piston-jump-fixture] waiting for " + PLAYER_NAME);
    }

    private void start(MinecraftServer started) {
        server = started;
        level = started.overworld();
        work = Path.of(System.getProperty("gv2.jumpWork", "../.tools/piston-jump-check")).toAbsolutePath().normalize();
        stateFile = work.resolve("state.json");
        readyFile = work.resolve("client-ready.json");
        ackFile = work.resolve("client-ack.json");
        resultFile = work.resolve("client-result.json");
        runId = Long.toUnsignedString(System.currentTimeMillis()) + "-" + Integer.toHexString(System.identityHashCode(this));
        ChunkPos chunk = new ChunkPos(X >> 4, Z >> 4);
        if (!level.getForceLoadedChunks().contains(chunk.pack())) {
            level.setChunkForced(chunk.x(), chunk.z(), true);
            addedForceload.add(chunk);
        }
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        writeJson(work.resolve("server-ready.json"), json("runId", runId));
        System.out.println("[piston-jump-fixture] run=" + runId + " work=" + work);
    }

    private void tick(MinecraftServer ticking) {
        if (finished || ticking != server) return;
        if (++age > 3200) { finish("TIMEOUT"); return; }
        if (player == null) {
            player = server.getPlayerList().getPlayerByName(PLAYER_NAME);
            if (player == null) return;
            returnPosition = player.position(); returnYaw = player.getYRot(); returnPitch = player.getXRot();
            returnLevel = player.level(); returnMode = player.gameMode.getGameModeForPlayer();
            returnFlying = player.getAbilities().flying; returnMayfly = player.getAbilities().mayfly;
            player.setGameMode(GameType.SURVIVAL);
            player.getAbilities().flying = false; player.getAbilities().mayfly = false; player.onUpdateAbilities();
            player.setHealth(player.getMaxHealth()); player.getFoodData().setFoodLevel(20); player.clearFire();
            System.out.println("[piston-jump-fixture] connected; waiting for fresh settled client marker");
            return;
        }
        if (!prepared) {
            if (!matching(readyFile, "runId", runId) || level.getChunkSource().getChunkNow(X >> 4, Z >> 4) == null) return;
            if (!prepareFootprint()) { finish("FIXTURE_AREA_OCCUPIED"); return; }
            startTrial(0);
            return;
        }
        if (++phaseTicks > 500) { finish("STAGE_TIMEOUT"); return; }

        if (arming) {
            if (!matching(ackFile, "runId", runId, "trial", trialIndex, "stage", "armed")) return;
            Trial trial = TRIALS.get(trialIndex);
            serverBaselineY = serverMaxY = serverMinY = player.getY();
            serverBaselineGrounded = player.onGround();
            activeGrimBefore = grimSnapshot(currentGrimPlayer());
            if (trial.retract) set(powerPos(trial.direction), Blocks.AIR.defaultBlockState());
            else set(powerPos(trial.direction), Blocks.REDSTONE_BLOCK.defaultBlockState());
            active = true; arming = false; phaseTicks = 0;
            publish("trial", trialIndex, trial.direction.getName(), trial.retract ? "retract" : "extend");
            System.out.println("[piston-jump-fixture] active trial=" + trialIndex + " dir=" + trial.direction + " retract=" + trial.retract);
            return;
        }
        if (active) {
            serverMaxY = Math.max(serverMaxY, player.getY());
            serverMinY = Math.min(serverMinY, player.getY());
            if (matching(ackFile, "runId", runId, "trial", trialIndex, "stage", "trial_done")) {
                Trial trial = TRIALS.get(trialIndex);
                JsonObject report = new JsonObject();
                report.addProperty("index", trialIndex); report.addProperty("direction", trial.direction.getName());
                report.addProperty("action", trial.retract ? "retract" : "extend");
                report.addProperty("baseline_y", serverBaselineY); report.addProperty("max_y", serverMaxY);
                report.addProperty("min_y", serverMinY); report.addProperty("rise", serverMaxY - serverBaselineY);
                report.addProperty("baseline_on_ground", serverBaselineGrounded);
                report.addProperty("final_on_ground", player.onGround());
                JsonObject grimAfter = grimSnapshot(currentGrimPlayer());
                report.add("grim_before", activeGrimBefore);
                report.add("grim_after", grimAfter);
                report.add("grim_check_changes", grimCheckChanges(activeGrimBefore, grimAfter));
                serverTrialReports.add(report);
                active = false;
                if (trialIndex + 1 < TRIALS.size()) startTrial(trialIndex + 1);
                else startFlight();
            }
            return;
        }
        if (flight) {
            if (matching(resultFile, "runId", runId)) finish("CAPTURED");
            return;
        }
        if (arming || !prepared) return;

        if (phaseTicks == 1 && trialIndex >= 0) {
            // For retraction, move the piston to its extended resting state before placing the player.
            Trial trial = TRIALS.get(trialIndex);
            if (trial.retract) set(powerPos(trial.direction), Blocks.REDSTONE_BLOCK.defaultBlockState());
        }
        if (trialIndex >= 0) {
            Trial trial = TRIALS.get(trialIndex);
            if (trial.retract && !isExtendedResting(trial)) return;
            if ((!trial.retract || isExtendedResting(trial)) && phaseTicks >= (trial.retract ? 8 : 30)) {
                teleportToTrial(trial);
                arming = true; phaseTicks = 0;
                publish("armed", trialIndex, trial.direction.getName(), trial.retract ? "retract" : "extend");
            }
        }
    }

    private boolean prepareFootprint() {
        List<BlockPos> cells = new ArrayList<>(45);
        for (int x = X - 2; x <= X + 2; x++) for (int z = Z - 2; z <= Z + 2; z++) cells.add(new BlockPos(x, FLOOR_Y, z));
        for (int y = FLOOR_Y + 1; y <= FLOOR_Y + 4; y++)
            for (int x = X - 2; x <= X + 3; x++) for (int z = Z - 2; z <= Z + 2; z++) cells.add(new BlockPos(x, y, z));
        for (BlockPos pos : cells) {
            if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null) {
                System.err.println("[piston-jump-fixture] occupied cell " + pos + "=" + level.getBlockState(pos));
                return false;
            }
            originals.put(pos.immutable(), level.getBlockState(pos));
        }
        fixtureWritten = true;
        for (int x = X - 2; x <= X + 2; x++) for (int z = Z - 2; z <= Z + 2; z++)
            set(new BlockPos(x, FLOOR_Y, z), Blocks.STONE.defaultBlockState());
        prepared = true;
        return true;
    }

    private void startTrial(int index) {
        clearRig();
        trialIndex = index; phaseTicks = 0;
        Trial trial = TRIALS.get(index);
        BlockPos base = basePos(trial.direction);
        set(base, Blocks.STICKY_PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, trial.direction));
        set(sourcePos(trial.direction), Blocks.LODESTONE.defaultBlockState());
        if (!trial.retract) {
            teleportToTrial(trial);
            System.out.println("[piston-jump-fixture] prepared trial=" + index + " extend");
        } else {
            set(powerPos(trial.direction), Blocks.REDSTONE_BLOCK.defaultBlockState());
            System.out.println("[piston-jump-fixture] extending for retract trial=" + index);
        }
    }

    private boolean isExtendedResting(Trial trial) {
        BlockPos destination = destinationPos(trial.direction);
        return level.getBlockState(destination).is(Blocks.LODESTONE)
                && level.getBlockEntity(destination) == null
                && level.getBlockState(basePos(trial.direction)).getValue(PistonBaseBlock.EXTENDED)
                && movingEntity(trial.direction) == null;
    }

    private void teleportToTrial(Trial trial) {
        double x = X + .5, y = trial.direction == Direction.UP
                ? FLOOR_Y + (trial.retract ? 4 : 3) : FLOOR_Y + 2;
        if (trial.direction == Direction.EAST) x = X + (trial.retract ? 2.5 : 1.5);
        player.teleportTo(level, x, y, Z + .5, Set.of(), 0, 0, false);
        player.setDeltaMovement(Vec3.ZERO); player.resetFallDistance();
    }

    private void startFlight() {
        var grim = currentGrimPlayer();
        grimMonitored = grim != null;
        preFlightGrimState = grimSnapshot(grim);
        clearRig();
        player.teleportTo(level, X + .5, FLOOR_Y + 5, Z + .5, Set.of(), 0, 0, false);
        player.setDeltaMovement(Vec3.ZERO); player.resetFallDistance();
        player.setGameMode(GameType.SURVIVAL);
        player.getAbilities().flying = false; player.getAbilities().mayfly = false; player.onUpdateAbilities();
        flight = true; phaseTicks = 0;
        publish("flight", TRIALS.size(), "none", "artificial_upward_motion");
        System.out.println("[piston-jump-fixture] flight_positive started grim_monitored=" + grimMonitored);
    }

    private ac.grim.grimac.player.GrimPlayer currentGrimPlayer() {
        return player == null ? null : ac.grim.grimac.GrimAPI.INSTANCE.getPlayerDataManager().getPlayer(player.getUUID());
    }

    /** Captures only positive VL entries plus aggregate setback state, keeping per-trial output bounded. */
    private static JsonObject grimSnapshot(ac.grim.grimac.player.GrimPlayer grim) {
        JsonObject snapshot = new JsonObject();
        if (grim == null) { snapshot.addProperty("monitored", false); return snapshot; }
        snapshot.addProperty("monitored", true);
        JsonObject activeViolations = new JsonObject();
        Map<String, Double> sorted = new TreeMap<>();
        double total = 0;
        int checkCount = 0;
        for (ac.grim.grimac.api.AbstractCheck check : grim.checkManager.checks) {
            checkCount++;
            double violations = check.getViolations();
            total += violations;
            if (violations > 0.0001) sorted.put(check.getCheckName(), violations);
        }
        sorted.forEach(activeViolations::addProperty);
        snapshot.addProperty("check_count", checkCount);
        snapshot.addProperty("total_violations", total);
        snapshot.add("active_check_vl", activeViolations);
        var setback = grim.checkManager.getSetbackUtil();
        snapshot.addProperty("sending_setback", setback.isSendingSetback);
        snapshot.addProperty("pending_teleports", setback.pendingTeleports.size());
        snapshot.addProperty("required_setback_present", setback.getRequiredSetBack() != null);
        return snapshot;
    }

    private static JsonObject grimCheckChanges(JsonObject before, JsonObject after) {
        JsonObject previous = before.has("active_check_vl") ? before.getAsJsonObject("active_check_vl") : new JsonObject();
        JsonObject current = after.has("active_check_vl") ? after.getAsJsonObject("active_check_vl") : new JsonObject();
        TreeSet<String> names = new TreeSet<>();
        previous.keySet().forEach(names::add); current.keySet().forEach(names::add);
        JsonObject changes = new JsonObject();
        for (String name : names) {
            double oldVl = previous.has(name) ? previous.get(name).getAsDouble() : 0;
            double newVl = current.has(name) ? current.get(name).getAsDouble() : 0;
            if (Math.abs(newVl - oldVl) < 0.0001) continue;
            JsonObject item = new JsonObject();
            item.addProperty("before", oldVl); item.addProperty("after", newVl); item.addProperty("delta", newVl - oldVl);
            changes.add(name, item);
        }
        return changes;
    }

    private void clearRig() {
        for (BlockPos pos : rigPositions()) set(pos, Blocks.AIR.defaultBlockState());
    }

    private List<BlockPos> rigPositions() {
        List<BlockPos> result = new ArrayList<>(8);
        for (int x = X; x <= X + 2; x++) for (int y = FLOOR_Y + 1; y <= FLOOR_Y + 3; y++) result.add(new BlockPos(x, y, Z));
        result.add(new BlockPos(X, FLOOR_Y + 1, Z + 1));
        result.add(new BlockPos(X + 1, FLOOR_Y + 1, Z));
        return result;
    }

    private PistonMovingBlockEntity movingEntity(Direction direction) {
        for (BlockPos pos : List.of(sourcePos(direction), destinationPos(direction))) {
            if (level.getBlockEntity(pos) instanceof PistonMovingBlockEntity moving
                    && moving.getMovedState().is(Blocks.LODESTONE)) return moving;
        }
        return null;
    }

    private BlockPos basePos(Direction direction) { return new BlockPos(X, FLOOR_Y + 1, Z); }
    private BlockPos sourcePos(Direction direction) { return direction == Direction.UP ? new BlockPos(X, FLOOR_Y + 2, Z) : new BlockPos(X + 1, FLOOR_Y + 1, Z); }
    private BlockPos destinationPos(Direction direction) { return direction == Direction.UP ? sourcePos(direction).above() : sourcePos(direction).relative(Direction.EAST); }
    private BlockPos powerPos(Direction direction) { return direction == Direction.UP ? new BlockPos(X + 1, FLOOR_Y + 1, Z) : new BlockPos(X, FLOOR_Y + 1, Z + 1); }
    private void set(BlockPos pos, BlockState state) { level.setBlock(pos, state, 3); }

    private void publish(String stage, int trial, String direction, String action) {
        JsonObject state = json("runId", runId);
        state.addProperty("stage", stage); state.addProperty("trial", trial);
        state.addProperty("direction", direction); state.addProperty("action", action);
        state.addProperty("serverTick", server.getTickCount());
        writeJson(stateFile, state);
    }

    private static JsonObject json(String key, String value) { JsonObject result = new JsonObject(); result.addProperty(key, value); return result; }
    private static boolean matching(Path path, String key, Object value) { return matching(path, key, value, null, null); }
    private static boolean matching(Path path, String key, Object value, String key2, Object value2) {
        try {
            JsonObject json = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
            if (!value.equals(json.get(key).getAsString())) return false;
            return key2 == null || (value2.equals(key2.equals("trial") ? json.get(key2).getAsInt() : json.get(key2).getAsString()));
        } catch (Exception ignored) { return false; }
    }
    private static boolean matching(Path path, String runKey, String runValue, String intKey, int intValue,
                                    String textKey, String textValue) {
        try {
            JsonObject json = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
            return runValue.equals(json.get(runKey).getAsString())
                    && intValue == json.get(intKey).getAsInt()
                    && textValue.equals(json.get(textKey).getAsString());
        } catch (Exception ignored) { return false; }
    }
    private static void writeJson(Path path, JsonObject json) {
        try { Files.createDirectories(path.getParent()); Files.writeString(path, json.toString()); }
        catch (Exception error) { System.err.println("[piston-jump-fixture] marker_write_failed=" + error); }
    }

    private void finish(String status) {
        if (finished) return;
        finished = true;
        try {
            if (fixtureWritten) {
                clearRig();
                for (var entry : originals.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
                fixtureWritten = false;
            }
            if (player != null && player.connection != null && returnPosition != null) {
                player.teleportTo(returnLevel, returnPosition.x, returnPosition.y, returnPosition.z, Set.of(), returnYaw, returnPitch, false);
                player.setGameMode(returnMode); player.getAbilities().flying = returnFlying;
                player.getAbilities().mayfly = returnMayfly; player.onUpdateAbilities();
            }
            JsonObject report = new JsonObject();
            report.addProperty("runId", runId == null ? "none" : runId);
            report.addProperty("status", status); report.addProperty("grimMonitored", grimMonitored);
            report.add("preFlightGrimState", preFlightGrimState);
            report.add("trials", serverTrialReports);
            writeJson(work.resolve("server-result.json"), report);
        } catch (Throwable error) { System.err.println("[piston-jump-fixture] cleanup_failed=" + error); }
        finally {
            for (ChunkPos chunk : addedForceload) level.setChunkForced(chunk.x(), chunk.z(), false);
            System.out.println("[piston-jump-fixture] " + status + " run=" + runId + " ticks=" + age + " restored=true");
            if (server != null && server.isRunning()) server.halt(false);
        }
    }

    private void cleanup() { if (!finished && level != null) finish("STOPPING"); }
    private record Trial(Direction direction, boolean retract) {}
}
