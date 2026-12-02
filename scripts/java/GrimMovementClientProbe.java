package dev.govnoshevanie2;

import dev.govnoshevanie2.grimmovementprobe.mixin.GrimMovementAttackInvoker;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.EntityHitResult;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** Drives ordinary input with a native Lunge III spear and records Grim corrections. */
public final class GrimMovementClientProbe implements ClientModInitializer {
    private static Path work;
    private static int ticks, phaseTicks, stableTicks, corrections;
    private static int authPhase, authAge;
    private static boolean authenticated, started, active, finished;
    private static Vec3 start, previous;
    private static double maxDistanceFromStart, maxHorizontalStep;
    private static boolean nativeAttackStarted, jabTargetWasEntity;
    private static String jabTarget = "not_attempted", heldItem = "unknown";
    private static int heldLungeLevel;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        System.out.println("[grim-movement-client] waiting for native spear fixture");
    }

    public static void recordCorrection(int packetId, Vec3 target) {
        if (active) {
            corrections++;
            System.out.println("[grim-movement-client] position correction id=" + packetId + " target=" + target);
        }
    }

    private void tick(Minecraft client) {
        if (finished) return;
        if (++ticks > 1200) { finish(client, "TIMEOUT"); return; }
        if (client.player == null || client.level == null || client.gui.screen() != null || client.gui.overlay() != null) return;
        if (work == null) work = Path.of(System.getProperty("gv2.grimMoveWork",
                client.gameDirectory.toPath().resolve("../.tools/ronin-check/grim-movement").normalize().toString()));
        ServerData server = client.getCurrentServer();
        if (server != null && server.getResourcePackStatus() != ServerData.ServerPackStatus.ENABLED)
            server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if (!authenticated) {
            if (authPhase == 0) {
                client.player.connection.sendCommand("register gv2-grim-move gv2-grim-move");
                authPhase = 1; authAge = 0;
            } else if (authPhase == 1 && ++authAge >= 25) {
                client.player.connection.sendCommand("login gv2-grim-move");
                authPhase = 2; authAge = 0;
            } else if (authPhase == 2 && ++authAge >= 25) authenticated = true;
            return;
        }
        if (!Files.exists(work.resolve("server-ready.json"))) return;
        if (!started) {
            if (++stableTicks < 35) return;
            client.player.connection.sendChat("gv2_grim_movement_ready");
            started = true; stableTicks = 0;
            return;
        }
        if (!Files.exists(work.resolve("fixture-ready.json"))) return;
        if (!active) {
            var hand = client.player.getMainHandItem();
            heldItem = hand.getItem().toString();
            var lunge = client.level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.LUNGE);
            heldLungeLevel = EnchantmentHelper.getItemEnchantmentLevel(lunge, hand);
            Vec3 position = client.player.position();
            boolean ready = hand.is(Items.NETHERITE_SPEAR) && heldLungeLevel == 3
                    && Math.abs(position.x - 82.5) < .02 && Math.abs(position.y - 180.0) < .02
                    && Math.abs(position.z - 81.5) < .02 && client.player.onGround();
            if (!ready) { stableTicks = 0; return; }
            if (++stableTicks < 30) return;
            client.player.setYRot(-90.0F);
            client.player.setXRot(10.0F);
            start = client.player.position();
            maxDistanceFromStart = maxHorizontalStep = 0;
            previous = start;
            corrections = 0;
            phaseTicks = 0;
            active = true;
            try { Files.writeString(work.resolve("client-start.json"), "{\"started\":true}"); }
            catch (Exception failure) { fail(client, failure.toString()); }
        }

        phaseTicks++;
        client.options.keyUp.setDown(phaseTicks <= 80);
        client.options.keyUse.setDown(phaseTicks >= 10 && phaseTicks <= 55);
        client.options.keyJump.setDown(phaseTicks >= 20 && phaseTicks <= 21);
        if (phaseTicks == 10) net.minecraft.client.KeyMapping.click(InputConstants.Type.MOUSE.getOrCreate(1));
        if (phaseTicks == 5) {
            jabTargetWasEntity = client.hitResult instanceof EntityHitResult;
            jabTarget = jabTargetWasEntity
                    ? ((EntityHitResult) client.hitResult).getEntity().getType().toString()
                    : client.hitResult == null ? "null" : client.hitResult.getType().name();
            nativeAttackStarted = ((GrimMovementAttackInvoker) (Object) client).gv2$invokeStartAttack();
        }
        Vec3 position = client.player.position();
        if (start != null) {
            double dx = position.x - previous.x, dz = position.z - previous.z;
            maxHorizontalStep = Math.max(maxHorizontalStep, Math.sqrt(dx * dx + dz * dz));
            maxDistanceFromStart = Math.max(maxDistanceFromStart, position.distanceTo(start));
            previous = position;
        }
        if (phaseTicks >= 80) finish(client, "CAPTURED");
    }

    private void finish(Minecraft client, String reason) {
        if (finished) return;
        finished = true;
        active = false; // exclude the fixture's cleanup teleport from movement observations
        release(client);
        Vec3 end = client.player == null ? Vec3.ZERO : client.player.position();
        double dx = start == null ? 0 : end.x - start.x;
        double dz = start == null ? 0 : end.z - start.z;
        double distance = Math.sqrt(dx * dx + dz * dz);
        boolean pass = reason.equals("CAPTURED") && corrections == 0 && distance > 2.0
                && nativeAttackStarted && jabTargetWasEntity && heldLungeLevel == 3
                && maxDistanceFromStart > 2.0 && maxHorizontalStep > .8;
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("status", pass ? "PASS" : "FAIL"); report.put("reason", reason);
        report.put("correctionPackets", corrections); report.put("clientHorizontalDistance", distance);
        report.put("maxDistanceFromStart", maxDistanceFromStart);
        report.put("maxHorizontalStep", maxHorizontalStep); report.put("inputTicks", phaseTicks);
        report.put("nativeAttackStarted", nativeAttackStarted); report.put("jabTargetWasEntity", jabTargetWasEntity);
        report.put("jabTarget", jabTarget); report.put("heldItem", heldItem); report.put("heldLungeLevel", heldLungeLevel);
        report.put("spearUseHeldTicks", Math.max(0, Math.min(46, phaseTicks - 9)));
        report.put("jumpHeldTicks", Math.max(0, Math.min(21, phaseTicks) - 19));
        try { Files.writeString(work.resolve("client-result.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report)); }
        catch (Exception failure) { System.err.println("[grim-movement-client] report write failed: " + failure); }
        System.out.println("[grim-movement-client] " + (pass ? "PASS" : "FAIL") + " corrections=" + corrections
                + " acceptedDistance=" + distance + " maxStep=" + maxHorizontalStep);
        client.stop();
    }

    private void fail(Minecraft client, String reason) {
        try { Files.createDirectories(work); Files.writeString(work.resolve("client-failed"), reason); }
        catch (Exception ignored) { }
        finish(client, "FAIL: " + reason);
    }

    private void release(Minecraft client) {
        client.options.keyUse.setDown(false);
        client.options.keyUp.setDown(false);
        client.options.keyJump.setDown(false);
    }
}
