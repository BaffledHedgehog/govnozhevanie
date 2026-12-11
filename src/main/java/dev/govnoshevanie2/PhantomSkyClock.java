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
        var overworld = player.level().registryAccess().get(net.minecraft.world.clock.WorldClocks.OVERWORLD).orElse(null);
        if (overworld == null) return packet;
        var clocks = packet.clockUpdates();
        var state = clocks.get(overworld);
        if (state == null) return packet;

        long clockDay = Math.floorDiv(state.totalTicks(), 24_000L);
        long fakeTicks = clockDay * 24_000L + 18_000L;
        var rewritten = new java.util.HashMap<>(clocks);
        rewritten.put(overworld, new net.minecraft.world.clock.ClockNetworkState(
                fakeTicks, 0, 0));
        return new ClientboundSetTimePacket(packet.gameTime(), rewritten);
    }
}
