package dev.govnoshevanie2;

import com.mojang.serialization.Lifecycle;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.clock.ClockNetworkState;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.clock.WorldClocks;

import java.util.ArrayList;
import java.util.LinkedHashMap;

/** Publishes a real clock-registry snapshot without creating dimensions or clock entries. */
public final class PhantomClockRegistryProbe {
    private PhantomClockRegistryProbe() {}

    public static void refresh(MinecraftServer server) {
        require(server.isSameThread(), "clock registry refresh runs on the server thread");
        var level = server.overworld();
        var before = level.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK);
        var oldHolder = before.getOrThrow(WorldClocks.OVERWORLD);
        var nativeBefore = level.clockManager().createFullSyncPacket();
        var packetHolder = nativeBefore.clockUpdates().keySet().stream()
                .filter(holder -> holder.is(WorldClocks.OVERWORLD)).findFirst().orElseThrow();
        var nativeClock = level.clockManager().getInstance(packetHolder);
        var entries = new ArrayList<>(before.listElements().toList());

        var batch = NexusRegistries.begin(server);
        batch.edit(Registries.WORLD_CLOCK);
        batch.finish();

        var after = level.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK);
        require(after != before && after.size() == before.size(), "only existing clocks are republished");
        for (var entry : entries) {
            var replacement = after.getOrThrow(entry.key());
            require(replacement != entry && replacement.value() == entry.value()
                            && after.getId(replacement.value()) == before.getId(entry.value()),
                    "clock snapshot preserves key, value and numeric ID: " + entry.key());
        }
        var current = after.getOrThrow(WorldClocks.OVERWORLD);
        require(current != oldHolder && current != packetHolder,
                "the Overworld exposes a fresh clock holder");
        var nativeAfter = level.clockManager().createFullSyncPacket();
        require(nativeAfter.clockUpdates().containsKey(packetHolder)
                        && !nativeAfter.clockUpdates().containsKey(current),
                "native clock packets retain their original holder after registry publication");
        require(level.clockManager().getInstance(current) == nativeClock,
                "key-based native clock lookup preserves the installed clock instance");
    }

    public static void verifyRewritten(ServerPlayer player) {
        var level = player.level();
        require(PhantomMining.solarNight(level), "clock rewrite regression requires a broken daytime Sun");
        var live = level.registryAccess().get(WorldClocks.OVERWORLD).orElseThrow();
        var detached = new MappedRegistry<WorldClock>(Registries.WORLD_CLOCK, Lifecycle.stable());
        var alternate = Registry.registerForHolder(detached, WorldClocks.OVERWORLD, live.value());
        detached.freeze();
        require(alternate != live && alternate.is(WorldClocks.OVERWORLD),
                "equal clock keys use distinct holder references");

        long day = Math.floorDiv(level.getDefaultClockTime(), 24_000L);
        var originalState = new ClockNetworkState(day * 24_000L + 1_000L, 0.25F, 1.0F);
        // This unrelated holder is local to the direct-call fixture and is never serialized.
        Holder<WorldClock> unrelated = Holder.direct(new WorldClock());
        var unrelatedState = new ClockNetworkState(123L, 0.5F, 2.0F);
        var clocks = new LinkedHashMap<Holder<WorldClock>, ClockNetworkState>();
        clocks.put(alternate, originalState);
        clocks.put(unrelated, unrelatedState);
        var packet = new ClientboundSetTimePacket(level.getGameTime(), clocks);
        var rewritten = PhantomSkyClock.forPlayer(player, packet);

        require(rewritten != packet && rewritten.gameTime() == packet.gameTime(),
                "a distinct-holder clock packet is rewritten without changing game time");
        require(rewritten.clockUpdates().size() == clocks.size()
                        && rewritten.clockUpdates().containsKey(alternate)
                        && !rewritten.clockUpdates().containsKey(live),
                "rewriting retains the packet's original clock holder keys");
        var changed = rewritten.clockUpdates().get(alternate);
        require(changed != null && changed.totalTicks() == day * 24_000L + 18_000L
                        && changed.partialTick() == 0.0F && changed.rate() == 0.0F,
                "the alternate Overworld holder receives paused midnight");
        require(rewritten.clockUpdates().get(unrelated) == unrelatedState
                        && packet.clockUpdates().get(alternate) == originalState,
                "other clock states and the input packet remain untouched");
    }

    private static void require(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
