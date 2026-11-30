package dev.govnoshevanie2;

import com.google.gson.JsonObject;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Drives normal sneak/strafe input and records client prediction for bridging. */
public final class BridgeSyncClientProbe implements ClientModInitializer {
    private static final int X = 8, Y = 200, Z = 8, LANE_GAP = 8, TARGETS = 12, TIMEOUT = 1800;
    private static final Path OUTPUT = Path.of("bridge-sync-client.csv");
    private static final List<String> rows = new ArrayList<>(1200), corrections = new ArrayList<>(64);
    private static int ticks, phase = -1, placed, settle, wallSeenAt = -1, wallRemovedAt = -1;
    private static boolean finished, moving, wallSeen;
    private static boolean authenticated;
    private static boolean readySignalled;
    private static int phaseAge;
    private static final int[] lanePlacements = new int[3];
    private static final boolean CORNER = Boolean.getBoolean("gv2.bridgeCorner");
    private static final List<String> rollbacks = new ArrayList<>();

    public static void recordRollback(BlockPos pos) {
        if (finished || phase < 0 || phase > 2 || pos.getY() != Y || pos.getX() < X + 5 || pos.getX() >= X + 17
                || pos.getZ() != Z + phase * LANE_GAP) return;
        rollbacks.add(ticks + ":" + pos.toShortString());
    }

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(BridgeSyncClientProbe::tick);
        System.out.println("[bridge-sync-client] waiting for fixture");
    }

    public static void recordCorrection(int id, double x, double y, double z) {
        if (!finished) corrections.add(ticks + "," + id + "," + x + "," + y + "," + z);
    }

    private static void tick(Minecraft mc) {
        if (finished) return;
        ticks++;
        if (ticks > TIMEOUT) { finish(mc, "TIMEOUT"); return; }
        var player = mc.player;
        if (player == null || mc.level == null || mc.gameMode == null) return;
        if (CORNER && !authenticated) {
            player.connection.sendCommand("register gv2-isolated-render gv2-isolated-render");
            player.connection.sendCommand("login gv2-isolated-render");
            authenticated = true;
        }
        if (CORNER && !readySignalled && mc.gui.screen() == null && mc.gui.overlay() == null) {
            try {
                Files.writeString(mc.gameDirectory.toPath().getParent().resolve("bridge-client-ready"), "ready");
                readySignalled = true;
            } catch (Exception error) { throw new RuntimeException(error); }
        }
        ServerData server = mc.getCurrentServer();
        if (server != null && server.getResourcePackStatus() != ServerData.ServerPackStatus.ENABLED)
            server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if (player.getY() < Y - 3 || player.getY() > Y + 4) return;
        int detected = Math.round((float)(player.getZ() - Z - .5) / LANE_GAP);
        if (detected < 0 || detected > 3) return;
        if (detected != phase) { phase = detected; placed = 0; settle = 0; phaseAge = 0;moving = false; wallSeenAt = -1; wallRemovedAt = -1; wallSeen = false; }
        if (CORNER && player.isSpectator()) {
            mc.options.keyLeft.setDown(false);mc.options.keyShift.setDown(false);
            BlockPos support = new BlockPos(X + 4, Y, Z + phase * LANE_GAP);
            if (mc.level.getBlockState(support).is(net.minecraft.world.level.block.Blocks.STONE)) {
                try { Files.writeString(mc.gameDirectory.toPath().getParent().resolve("bridge-phase-ready-" + phase), "ready"); }
                catch (Exception error) { throw new RuntimeException(error); }
            }
            phaseAge = 0;return;
        }
        if (CORNER && ++phaseAge < 20) return;
        player.getInventory().setSelectedSlot(0);
        if (CORNER && phase <= 2 && player.getY() < Y + .85) { finish(mc, "FELL_FROM_CORNER");return; }

        if (phase == 3) {
            mc.options.keyLeft.setDown(false); mc.options.keyUp.setDown(false); mc.options.keyDown.setDown(false);
            mc.options.keyRight.setDown(false);
            BlockPos floor = new BlockPos(14, Y, Z + 3 * LANE_GAP);
            BlockPos wall = floor.above();
            var wallState = mc.level.getBlockState(wall);
            if (!wallState.isAir()) {
                if (!wallSeen) { wallSeen = true; wallSeenAt = ticks; }
                mc.options.keyShift.setDown(true);
                Vec3 hitPoint = new Vec3(14.5, Y + 1.0, Z + 3 * LANE_GAP + .5);
                Vec3 eye = player.getEyePosition();
                double dx = hitPoint.x - eye.x, dz = hitPoint.z - eye.z;
                float yaw = (float)Math.toDegrees(Math.atan2(-dx, dz));
                float pitch = (float)-Math.toDegrees(Math.atan2(hitPoint.y - eye.y, Math.hypot(dx, dz)));
                player.setYRot(yaw); player.setYHeadRot(yaw); player.setXRot(pitch);
            } else if (!wallSeen) {
                mc.options.keyShift.setDown(true);
                Vec3 hitPoint = new Vec3(14.5, Y + 1.0, Z + 3 * LANE_GAP + .5);
                Vec3 eye = player.getEyePosition();
                double dx = hitPoint.x - eye.x, dz = hitPoint.z - eye.z;
                float yaw = (float)Math.toDegrees(Math.atan2(-dx, dz));
                float pitch = (float)-Math.toDegrees(Math.atan2(hitPoint.y - eye.y, Math.hypot(dx, dz)));
                player.setYRot(yaw); player.setYHeadRot(yaw); player.setXRot(pitch);
                if (++settle >= 2) {
                    BlockHitResult hit = new BlockHitResult(hitPoint, Direction.UP, floor, false);
                    mc.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
                    settle = 0;
                }
            } else {
                if (wallRemovedAt < 0) wallRemovedAt = ticks;
                if (ticks - wallRemovedAt < 20) mc.options.keyShift.setDown(true);
                else {
                    mc.options.keyShift.setDown(false); player.setYRot(0); player.setYHeadRot(0); player.setXRot(0);
                    mc.options.keyLeft.setDown(true);
                    if (player.getX() >= 16.5) finish(mc, "CAPTURED");
                }
            }
            BlockPos feet = BlockPos.containing(player.getX(), player.getY() - .01, player.getZ());
            var feetState = mc.level.getBlockState(feet);
            rows.add(ticks + ",3,0," + player.getX() + "," + player.getY() + "," + player.getZ() + ","
                    + player.onGround() + "," + !feetState.getCollisionShape(mc.level, feet, CollisionContext.of(player)).isEmpty()
                    + "," + (wallState.isAir() ? 0 : 1) + "," + player.getInventory().getItem(0).getCount()
                    + "," + wallSeen + "," + wallState.isAir() + "," + BuiltInRegistries.BLOCK.getKey(feetState.getBlock()));
            return;
        }

        int laneX = X, laneZ=Z+phase*LANE_GAP;
        BlockPos target = new BlockPos(laneX + 4 + placed, Y, laneZ);
        BlockPos resultPos = target.east();
        mc.options.keyShift.setDown(true);
        mc.options.keyUp.setDown(false); mc.options.keyDown.setDown(false);
        mc.options.keyRight.setDown(false);
        var worldState = mc.level.getBlockState(resultPos);
        if (!worldState.isAir()) {
            placed++; settle = 0; moving = false;
            lanePlacements[phase] = Math.max(lanePlacements[phase], placed);
        } else if (placed < TARGETS && player.getX() < target.getX() + 1.25) {
            player.setYRot(0);player.setYHeadRot(0);player.setXRot(70);
            mc.options.keyLeft.setDown(true); moving = true;
        } else if (placed < TARGETS) {
            mc.options.keyLeft.setDown(CORNER); moving = CORNER;
            Vec3 hitPoint = new Vec3(target.getX() + 1.0, Y + .5, laneZ + .5);
            Vec3 eye = player.getEyePosition();
            double dx = hitPoint.x - eye.x, dz = hitPoint.z - eye.z;
            float yaw = (float)(Math.toDegrees(Math.atan2(-dx, dz)));
            float pitch = (float)(-Math.toDegrees(Math.atan2(hitPoint.y - eye.y, Math.hypot(dx, dz))));
            player.setYRot(yaw); player.setYHeadRot(yaw); player.setXRot(pitch);
            if (CORNER) { player.setYRot(0);player.setYHeadRot(0);player.setXRot(70); }
            if (++settle >= 2) {
                BlockHitResult hit = new BlockHitResult(hitPoint, Direction.EAST, target, false);
                mc.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
                settle = 0;
            }
        } else {
            mc.options.keyLeft.setDown(false);
            settle++;
        }
        BlockPos feet = BlockPos.containing(player.getX(), player.getY() - .01, player.getZ());
        var state = mc.level.getBlockState(feet);
        var shape = state.getCollisionShape(mc.level, feet, CollisionContext.of(player));
        rows.add(ticks + "," + phase + "," + placed + "," + player.getX() + "," + player.getY() + "," + player.getZ()
                + "," + player.onGround() + "," + !shape.isEmpty() + "," + (mc.level.getBlockState(resultPos).isAir() ? 0 : 1)
                + "," + player.getInventory().getItem(0).getCount() + ",false,false," + BuiltInRegistries.BLOCK.getKey(state.getBlock()));
    }

    private static void finish(Minecraft mc, String status) {
        if (finished) return;
        if (CORNER && status.equals("CAPTURED") && java.util.Arrays.stream(lanePlacements).anyMatch(n -> n < TARGETS))
            status = "FAIL_INCOMPLETE_LANES";
        finished = true;
        mc.options.keyLeft.setDown(false); mc.options.keyShift.setDown(false);
        mc.options.keyUp.setDown(false); mc.options.keyDown.setDown(false); mc.options.keyRight.setDown(false);
        try {
            Files.write(OUTPUT, joinRows(status));
            JsonObject result = new JsonObject(); result.addProperty("status", status); result.addProperty("ticks", ticks);
            result.addProperty("server_correction_packets", corrections.size());
            result.add("corrections", new com.google.gson.Gson().toJsonTree(corrections));
            result.add("prediction_rollbacks", new com.google.gson.Gson().toJsonTree(rollbacks));
            result.addProperty("corner", CORNER);
            result.add("lane_placements", new com.google.gson.Gson().toJsonTree(lanePlacements));
            Files.writeString(Path.of("bridge-sync-client.json"), result.toString());
        } catch (Exception e) { e.printStackTrace(); }
        System.out.println("GV2_BRIDGE_SYNC_CLIENT " + status + " ticks=" + ticks + " corrections=" + corrections.size());
        mc.stop();
    }

    private static List<String> joinRows(String status) {
        List<String> out = new ArrayList<>(rows.size() + 1); out.add("status=" + status); out.add("tick,phase,placed,x,y,z,on_ground,foot_collision,target_predicted,stone_slot_count,wall_seen,wall_air,foot_block"); out.addAll(rows); return out;
    }
}
