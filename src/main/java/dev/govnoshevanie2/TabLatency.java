package dev.govnoshevanie2;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Publishes Grim's existing end-to-end transaction RTT to the server-thread TAB update. */
public final class TabLatency {
    private static final boolean TRANSACTIONS = FabricLoader.getInstance().isModLoaded("grimac");
    private static final long STALE_NANOS = 30_000_000_000L;
    private static final ConcurrentHashMap<UUID, Sample> SAMPLES = new ConcurrentHashMap<>();

    private static final class Sample {
        final ServerGamePacketListenerImpl connection;
        long source = Long.MIN_VALUE;
        volatile int millis = -1;
        volatile long received;
        Sample(ServerGamePacketListenerImpl connection) { this.connection = connection; }
        synchronized void record(long generation, int ping, long now) {
            if (generation < source) return;
            source = generation;
            millis = ping;
            received = now;
        }
    }

    private TabLatency() {}

    static void join(ServerGamePacketListenerImpl connection) {
        SAMPLES.put(connection.player.getUUID(), new Sample(connection));
    }

    static void disconnect(ServerGamePacketListenerImpl connection) {
        UUID id = connection.player.getUUID();
        Sample sample = SAMPLES.get(id);
        if (sample != null && sample.connection == connection) SAMPLES.remove(id, sample);
    }

    public static void record(UUID player, long sourceGeneration, int millis) {
        if (millis < 0) return;
        Sample sample = SAMPLES.get(player);
        if (sample != null) sample.record(sourceGeneration, millis, System.nanoTime());
    }

    static int ping(ServerGamePacketListenerImpl connection, long now) {
        if (!TRANSACTIONS) return Math.max(-1, connection.latency());
        Sample sample = SAMPLES.get(connection.player.getUUID());
        if (sample == null || sample.connection != connection || sample.millis < 0
                || now - sample.received > STALE_NANOS) return -1;
        return sample.millis;
    }

    static void clear() { SAMPLES.clear(); }
}
