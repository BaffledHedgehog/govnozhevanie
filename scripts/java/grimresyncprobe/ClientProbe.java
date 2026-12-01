import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.Set;

/** Real client runner: authenticates, detects each respawn, and places one normal block. */
public final class ClientProbe implements ClientModInitializer {
    private static final String PASSWORD = "gv2-resync-probe-only";
    private final Set<String> placedDimensions = new HashSet<>();
    private String previousDimension;
    private String pendingDimension;
    private int age;
    private int pendingAge;
    private int placementAttempts;
    private BlockPos aimedBlock;
    private BlockPos predictedBlock;
    private boolean registered;
    private boolean loggedIn;
    private boolean stopSent;
    private boolean stopped;
    private int afterLastPlace;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        System.out.println("GV2_GRIM_CLIENT_PROBE_READY");
    }

    private void tick(Minecraft minecraft) {
        if (stopped) return;
        age++;
        var server = minecraft.getCurrentServer();
        if (server != null && server.getResourcePackStatus() != ServerData.ServerPackStatus.ENABLED) {
            server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        }
        if (minecraft.player == null || minecraft.level == null) return;
        String dimension = minecraft.level.dimension().identifier().toString();
        if (previousDimension == null) {
            previousDimension = dimension;
        } else if (!previousDimension.equals(dimension)) {
            previousDimension = dimension;
            pendingDimension = dimension;
            pendingAge = 0;
            placementAttempts = 0;
            aimedBlock = null; predictedBlock = null;
            System.out.println("GV2_GRIM_CLIENT_DIMENSION " + dimension);
        }

        if (!registered && age >= 40) {
            minecraft.player.connection.sendCommand("register " + PASSWORD + " " + PASSWORD);
            registered = true;
            System.out.println("GV2_GRIM_CLIENT_REGISTER_SENT");
        }
        if (registered && !loggedIn && age >= 65) {
            minecraft.player.connection.sendCommand("login " + PASSWORD);
            loggedIn = true;
            System.out.println("GV2_GRIM_CLIENT_LOGIN_SENT");
        }
        if (loggedIn && Boolean.getBoolean("gv2.stopAfterLogin") && !stopSent && age >= 100) {
            minecraft.player.connection.sendCommand("stop");
            stopSent = true;
            System.out.println("GV2_GRIM_CLIENT_STOP_SENT");
            return;
        }
        if (!loggedIn) return;
        if (pendingDimension != null) {
            pendingAge++;
            if (pendingAge % 10 == 0) tryPlace(minecraft);
            if (pendingAge >= 300 && pendingDimension != null) {
                stopped = true;
                System.err.println("GV2_GRIM_CLIENT_FAIL no_place dimension=" + pendingDimension);
                minecraft.stop();
            }
            return;
        }
        if (placedDimensions.size() >= 2 && ++afterLastPlace >= 40) {
            stopped = true;
            System.out.println("GV2_GRIM_CLIENT_RESULT placed=" + String.join(",", placedDimensions));
            minecraft.stop();
        }
    }

    private void tryPlace(Minecraft minecraft) {
        if (predictedBlock != null) {
            if (minecraft.level.getBlockState(predictedBlock).is(net.minecraft.world.level.block.Blocks.COBBLESTONE)) {
                placedDimensions.add(pendingDimension);
                System.out.println("GV2_GRIM_CLIENT_PLACE_SETTLED dimension=" + pendingDimension + " pos=" + predictedBlock);
                pendingDimension = null;
                afterLastPlace = 0;
                return;
            }
            predictedBlock = null;
            aimedBlock = null;
        }
        if (placementAttempts++ >= 20) return;
        var player = minecraft.player;
        if (player == null || !minecraft.level.hasChunkAt(new BlockPos(128, 99, 128))) return;
        if (!player.getInventory().getItem(0).is(Items.COBBLESTONE)) return;
        player.getInventory().setSelectedSlot(0);

        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (dx == 0 && dz == 0) continue;
                BlockPos support = new BlockPos(128 + dx, 99, 128 + dz);
                BlockPos target = support.above();
                if (!minecraft.level.hasChunkAt(support) || !minecraft.level.getBlockState(support).canOcclude()
                        || !minecraft.level.getBlockState(target).isAir()
                        || player.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(target))) continue;

                var hit = new BlockHitResult(new Vec3(support.getX() + 0.5, support.getY() + 1.0,
                        support.getZ() + 0.5), Direction.UP, support, false);
                if (!target.equals(aimedBlock)) {
                    Vec3 delta = hit.getLocation().subtract(player.getEyePosition());
                    player.setYRot((float)Math.toDegrees(Math.atan2(-delta.x, delta.z)));
                    player.setXRot((float)-Math.toDegrees(Math.atan2(delta.y, Math.hypot(delta.x, delta.z))));
                    aimedBlock = target;
                    return; // Let a normal movement tick send the look packet before using the block.
                }
                InteractionResult result = minecraft.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
                if (result.consumesAction()) {
                    predictedBlock = target;
                    System.out.println("GV2_GRIM_CLIENT_PLACE_SENT dimension=" + pendingDimension
                            + " pos=" + target + " result=" + result);
                    return;
                }
            }
        }
    }
}
