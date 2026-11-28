package dev.govnoshevanie2;

import io.netty.handler.stream.ChunkedWriteHandler;
import io.netty.handler.traffic.GlobalChannelTrafficShapingHandler;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.MinecraftServer;
import io.netty.channel.ChannelHandlerContext;

import java.util.concurrent.ScheduledExecutorService;

/** Limits only Polymer's HTTP resource-pack responses, which use separate HTTP connections. */
public final class PolymerPackTrafficLimiter {
    private static final long GLOBAL_WRITE_LIMIT = 2L * 1024 * 1024;
    private static final long CHANNEL_WRITE_LIMIT = 512L * 1024;
    private static final long MAX_CHANNEL_QUEUED_BYTES = 2L * 1024 * 1024;
    private static final long MAX_GLOBAL_QUEUED_BYTES = 8L * 1024 * 1024;
    private static final long CHECK_INTERVAL_MILLIS = 1_000;
    private static final long MAX_DELAY_MILLIS = 15_000;
    private static final String HANDLER_NAME = "govnoshevanie2:polymer_pack_traffic";

    private static GlobalChannelTrafficShapingHandler handler;

    private PolymerPackTrafficLimiter() {}

    public static void initialize() {
        ServerLifecycleEvents.SERVER_STOPPED.register(PolymerPackTrafficLimiter::serverStopped);
    }

    public static void install(ChannelHandlerContext context) {
        var pipeline = context.pipeline();
        if (pipeline.get(HANDLER_NAME) != null) return;

        var chunked = pipeline.context(ChunkedWriteHandler.class);
        if (chunked == null) return;

        var limiter = getOrCreate(context.executor());
        if (pipeline.get(HANDLER_NAME) == null) {
            pipeline.addBefore(chunked.name(), HANDLER_NAME, limiter);
        }
    }

    private static synchronized GlobalChannelTrafficShapingHandler getOrCreate(
            ScheduledExecutorService executor) {
        if (handler == null) {
            handler = new GlobalChannelTrafficShapingHandler(
                    executor,
                    GLOBAL_WRITE_LIMIT,
                    0,
                    CHANNEL_WRITE_LIMIT,
                    0,
                    CHECK_INTERVAL_MILLIS,
                    MAX_DELAY_MILLIS);
            handler.setMaxWriteSize(MAX_CHANNEL_QUEUED_BYTES);
            handler.setMaxGlobalWriteSize(MAX_GLOBAL_QUEUED_BYTES);
        }
        return handler;
    }

    private static synchronized void serverStopped(MinecraftServer server) {
        if (handler != null) {
            handler.release();
            handler = null;
        }
    }
}
