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
import java.util.List;

/** Drives and records normal client movement through intangible blocks and into a solid wall. */
public final class CollisionSyncClientProbe implements ClientModInitializer {
    private static final int X = -574, FLOOR_Y = 250, Z = 514, PHASE_TICKS = 100;
    private static final Path OUTPUT = Path.of("collision-sync-client.csv");
    private static final Path READY = Path.of("E:/servers_mew/govnozhevanie/.tools/collision-check/client-ready.txt");
    private static final List<String> rows = new ArrayList<>(360), corrections = new ArrayList<>(32);
    private static int ticks;
    private static int activeTicks;
    private static boolean ready;
    private static boolean finished;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(CollisionSyncClientProbe::tick);
        System.out.println("[collision-sync-client] waiting for fixture");
    }

    public static void recordCorrection(int id, double x, double y, double z) {
        if (!finished) corrections.add(ticks + "," + id + "," + x + "," + y + "," + z);
    }

    private static void tick(Minecraft minecraft) {
        if (finished) return;
        ticks++;
        if (ticks > 1800) { finish(minecraft); return; }
        var player = minecraft.player;
        if (player == null || minecraft.level == null) return;
        ServerData server = minecraft.getCurrentServer();
        if (server != null && server.getResourcePackStatus() != ServerData.ServerPackStatus.ENABLED)
            server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        boolean inFixture = player.getX() >= X - 1 && player.getX() <= X + 10
                && Math.abs(player.getY() - (FLOOR_Y + 1)) < 1.0
                && !minecraft.level.getBlockState(BlockPos.containing(player.getX(), FLOOR_Y, player.getZ())).isAir();
        if (!ready && inFixture) {
            try { Files.createDirectories(READY.getParent()); Files.writeString(READY, "ready"); ready = true; }
            catch (Exception error) { error.printStackTrace(); }
        }
        if (inFixture) activeTicks++;
        if (inFixture && activeTicks > 20 && activeTicks <= 280) {
            minecraft.options.keyUp.setDown(player.getZ() < Z + 6.5);
            if (activeTicks > 100 && activeTicks <= 200) player.setYRot(0);
            minecraft.options.keyDown.setDown(false);
            minecraft.options.keyLeft.setDown(false);
            minecraft.options.keyRight.setDown(false);
            player.setYRot(0); player.setXRot(0); player.setYHeadRot(0);
        } else {
            minecraft.options.keyUp.setDown(false);
        }
        var feet = BlockPos.containing(player.getX(), player.getY(), player.getZ());
        var state = minecraft.level.getBlockState(feet);
        var shape = state.getCollisionShape(minecraft.level, feet, CollisionContext.of(player));
        String phase = player.getX() < X + 2 ? "redstone_wire" : player.getX() < X + 6 ? "short_grass" : "solid_wall";
        rows.add(ticks + "," + phase + "," + player.getX() + "," + player.getY() + "," + player.getZ() + ","
                + player.onGround() + "," + BuiltInRegistries.BLOCK.getKey(state.getBlock()) + "," + shape.toAabbs().size());
        if (activeTicks >= 250) finish(minecraft);
    }

    private static void finish(Minecraft minecraft) {
        if (finished) return;
        finished = true;
        minecraft.options.keyUp.setDown(false);
        try {
            Files.writeString(OUTPUT, "tick,phase,x,y,z,on_ground,inside_block,collision_boxes" + System.lineSeparator()
                    + String.join(System.lineSeparator(), rows));
            JsonObject result = new JsonObject();
            result.addProperty("status", "CAPTURED");
            result.addProperty("ticks", ticks);
            result.addProperty("server_correction_packets", corrections.size());
            result.add("corrections", new com.google.gson.Gson().toJsonTree(corrections));
            Files.writeString(Path.of("collision-sync-client.json"), result.toString());
        } catch (Exception error) { error.printStackTrace(); }
        System.out.println("GV2_COLLISION_SYNC_CLIENT CAPTURED ticks=" + ticks + " corrections=" + corrections.size());
        minecraft.stop();
    }
}
