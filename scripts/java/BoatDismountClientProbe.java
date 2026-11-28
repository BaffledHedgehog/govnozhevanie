package dev.govnoshevanie2;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.vehicle.boat.Boat;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Automates only normal client interaction and shift input, recording predicted/server-corrected movement. */
public final class BoatDismountClientProbe implements ClientModInitializer {
    private static final int MAX_TICKS = 1800;
    private static final List<String> ROWS = new ArrayList<>(100);
    private static int tick;
    private static int joinedTick = -1;
    private static int firstAttemptTick = -1;
    private static int phase;
    private static int afterDismount;
    private static int corrections;
    private static String lastCorrection = "none";
    private static boolean everMounted;
    private static boolean finished;
    private static boolean phaseOneScreenshot;
    private static boolean respawnRequested;
    private static double previousY;
    private static double maxAbsDeltaY;
    private static Boat observedBoat;

    @Override public void onInitializeClient() { initialize(); }

    /** Public entry point for inclusion after another isolated test probe completes. */
    public static void initialize() {
        ClientTickEvents.END_CLIENT_TICK.register(BoatDismountClientProbe::clientTick);
        System.out.println("[boat-dismount-client] registered; waiting for the one-layer water fixture");
    }

    /** Called by the isolated packet mixin on each authoritative player-position packet. */
    public static void recordCorrection(int packetId, Vec3 position) {
        if (finished || !everMounted) return;
        corrections++;
        lastCorrection = packetId + ":" + position.x + "," + position.y + "," + position.z;
    }

    private static void clientTick(Minecraft minecraft) {
        if (finished) return;
        tick++;
        if (tick > MAX_TICKS) { finish(minecraft, "TIMEOUT"); return; }
        if (minecraft.player == null || minecraft.level == null) return;
        if (minecraft.player.isDeadOrDying() || minecraft.player.getHealth() <= 0.0F) {
            if (!respawnRequested && minecraft.getConnection() != null) {
                respawnRequested = true;
                minecraft.getConnection().send(new ServerboundClientCommandPacket(
                        ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
                System.out.println("[boat-dismount-client] requested native respawn for dead fixture profile");
            }
            return;
        }
        if (joinedTick < 0) joinedTick = tick;
        ServerData server = minecraft.getCurrentServer();
        if (server != null && server.getResourcePackStatus() != ServerData.ServerPackStatus.ENABLED) {
            server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        }
        var player = minecraft.player;
        if (phase == 0) {
            if (tick - joinedTick < 100) return;
            var boat = minecraft.level.getEntitiesOfClass(Boat.class, player.getBoundingBox().inflate(8.0), BoatDismountClientProbe::isFixtureBoat)
                    .stream().findFirst().orElse(null);
            if (boat == null) return;
            observedBoat = boat;
            player.setYRot(180.0F);
            player.setYHeadRot(180.0F);
            var result = minecraft.gameMode.interact(player, boat, new EntityHitResult(boat, boat.position()), InteractionHand.MAIN_HAND);
            phase = 1;
            firstAttemptTick = tick;
            System.out.println("[boat-dismount-client] first interact result=" + result + " player=" + player.position()
                    + " health=" + player.getHealth() + " boat=" + boat.position() + " boat_box=" + boat.getBoundingBox()
                    + " distance=" + player.distanceTo(boat) + " riding=" + player.isPassenger()
                    + " main_hand=" + player.getMainHandItem());
            return;
        }
        if (phase == 1) {
            if (!phaseOneScreenshot && firstAttemptTick >= 0 && tick - firstAttemptTick >= 20) {
                phaseOneScreenshot = true;
                Screenshot.grab(minecraft.gameDirectory, "boat-dismount-phase1.png",
                        minecraft.gameRenderer.mainRenderTarget(), 1,
                        result -> System.out.println("[boat-dismount-client] phase-1 screenshot: " + result.getString()));
            }
            if (player.isPassenger()) {
                everMounted = true;
                minecraft.options.keyShift.setDown(true);
            } else if (!everMounted && tick % 20 == 0) {
                var boat = minecraft.level.getEntitiesOfClass(Boat.class, player.getBoundingBox().inflate(8.0), BoatDismountClientProbe::isFixtureBoat)
                        .stream().findFirst().orElse(null);
                if (boat != null) {
                    observedBoat = boat;
                    var result = minecraft.gameMode.interact(player, boat, new EntityHitResult(boat, boat.position()), InteractionHand.MAIN_HAND);
                    System.out.println("[boat-dismount-client] retry interact result=" + result + " player=" + player.position()
                            + " health=" + player.getHealth() + " boat=" + boat.position() + " distance=" + player.distanceTo(boat));
                }
            }
            if (everMounted && !player.isPassenger()) {
                minecraft.options.keyShift.setDown(false);
                phase = 2;
                afterDismount = 0;
                previousY = player.getY();
                ROWS.add("tick,player_x,player_y,player_z,on_ground,fall_distance,is_passenger,delta_y,corrections,last_correction,boat_id,boat_x,boat_y,boat_z,boat_max_y,boat_underwater,boat_in_water,boat_tick_count");
                System.out.println("[boat-dismount-client] local passenger cleared; sampling begins y=" + previousY);
            }
            return;
        }
        if (phase != 2) return;
        double dy = player.getY() - previousY;
        maxAbsDeltaY = Math.max(maxAbsDeltaY, Math.abs(dy));
        previousY = player.getY();
        ROWS.add(tick + "," + player.getX() + "," + player.getY() + "," + player.getZ() + ","
                + player.onGround() + "," + player.fallDistance + "," + player.isPassenger() + "," + dy + ","
                + corrections + ",\"" + lastCorrection + "\"," + (observedBoat == null ? "-1,NaN,NaN,NaN,NaN,false,false,-1"
                : observedBoat.getId() + "," + observedBoat.getX() + "," + observedBoat.getY() + "," + observedBoat.getZ() + ","
                + observedBoat.getBoundingBox().maxY + "," + observedBoat.isUnderWater() + "," + observedBoat.isInWater()
                + "," + observedBoat.tickCount));
        if (++afterDismount >= 80) finish(minecraft, "CAPTURED");
    }

    private static boolean isFixtureBoat(Boat candidate) {
        return !candidate.isRemoved() && candidate.hasCustomName()
                && "GV2BoatFixture".equals(candidate.getCustomName().getString());
    }

    private static void finish(Minecraft minecraft, String status) {
        if (finished) return;
        finished = true;
        minecraft.options.keyShift.setDown(false);
        String data = "status=" + status + ",ticks=" + tick + ",mounted=" + everMounted + ",corrections="
                + corrections + ",max_abs_delta_y=" + maxAbsDeltaY + System.lineSeparator() + String.join(System.lineSeparator(), ROWS);
        try {
            Path output = Path.of(System.getProperty("gv2.boat.trace.path",
                    minecraft.gameDirectory.toPath().resolve("boat-dismount-client.csv").toString()));
            Files.createDirectories(output.toAbsolutePath().getParent());
            Files.writeString(output, data);
        } catch (Exception exception) {
            exception.printStackTrace();
        }
        System.out.println("GV2_BOAT_DISMOUNT_CLIENT " + status + " mounted=" + everMounted + " corrections=" + corrections
                + " rows=" + afterDismount + " max_abs_delta_y=" + maxAbsDeltaY);
        minecraft.stop();
    }
}
