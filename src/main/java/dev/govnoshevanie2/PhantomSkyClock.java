package dev.govnoshevanie2;

import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.server.level.ServerPlayer;

/** Sends a fresh per-player clock sync when phantom solar night changes. */
public final class PhantomSkyClock {
    private PhantomSkyClock() {}

    /** Call when the player's solar-night state changes; the packet mixin rewrites only that player's view. */
    public static void synchronize(ServerPlayer player) {
        if (player.level().dimension() != net.minecraft.world.level.Level.OVERWORLD) return;
        player.connection.send(player.level().clockManager().createFullSyncPacket());
    }

    public static ClientboundSetTimePacket forPlayer(ServerPlayer player, ClientboundSetTimePacket packet) {
        if (!PhantomMining.solarNight(player.level())) return packet;
        var clocks = packet.clockUpdates();
        // Nexus registry publication replaces holder references. Packets still
        // use the clock manager's original keys, so match the persistent ID.
        var entry=clocks.entrySet().stream()
                .filter(candidate->candidate.getKey().is(net.minecraft.world.clock.WorldClocks.OVERWORLD))
                .findFirst().orElse(null);
        if(entry==null)return packet;
        var state=entry.getValue();

        long clockDay = Math.floorDiv(state.totalTicks(), 24_000L);
        long fakeTicks = clockDay * 24_000L + 18_000L;
        var rewritten = new java.util.HashMap<>(clocks);
        rewritten.put(entry.getKey(), new net.minecraft.world.clock.ClockNetworkState(
                fakeTicks, 0, 0));
        return new ClientboundSetTimePacket(packet.gameTime(), rewritten);
    }
}
