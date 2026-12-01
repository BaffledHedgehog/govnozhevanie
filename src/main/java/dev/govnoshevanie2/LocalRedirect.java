package dev.govnoshevanie2;

import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.protocol.common.ClientboundTransferPacket;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;

import java.nio.file.Files;

/** Optional local gateway; absent configuration leaves hosted servers unchanged. */
public final class LocalRedirect {
    private static final String PACK_ALLOWED_USERNAME = "BaffledHedgehog";
    private record Target(String host, int port) {}
    private static Target target;
    private LocalRedirect() {}

    public static void initialize() {
        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            target = null;
            var path = FabricLoader.getInstance().getConfigDir().resolve("govnoshevanie2/local-redirect.json");
            if (!Files.exists(path)) return;
            try (var reader = Files.newBufferedReader(path)) {
                var json = JsonParser.parseReader(reader).getAsJsonObject();
                if (!json.get("enabled").getAsBoolean()) return;
                String host = json.get("host").getAsString();
                int port = json.get("port").getAsInt();
                if (host.isBlank() || port < 1 || port > 65535) throw new IllegalArgumentException("Invalid transfer destination");
                target = new Target(host, port);
            } catch (Exception failure) {
                throw new IllegalStateException("Cannot read local redirect config: " + path, failure);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> target = null);
    }

    public static boolean transfer(ServerConfigurationPacketListenerImpl handler) {
        var destination = target;
        // The local gateway is recognized by its enabled redirect configuration, not by
        // the connection address. Run before configuration tasks can offer any resource pack.
        if (destination == null || PACK_ALLOWED_USERNAME.equals(handler.getOwner().name())) return false;
        handler.send(new ClientboundTransferPacket(destination.host, destination.port));
        return true;
    }
}
