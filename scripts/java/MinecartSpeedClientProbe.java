package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.entity.vehicle.minecart.NewMinecartBehavior;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Observes a real client riding the high-speed minecart fixture, then walking after dismount. */
public final class MinecartSpeedClientProbe implements ClientModInitializer {
    private static final boolean HIGH = Boolean.getBoolean("gv2.minecartHigh"), INDUCE = Boolean.getBoolean("gv2.minecartInduce");
    private static Path work;
    private static boolean observedNotTicking;
    private double startX;
    private int frozenTicks, postInductionGood, brakeGoodTicks, backwardForwardTicks;
    private double finalBrakeSpeed=Double.POSITIVE_INFINITY, finalBrakePositionError=Double.POSITIVE_INFINITY;
    private static final List<Map<String, Object>> rideSamples = new ArrayList<>();
    private static final List<Map<String, Object>> cartSamples = new ArrayList<>();
    private static int corrections, correctionsAfterDismount, nativeDismountTeleports;
    private static double cartExitPositionError = Double.POSITIVE_INFINITY;
    private static boolean cartExitObserved, cartExitEntityRecreated, cartInterpolationCaptured;
    private static int cartExitPendingSteps = -1, cartExitCurrentSteps = -1;
    private static final List<Map<String, Object>> correctionPackets = new ArrayList<>();
    private static volatile int phase;
    private int ticks, phaseTicks, stableTicks, brakeStartTick = -1;
    private boolean authenticated, readyWritten, finished;
    private double previousX, maxTickDelta, walkStartX, walkStartZ;
    private int cartId = -1;
    private AbstractMinecart originalCart;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        System.out.println("[minecart-speed-client] waiting for native minecart fixture");
    }

    public static void observeChunkUnload() {
        var mc=Minecraft.getInstance();
        if (phase==2 && mc.player!=null && mc.player.getVehicle()!=null && mc.level!=null
                && !mc.level.isTickingEntity(mc.player.getVehicle())) observedNotTicking=true;
    }

    public static void recordCorrection(int packetId, Vec3 position) {
        if (phase < 1 || phase > 4) return;
        if (phase == 2) corrections++;
        // LivingEntity.dismountVehicle -> dismountTo -> ServerPlayer.teleportTo
        // sends one native exit-position packet. Further walking must not lag back.
        if (phase == 3) nativeDismountTeleports++;
        if (phase == 4) correctionsAfterDismount++;
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("phase", phase); row.put("packet_id", packetId);
        row.put("target", position.toString()); correctionPackets.add(row);
    }

    private void tick(Minecraft minecraft) {
        if (finished) return;
        if (++ticks > 1400) { finish(minecraft, "TIMEOUT"); return; }
        if (minecraft.player == null || minecraft.level == null || minecraft.gui.screen() != null) return;
        ServerData server = minecraft.getCurrentServer();
        if (server != null && server.getResourcePackStatus() != ServerData.ServerPackStatus.ENABLED)
            server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if (!authenticated) {
            minecraft.player.connection.sendCommand("register gv2-minecart-speed gv2-minecart-speed");
            minecraft.player.connection.sendCommand("login gv2-minecart-speed");
            authenticated = true;
            return;
        }
        if (work == null) work = Path.of(System.getProperty("gv2.minecartWork",
                minecraft.gameDirectory.toPath().resolve("../.tools/minecart-speed-check").normalize().toString()));
        if (!readyWritten) {
            try { Files.createDirectories(work); Files.writeString(work.resolve("client-ready"), "ready"); readyWritten = true; }
            catch (Exception e) { finish(minecraft, "READY_FILE_FAILED: " + e); }
            return;
        }
        if (!Files.exists(work.resolve("server-ready"))) return;

        var player = minecraft.player;
        if (phase == 0) {
            AbstractMinecart cart = findMinecart(minecraft);
            if (cart == null) return;
            cartId = cart.getId();
            originalCart = cart;
            attemptMount(minecraft, cart);
            phase = 1; phaseTicks = 1;
            return;
        }
        if (phase == 1) {
            if (player.isPassenger()) {
                if (++stableTicks >= 5) {
                    phase = 2; phaseTicks = 0; previousX = player.getX(); startX = player.getX();
                    corrections = 0; correctionPackets.clear(); rideSamples.clear();
                    System.out.println("[minecart-speed-client] mounted; collecting high-speed trace");
                }
            } else if (++phaseTicks > 120) finish(minecraft, "MOUNT_FAILED");
            else if (phaseTicks % 10 == 0) {
                AbstractMinecart cart = findMinecart(minecraft);
                if (cart != null) attemptMount(minecraft, cart);
            }
            return;
        }
        if (phase == 2) {
            if (!player.isPassenger()) { finish(minecraft, "DISMOUNTED_BEFORE_SPEED_CASE"); return; }
            recordCart(minecraft, "ride");
            phaseTicks++;
            double dx = player.getX() - previousX;
            previousX = player.getX(); maxTickDelta = Math.max(maxTickDelta, Math.abs(dx));
            Map<String, Object> sample = new LinkedHashMap<>();
            sample.put("tick", phaseTicks); sample.put("player_x", player.getX());
            sample.put("delta_x", dx); sample.put("vehicle_x", player.getVehicle().getX());
            sample.put("vehicle_vx", player.getVehicle().getDeltaMovement().x());
            rideSamples.add(sample);
            if (HIGH && phaseTicks>1 && brakeStartTick<0 && dx < -1) backwardForwardTicks++;
            sample.put("braking", HIGH && brakeStartTick>=0);
            if (HIGH) {
                boolean ticking = minecraft.level.isTickingEntity(player.getVehicle());
                if (!ticking) { observedNotTicking = true; frozenTicks++; }
                try {
                    var authority=JsonParser.parseString(Files.readString(work.resolve("server-live.json"))).getAsJsonObject();
                    double error=Math.abs(authority.get("x").getAsDouble()-player.getVehicle().getX());
                    sample.put("server_cart_x", authority.get("x").getAsDouble()); sample.put("server_error",error);sample.put("ticking",ticking);
                    if (Files.exists(work.resolve("freeze-induced")) && brakeStartTick<0 && ticking && error < 250 && Math.abs(dx)>10) postInductionGood++;
                    if (brakeStartTick>=0 && phaseTicks>=brakeStartTick+15) {
                        finalBrakeSpeed=player.getVehicle().getDeltaMovement().length();finalBrakePositionError=error;
                        sample.put("server_vx",authority.get("vx").getAsDouble());
                        if (ticking && finalBrakeSpeed<.15 && Math.abs(authority.get("vx").getAsDouble())<.15 && error<3) brakeGoodTicks++;
                    }
                } catch (Exception ignored) {}
                // Client ticks can outpace an overloaded server; require actual long travel before braking.
                if (brakeStartTick<0 && player.getX()-startX>=3000) {
                    try { Files.writeString(work.resolve("client-brake"),"brake"); brakeStartTick=phaseTicks; }
                    catch (Exception e) { finish(minecraft,"BRAKE_FILE_FAILED: "+e); return; }
                }
                if (brakeStartTick>=0 && phaseTicks>=brakeStartTick+40) { finish(minecraft,"COMPLETE"); return; }
                if (phaseTicks>=400) { finish(minecraft,"LONG_TRAVEL_TIMEOUT"); return; }
                return;
            }
            if (phaseTicks >= 80) {
                minecraft.options.keyShift.setDown(true);
                phase = 3; phaseTicks = 0; stableTicks = 0;
            }
            return;
        }
        if (phase == 3) {
            recordCart(minecraft, "exit");
            if (player.isPassenger()) {
                if (++phaseTicks > 100) finish(minecraft, "DISMOUNT_FAILED");
                return;
            }
            minecraft.options.keyShift.setDown(false);
            if (!player.onGround()) {
                if (++phaseTicks > 100) finish(minecraft, "GROUND_SETTLE_FAILED");
                return;
            }
            if (++stableTicks < 5) return;
            minecraft.options.keyUp.setDown(true);
            walkStartX = player.getX(); walkStartZ = player.getZ();
            phase = 4; phaseTicks = 0; stableTicks = 0;
            return;
        }
        if (phase == 4) {
            phaseTicks++;
            if (phaseTicks >= 30) {
                minecraft.options.keyUp.setDown(false);
                finish(minecraft, "COMPLETE");
            }
        }
    }

    private void recordCart(Minecraft minecraft, String stage) {
        if (cartId < 0) return;
        if (!(minecraft.level.getEntity(cartId) instanceof AbstractMinecart cart)) return;
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("stage", stage); row.put("phase_tick", phaseTicks);
        row.put("cart_x", cart.getX()); row.put("cart_y", cart.getY());
        row.put("cart_vx", cart.getDeltaMovement().x()); row.put("riding", playerIsRiding(minecraft));
        row.put("cart_instance_replaced", cart != originalCart);
        if ("exit".equals(stage)) {
            try {
                var server = JsonParser.parseString(Files.readString(work.resolve("server-dismount.json"))).getAsJsonObject();
                double serverX = server.get("cart_x").getAsDouble();
                row.put("server_cart_x", serverX);
                row.put("server_cart_y", server.get("cart_y").getAsDouble());
                row.put("server_cart_vx", server.get("cart_vx").getAsDouble());
                if (!playerIsRiding(minecraft) && !cartExitObserved) {
                    cartExitObserved = true;
                    cartExitPositionError = Math.abs(cart.getX() - serverX);
                }
                if (!playerIsRiding(minecraft) && cart != originalCart && !cartInterpolationCaptured) {
                    cartInterpolationCaptured = true;
                    cartExitEntityRecreated = true;
                    if (cart.getBehavior() instanceof NewMinecartBehavior behavior) {
                        cartExitPendingSteps = behavior.lerpSteps.size();
                        cartExitCurrentSteps = behavior.currentLerpSteps.size();
                    }
                }
            } catch (Exception ignored) { row.put("server_dismount_sample", "unavailable"); }
        }
        if (cart.getBehavior() instanceof NewMinecartBehavior behavior) {
            row.put("lerp_steps", behavior.lerpSteps.size());
            row.put("current_lerp_steps", behavior.currentLerpSteps.size());
            row.put("lerp_weight", behavior.currentLerpStepsTotalWeight);
            row.put("old_lerp_position", behavior.oldLerp.position().toString());
        }
        cartSamples.add(row);
    }

    private boolean playerIsRiding(Minecraft minecraft) {
        return minecraft.player.getVehicle() != null && minecraft.player.getVehicle().getId() == cartId;
    }

    private AbstractMinecart findMinecart(Minecraft minecraft) {
        return minecraft.level.getEntitiesOfClass(AbstractMinecart.class,
                new AABB(minecraft.player.blockPosition()).inflate(10.0), cart -> true).stream().findFirst().orElse(null);
    }

    private void attemptMount(Minecraft minecraft, AbstractMinecart cart) {
        minecraft.player.setYRot(-90.0F); minecraft.player.setYHeadRot(-90.0F);
        var interaction = minecraft.gameMode.interact(minecraft.player, cart,
                new EntityHitResult(cart, cart.position()), InteractionHand.MAIN_HAND);
        System.out.println("[minecart-speed-client] mount attempt=" + interaction + " minecart=" + cart.position());
    }

    private void finish(Minecraft minecraft, String reason) {
        if (finished) return;
        finished = true;
        minecraft.options.keyUp.setDown(false); minecraft.options.keyShift.setDown(false);
        long fastTicks = rideSamples.stream().filter(row -> Math.abs(((Number) row.get("delta_x")).doubleValue()) >= 1.8).count();
        double walkDistance = phase >= 4 ? Math.hypot(minecraft.player.getX() - walkStartX,
                minecraft.player.getZ() - walkStartZ) : 0.0;
        boolean pass = "COMPLETE".equals(reason) && fastTicks >= 15 && corrections == 0
                && nativeDismountTeleports == 1 && correctionsAfterDismount == 0 && walkDistance >= 2.0
                && cartExitObserved && cartExitPositionError <= 0.5 && cartExitEntityRecreated;
        if (HIGH) pass = "COMPLETE".equals(reason) && minecraft.player.isPassenger()
                && Math.abs(minecraft.player.getX()-startX)>2000 && maxTickDelta>=30
                && (!INDUCE || observedNotTicking && postInductionGood>=10)
                && backwardForwardTicks==0 && brakeGoodTicks>=10 && finalBrakeSpeed<.15 && finalBrakePositionError<3;
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("brake_good_ticks",brakeGoodTicks);output.put("backward_forward_ticks",backwardForwardTicks);
        output.put("final_brake_speed",Double.isFinite(finalBrakeSpeed)?finalBrakeSpeed:-1);output.put("final_brake_position_error",Double.isFinite(finalBrakePositionError)?finalBrakePositionError:-1);
        output.put("high_speed",HIGH);output.put("induced",INDUCE);output.put("observed_not_ticking",observedNotTicking);
        output.put("frozen_client_ticks",frozenTicks);output.put("recovered_good_ticks",postInductionGood);
        output.put("distance",minecraft.player==null?0:Math.abs(minecraft.player.getX()-startX));
        output.put("status", pass ? "PASS" : "FAIL"); output.put("reason", reason);
        output.put("mounted_ticks", rideSamples.size()); output.put("ticks_at_least_1_8_blocks", fastTicks);
        output.put("max_player_dx_per_tick", maxTickDelta); output.put("position_corrections_during_ride", corrections);
        output.put("walk_distance_after_dismount", walkDistance);
        output.put("position_corrections_after_dismount", correctionsAfterDismount);
        output.put("native_dismount_position_packets", nativeDismountTeleports);
        output.put("cart_exit_position_error", cartExitObserved ? cartExitPositionError : "not_observed");
        output.put("cart_exit_entity_recreated", cartExitEntityRecreated);
        output.put("cart_exit_pending_steps", cartExitPendingSteps);
        output.put("cart_exit_current_steps", cartExitCurrentSteps);
        output.put("ride_samples", rideSamples); output.put("correction_packets", correctionPackets);
        output.put("cart_samples", cartSamples);
        try {
            Files.createDirectories(work);
            Files.writeString(work.resolve("client.json"), new GsonBuilder().setPrettyPrinting().create().toJson(output));
            Files.writeString(work.resolve("client-finished"), pass ? "PASS" : "FAIL");
        } catch (Exception e) { e.printStackTrace(); }
        System.out.println("GV2_MINECART_SPEED_CLIENT " + new com.google.gson.Gson().toJson(output));
        minecraft.stop();
    }
}
