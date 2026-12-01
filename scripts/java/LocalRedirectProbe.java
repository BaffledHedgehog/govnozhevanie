package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;
import net.minecraft.network.protocol.common.ClientboundTransferPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import java.nio.file.*;
import java.util.*;

/** Internal native configuration probe; captures packets without connecting to a destination. */
public final class LocalRedirectProbe implements ModInitializer {
    private final Map<String, Object> checks = new LinkedHashMap<>();
    private Path config;
    private byte[] original;
    private int ticks;
    private boolean done;
    @Override public void onInitialize() {
        Path work = Path.of(System.getProperty("gv2.redirectWork")).toAbsolutePath().normalize();
        config = FabricLoader.getInstance().getConfigDir().resolve("govnoshevanie2/local-redirect.json").toAbsolutePath().normalize();
        if (!config.startsWith(work.resolve("server/config"))) throw new IllegalStateException("Not the isolated test server config");
        try {
            original = Files.exists(config) ? Files.readAllBytes(config) : null;
            Files.createDirectories(config.getParent());
            Files.writeString(config, "{\"enabled\":true,\"host\":\"127.0.0.1\",\"port\":25917,\"excludedUsernames\":[\"BaffledHedgehog\",\"AnotherException\"]}");
        } catch (Exception error) { throw new RuntimeException(error); }
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            try {
                if (original == null) Files.deleteIfExists(config); else Files.write(config, original);
            } catch (Exception error) { throw new RuntimeException(error); }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || ++ticks < 40) return;
            done = true;
            try {
                var owner = new Capture(server, "BaffledHedgehog");
                require(!LocalRedirect.transfer(owner) && owner.sent.isEmpty(), "BaffledHedgehog keeps normal resource-pack configuration");
                for (String name : List.of("GV2OtherPlayer", "baffledhedgehog", "AnotherException")) {
                    var foreign = new Capture(server, name);
                    foreign.startConfiguration();
                    require(foreign.sent.size() == 1 && foreign.sent.getFirst() instanceof ClientboundTransferPacket transfer
                                    && transfer.host().equals("127.0.0.1") && transfer.port() == 25917,
                            "native configuration immediately transfers " + name + ": "
                                    + foreign.sent.stream().map(packet -> packet.getClass().getSimpleName() + ":" + packet).toList());
                    require(foreign.sent.stream().noneMatch(ClientboundResourcePackPushPacket.class::isInstance),
                            "no resource-pack offer or normal configuration packets for " + name);
                }
                checks.put("status", "PASS");
            } catch (Throwable error) { error.printStackTrace(); checks.put("status", "FAIL"); checks.put("error", error.toString()); }
            finally {
                try { Files.writeString(work.resolve("local-redirect.json"), new GsonBuilder().setPrettyPrinting().create().toJson(checks)); }
                catch (Exception error) { error.printStackTrace(); }
                server.halt(false);
            }
        });
    }
    private void require(boolean passed, String check) { if (!passed) throw new AssertionError(check); checks.put(check, true); }
    private static final class Capture extends ServerConfigurationPacketListenerImpl {
        final List<Packet<?>> sent = new ArrayList<>();
        Capture(MinecraftServer server, String name) {
            super(server, new Connection(PacketFlow.SERVERBOUND), CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), name), false));
        }
        @Override public void send(Packet<?> packet) { sent.add(packet); }
        @Override public void send(Packet<?> packet, io.netty.channel.ChannelFutureListener listener) { sent.add(packet); }
    }
}
