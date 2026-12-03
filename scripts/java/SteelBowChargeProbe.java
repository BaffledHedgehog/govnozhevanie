package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import dev.govnoshevanie2.probe.mixin.ArrowDamageProbeAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Measures native projectile launches, not merely the charge helper's output. */
public final class SteelBowChargeProbe implements ModInitializer {
    private static final int[] DRAW = {6, 15, 21, 27, 29, 30, 45};
    private final List<Arrow> pending = new ArrayList<>();
    private final List<Map<String, Object>> rows = new ArrayList<>();
    private ServerPlayer actor;
    private net.minecraft.server.level.ServerLevel level;
    private SteelBowItem bow;
    private ItemStack stack;
    private int ticks, shot, wait;
    private boolean started, forcedBefore, done;

    @Override public void onInitialize() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            if (actor != null && entity instanceof Arrow arrow && arrow.getOwner() == actor) pending.add(arrow);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || ++ticks < 25) return;
            try {
                if (!started) {
                    started = true; level = server.overworld();
                    forcedBefore = level.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(0, 0));
                    if (!forcedBefore) level.setChunkForced(0, 0, true);
                    level.getChunk(0, 0);
                    actor = ProbeActors.create(level, new GameProfile(UUID.randomUUID(), "GV2BowCharge"));
                    actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                    actor.setPos(8.5, 220, 8.5); actor.setNoGravity(true);
                    bow = (SteelBowItem) Content.STEEL_EQUIPMENT.get("steel_bow");
                    stack = new ItemStack(bow); actor.setItemSlot(EquipmentSlot.MAINHAND, stack);
                    actor.getInventory().add(new ItemStack(Items.ARROW, DRAW.length));
                    shoot(); return;
                }
                if (pending.isEmpty()) { if (++wait > 10) throw new AssertionError("no native arrow"); return; }
                Arrow arrow = pending.removeFirst();
                int normalized = SteelBowItem.normalizeDrawTicks(DRAW[shot]);
                double expected = 7.5 * Math.pow(normalized / 20.0, 2);
                double speed = arrow.getDeltaMovement().length();
                double baseDamage = ((ArrowDamageProbeAccess) arrow).gv2$baseDamage();
                if (Math.abs(speed - expected) > .25 || baseDamage != 2.0)
                    throw new AssertionError("draw=" + DRAW[shot] + " speed=" + speed + " expected=" + expected);
                if (DRAW[shot] < 30 && speed >= 7.2) throw new AssertionError("premature maximum");
                rows.add(Map.of("draw_ticks", DRAW[shot], "expected_speed", expected, "native_speed", speed,
                        "base_damage", baseDamage, "critical", arrow.isCritArrow()));
                arrow.discard(); wait = 0;
                if (++shot == DRAW.length) finish(null); else shoot();
            } catch (Throwable failure) { failure.printStackTrace(); finish(failure.toString()); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> { if (!done) finish("server stopped early"); });
    }

    private void shoot() {
        bow.use(level, actor, InteractionHand.MAIN_HAND);
        if (!bow.releaseUsing(stack, level, actor, bow.getUseDuration(stack, actor) - DRAW[shot]))
            throw new AssertionError("native release rejected at " + DRAW[shot]);
    }

    private void finish(String failure) {
        if (done) return; done = true;
        pending.forEach(Arrow::discard); pending.clear();
        if (actor != null) actor.discard();
        if (started && !forcedBefore) level.setChunkForced(0, 0, false);
        try {
            Files.writeString(Path.of(System.getProperty("gv2.beamWork"), "steel-bow-charge.json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status", failure == null ? "PASS" : "FAIL",
                            "shots", rows, "error", failure == null ? "" : failure)));
        } catch (Exception output) { throw new RuntimeException(output); }
        System.out.println("STEEL_BOW_CHARGE_" + (failure == null ? "PASS" : "FAIL") + " " + failure);
    }
}
