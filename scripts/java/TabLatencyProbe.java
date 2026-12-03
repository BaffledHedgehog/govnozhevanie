package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import dev.govnoshevanie2.probe.mixin.LatencyProbeAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Bees;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Native component/lifecycle checks and actual transaction RTT over a delayed TCP connection. */
public final class TabLatencyProbe implements ModInitializer {
    private final Path result = Path.of(System.getProperty("gv2.beamWork"), "tab-latency.json");
    private final List<String> checks = new ArrayList<>();
    private boolean checked, done;
    private int ticks, samples;

    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done) return;
            try {
                if (++ticks > 1400) throw new AssertionError("latency client timeout");
                if (!checked && ticks >= 20) {
                    checked = true;
                    checkLifecycle(server.overworld());
                    checkHives(server.overworld());
                    checkTools();
                }
                ServerPlayer player = server.getPlayerList().getPlayerByName("GV2LatencyTest");
                if (player == null) return;
                ((xyz.nikitacartes.easyauth.interfaces.PlayerAuth) player).easyAuth$setAuthenticated(true);
                ((LatencyProbeAccess) player.connection).gv2$setVanillaLatency(20);
                int ping = TabLatency.ping(player.connection, System.nanoTime());
                if (ping < 100) return;
                var board = server.getScoreboard();
                var objective = board.getObjective("gv2_tab_stats");
                var score = objective == null ? null : board.getPlayerScoreInfo(player, objective);
                if (score == null || score.value() < 100) return;
                if (++samples < 20) return;
                require(ping < 1500, "unexpected delay: " + ping);
                require(player.connection.latency() == 20, "vanilla control must remain 20 ms");
                checks.add("actual delayed client transaction RTT=" + ping + " ms; TAB=" + score.value()
                        + " ms despite vanilla estimate=20 ms");
                finish(null);
            } catch (Throwable failure) { failure.printStackTrace(); finish(failure.toString()); }
        });
    }

    private void checkLifecycle(net.minecraft.server.level.ServerLevel level) {
        var player = ProbeActors.create(level, new GameProfile(UUID.randomUUID(), "GV2LatencyState"));
        var old = player.connection;
        try {
            ((LatencyProbeAccess) old).gv2$setVanillaLatency(20);
            TabLatency.join(old);
            require(TabLatency.ping(old, System.nanoTime()) == -1, "unmeasured ping must be unknown");
            TabLatency.record(player.getUUID(), 10, 120);
            require(TabLatency.ping(old, System.nanoTime()) == 120, "RTT must not be divided or smoothed from zero");
            TabLatency.record(player.getUUID(), 9, 1);
            TabLatency.record(player.getUUID(), 10, -1);
            require(TabLatency.ping(old, System.nanoTime()) == 120, "stale source/invalid sample changed ping");
            require(TabLatency.ping(old, System.nanoTime() + 31_000_000_000L) == -1, "stale measurement must expire");
            player.connection = new net.fabricmc.fabric.impl.event.interaction.FakePlayerPacketListener(player);
            TabLatency.join(player.connection);
            TabLatency.record(player.getUUID(), 20, 160);
            TabLatency.disconnect(old);
            TabLatency.record(player.getUUID(), 19, 1);
            require(TabLatency.ping(player.connection, System.nanoTime()) == 160, "reconnect lost or reused an old sample");
            require(TabLatency.ping(old, System.nanoTime()) == -1, "old connection read new connection's ping");
            TabLatency.disconnect(player.connection);
            TabLatency.record(player.getUUID(), 20, 1);
            TabLatency.join(player.connection);
            require(TabLatency.ping(player.connection, System.nanoTime()) == -1, "disconnected callback retained a sample");
            checks.add("pending, raw RTT, stale/invalid samples, reconnect identities and disconnect cleanup");
        } finally { TabLatency.disconnect(player.connection); TabLatency.disconnect(old); player.discard(); }
    }

    private void checkHives(net.minecraft.server.level.ServerLevel level) {
        var ops = RegistryOps.create(NbtOps.INSTANCE, level.registryAccess());
        for (var item : List.of(Items.BEEHIVE, Items.BEE_NEST)) {
            var stack = new ItemStack(item, 64);
            stack.set(DataComponents.BEES, new Bees(List.of(BeehiveBlockEntity.Occupant.create(0))));
            require(stack.getMaxStackSize() == 64, "filled hive stack limit");
            require(ItemStack.isSameItemSameComponents(stack, stack.copy()), "identical hive components differ");
            var different = stack.copy(); different.set(DataComponents.BEES, Bees.EMPTY);
            require(!ItemStack.isSameItemSameComponents(stack, different), "different bee contents were merged");
            var encoded = ItemStack.CODEC.encodeStart(ops, stack).getOrThrow();
            var decoded = ItemStack.CODEC.parse(ops, encoded).getOrThrow();
            require(decoded.getCount() == 64 && ItemStack.isSameItemSameComponents(stack, decoded), "hive save/restore");
            var wire = StackAndStairs.explicitStackSize64Patch(stack.typeHolder(), stack.getComponentsPatch());
            require(Integer.valueOf(64).equals(wire.get(net.minecraft.core.component.DataComponentMap.EMPTY,
                    DataComponents.MAX_STACK_SIZE)), "hive stack limit missing from wire patch");
        }
        checks.add("beehive and bee nest: 64 with bees, exact component comparison, save/restore and wire max stack");
    }

    private void checkTools() {
        var seen = new HashSet<String>(); var random = RandomSource.create(125);
        for (int tier = 0; tier < 7; tier++) for (int i = 0; i < 10_000; i++) {
            var item = MobEquipmentScaling.meleeTool(tier, random);
            var id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item);
            require(id.getNamespace().equals("minecraft") && item != Items.MACE, "custom weapon/mace in pool");
            seen.add(id.getPath());
        }
        require(seen.size() == 50, "incomplete tool pool: " + seen);
        checks.add("all 50 vanilla tool variants reachable, including all 7 materials and utility tools; no mace/custom content");
    }

    private void finish(String failure) {
        done = true;
        try {
            Files.writeString(result, new GsonBuilder().setPrettyPrinting().create().toJson(Map.of(
                    "status", failure == null ? "PASS" : "FAIL", "checks", checks,
                    "error", failure == null ? "" : failure)));
        } catch (Exception output) { throw new RuntimeException(output); }
    }
    private static void require(boolean valid, String message) { if (!valid) throw new AssertionError(message); }
}
