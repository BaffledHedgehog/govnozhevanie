package dev.govnoshevanie2;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Drives ordinary boat mount/dismount input and records post-dismount corrections on a real client. */
public final class BoatDismountClientProbe implements ClientModInitializer {
    private static final int MAX_TICKS = 1800;
    private static final int STAND_TICKS = 100;
    private static final int WALK_TICKS = 25;
    private static final int WALK_SETTLE_TICKS = 20;
    private static final int CORRECTION_GRACE_TICKS = 5;
    private static final String[] CASES = {"oak", "chest"};
    private static final List<String> ROWS = new ArrayList<>(300);
    private static final List<String> CORRECTION_ROWS = new ArrayList<>(64);
    private static final List<String> CASE_RESULTS = new ArrayList<>(CASES.length);
    private static final Path WORK = Path.of(System.getProperty("gv2.boatWork", "../.tools/boat-check"));
    private static int tick;
    private static int phase;
    private static int caseIndex;
    private static int phaseTicks;
    private static int firstAttemptTick = -1;
    private static int dismountTick = -1;
    private static int corrections;
    private static int correctionsAfterGrace;
    private static int standingSamples;
    private static int hullOverlapSamples;
    private static int walkTicks;
    private static int walkSettleTicks;
    private static String lastCorrection = "none";
    private static boolean everMounted;
    private static boolean finished;
    private static boolean phaseOneScreenshot;
    private static boolean respawnRequested;
    private static boolean authCommandsSent;
    private static boolean clientReadySent;
    private static int authStartTick = -1;
    private static int caseReadyTick = -1;
    private static double previousY;
    private static double maxAbsDeltaY;
    private static double minHullGap = Double.POSITIVE_INFINITY;
    private static Vec3 walkStart;
    private static AbstractBoat observedBoat;

    @Override public void onInitializeClient() { initialize(); }

    public static void initialize() {
        ClientTickEvents.END_CLIENT_TICK.register(BoatDismountClientProbe::clientTick);
        System.out.println("[boat-dismount-client] registered; waiting for authenticated fixture readiness");
    }

    /** Called by the isolated packet mixin on each authoritative player-position packet. */
    public static void recordCorrection(int packetId, Vec3 position) {
        if (finished || !everMounted) return;
        corrections++;
        lastCorrection = packetId + ":" + position.x + "," + position.y + "," + position.z;
        CORRECTION_ROWS.add(CASES[caseIndex] + "," + tick + "," + packetId + ","
                + position.x + "," + position.y + "," + position.z);
        if (dismountTick >= 0 && tick > dismountTick + CORRECTION_GRACE_TICKS) correctionsAfterGrace++;
    }

    private static void clientTick(Minecraft minecraft) {
        if (finished) return;
        if (++tick > MAX_TICKS) { finish(minecraft, "TIMEOUT"); return; }
        ServerData server = minecraft.getCurrentServer();
        if (server != null) server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if (tick == 200 && minecraft.player == null) {
            System.out.println("[boat-dismount-client] waiting screen=" + minecraft.gui.screen());
            Screenshot.grab(minecraft.gameDirectory, "boat-dismount-connecting.png",
                    minecraft.gameRenderer.mainRenderTarget(), 1, result -> {});
        }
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
        var player = minecraft.player;
        if (!authCommandsSent) {
            player.connection.sendCommand("register gv2-boat-dismount gv2-boat-dismount");
            player.connection.sendCommand("login gv2-boat-dismount");
            authCommandsSent = true;
            authStartTick = tick;
            return;
        }
        if (!clientReadySent) {
            if (tick - authStartTick < 80) return;
            try {
                Files.createDirectories(WORK);
                Files.writeString(WORK.resolve("client-ready"), "ready");
                clientReadySent = true;
                System.out.println("[boat-dismount-client] auth settled; server fixture enabled");
            } catch (Exception exception) {
                exception.printStackTrace(); finish(minecraft, "AUTH_READY_WRITE_FAILED");
            }
            return;
        }

        if (caseIndex >= CASES.length) {
            if (Files.exists(WORK.resolve("server-finished"))) finish(minecraft, casesPass() ? "PASS" : "FAIL");
            return;
        }
        String testCase = CASES[caseIndex];
        if (phase == 0) {
            if (!Files.exists(WORK.resolve(testCase + "-ready"))) return;
            if (caseReadyTick < 0) caseReadyTick = tick;
            if (tick - caseReadyTick < 5) return;
            AbstractBoat boat = minecraft.level.getEntitiesOfClass(AbstractBoat.class,
                    player.getBoundingBox().inflate(8.0), BoatDismountClientProbe::isFixtureBoat)
                    .stream().findFirst().orElse(null);
            if (boat == null) return;
            observedBoat = boat;
            player.setYRot(180.0F);
            player.setYHeadRot(180.0F);
            var result = minecraft.gameMode.interact(player, boat,
                    new EntityHitResult(boat, boat.position()), InteractionHand.MAIN_HAND);
            phase = 1;
            firstAttemptTick = tick;
            System.out.println("[boat-dismount-client] case=" + testCase + " mount interaction=" + result
                    + " player=" + player.position() + " boat=" + boat.position() + " box=" + boat.getBoundingBox());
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
                AbstractBoat boat = minecraft.level.getEntitiesOfClass(AbstractBoat.class,
                        player.getBoundingBox().inflate(8.0), BoatDismountClientProbe::isFixtureBoat)
                        .stream().findFirst().orElse(null);
                if (boat != null) {
                    observedBoat = boat;
                    minecraft.gameMode.interact(player, boat,
                            new EntityHitResult(boat, boat.position()), InteractionHand.MAIN_HAND);
                }
            }
            if (everMounted && !player.isPassenger()) {
                minecraft.options.keyShift.setDown(false);
                phase = 2;
                phaseTicks = 0;
                dismountTick = tick;
                correctionsAfterGrace = 0;
                standingSamples = 0;
                hullOverlapSamples = 0;
                minHullGap = Double.POSITIVE_INFINITY;
                previousY = player.getY();
                ROWS.add("case,phase,tick,player_x,player_y,player_z,player_min_y,on_ground,fall_distance,is_passenger,delta_y,corrections,last_correction,boat_type,boat_id,boat_x,boat_y,boat_z,boat_min_y,boat_max_y,hull_gap,intersects_hull,boat_underwater,boat_in_water,boat_tick_count");
                System.out.println("[boat-dismount-client] case=" + testCase + " dismounted at tick=" + tick
                        + " player=" + player.position() + " boat=" + observedBoat.position());
            }
            return;
        }

        if (phase == 2) {
            recordTrace(minecraft, testCase, "stand");
            standingSamples++;
            phaseTicks++;
            if (phaseTicks >= STAND_TICKS) {
                phase = 3;
                walkTicks = 0;
                walkStart = player.position();
                player.setYRot(0.0F); player.setYHeadRot(0.0F); player.setOldRot();
                minecraft.options.keyUp.setDown(true);
            }
            return;
        }

        if (phase == 3) {
            recordTrace(minecraft, testCase, "walk");
            if (++walkTicks >= WALK_TICKS) {
                minecraft.options.keyUp.setDown(false);
                phase = 4;
                walkSettleTicks = 0;
            }
            return;
        }

        if (phase == 4) {
            recordTrace(minecraft, testCase, "after_walk");
            if (++walkSettleTicks >= WALK_SETTLE_TICKS) finishCase(minecraft, testCase);
        }
    }

    private static void recordTrace(Minecraft minecraft, String testCase, String label) {
        var player = minecraft.player;
        double dy = player.getY() - previousY;
        maxAbsDeltaY = Math.max(maxAbsDeltaY, Math.abs(dy));
        previousY = player.getY();
        var playerBox = player.getBoundingBox();
        var boatBox = observedBoat == null ? null : observedBoat.getBoundingBox();
        boolean intersects = boatBox != null && playerBox.intersects(boatBox);
        double gap = boatBox == null ? Double.NaN : player.getY() - boatBox.maxY;
        if ("stand".equals(label) && boatBox != null) {
            minHullGap = Math.min(minHullGap, gap);
            if (intersects) hullOverlapSamples++;
        }
        ROWS.add(testCase + "," + label + "," + tick + "," + player.getX() + "," + player.getY() + ","
                + player.getZ() + "," + playerBox.minY + "," + player.onGround() + "," + player.fallDistance + ","
                + player.isPassenger() + "," + dy + "," + corrections + ",\"" + lastCorrection + "\","
                + (observedBoat == null ? "none,-1,NaN,NaN,NaN,NaN,NaN,NaN,false,false,false,-1"
                : observedBoat.getType() + "," + observedBoat.getId() + "," + observedBoat.getX() + ","
                + observedBoat.getY() + "," + observedBoat.getZ() + "," + boatBox.minY + "," + boatBox.maxY + ","
                + gap + "," + intersects + "," + observedBoat.isUnderWater() + "," + observedBoat.isInWater()
                + "," + observedBoat.tickCount));
    }

    private static void finishCase(Minecraft minecraft, String testCase) {
        Vec3 finalPosition = minecraft.player.position();
        double walked = walkStart == null ? 0.0 : Math.sqrt(
                Math.pow(finalPosition.x - walkStart.x, 2) + Math.pow(finalPosition.z - walkStart.z, 2));
        CASE_RESULTS.add(testCase + ",mounted=" + everMounted + ",standing_samples=" + standingSamples
                + ",corrections_after_grace=" + correctionsAfterGrace + ",hull_overlaps=" + hullOverlapSamples
                + ",min_hull_gap=" + minHullGap + ",walk_distance=" + walked);
        try { Files.writeString(WORK.resolve(testCase + "-done"), "done"); }
        catch (Exception exception) { exception.printStackTrace(); finish(minecraft, "CASE_DONE_WRITE_FAILED"); return; }
        caseIndex++;
        phase = 0; phaseTicks = 0; firstAttemptTick = -1; dismountTick = -1; caseReadyTick = -1;
        everMounted = false; observedBoat = null; walkStart = null;
    }

    private static boolean casesPass() {
        if (CASE_RESULTS.size() != CASES.length) return false;
        for (String result : CASE_RESULTS) {
            if (!result.contains("mounted=true") || !result.contains("standing_samples=" + STAND_TICKS)
                    || !result.contains("corrections_after_grace=0") || !result.contains("hull_overlaps=0")) return false;
            String walk = result.substring(result.indexOf("walk_distance=") + "walk_distance=".length());
            if (Double.parseDouble(walk) < 0.5) return false;
        }
        return true;
    }

    private static boolean isFixtureBoat(AbstractBoat candidate) {
        return !candidate.isRemoved() && candidate.hasCustomName()
                && "GV2BoatFixture".equals(candidate.getCustomName().getString());
    }

    private static void finish(Minecraft minecraft, String status) {
        if (finished) return;
        finished = true;
        minecraft.options.keyShift.setDown(false);
        minecraft.options.keyUp.setDown(false);
        String data = "status=" + status + ",ticks=" + tick + ",corrections=" + corrections
                + ",max_abs_delta_y=" + maxAbsDeltaY + System.lineSeparator()
                + String.join(System.lineSeparator(), CASE_RESULTS) + System.lineSeparator()
                + String.join(System.lineSeparator(), ROWS);
        try {
            Path output = Path.of(System.getProperty("gv2.boat.trace.path",
                    minecraft.gameDirectory.toPath().resolve("boat-dismount-client.csv").toString()));
            Files.createDirectories(output.toAbsolutePath().getParent());
            Files.createDirectories(WORK);
            Files.writeString(output, data);
            Files.writeString(WORK.resolve("client-finished"), status);
            Files.deleteIfExists(WORK.resolve("client-ready"));
            Files.writeString(output.resolveSibling("boat-dismount-corrections.csv"),
                    "case,tick,packet_id,x,y,z" + System.lineSeparator() + String.join(System.lineSeparator(), CORRECTION_ROWS));
        } catch (Exception exception) {
            exception.printStackTrace();
        }
        System.out.println("GV2_BOAT_DISMOUNT_CLIENT " + status + " cases=" + CASE_RESULTS.size()
                + " corrections=" + corrections + " results=" + String.join(" | ", CASE_RESULTS));
        minecraft.stop();
    }
}
