package dev.govnoshevanie2;

import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.protocol.common.ClientboundTransferPacket;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;

import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;

/** Optional local gateway; absent configuration leaves hosted servers unchanged. */
public final class LocalRedirect {
    private record Target(String host, int port, Set<String> excluded) {}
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
                var excluded = new HashSet<String>();
                for (var name : json.getAsJsonArray("excludedUsernames")) excluded.add(name.getAsString());
                target = new Target(host, port, Set.copyOf(excluded));
            } catch (Exception failure) {
                throw new IllegalStateException("Cannot read local redirect config: " + path, failure);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> target = null);
    }

    public static boolean transfer(ServerConfigurationPacketListenerImpl handler) {
        var destination = target;
        if (destination == null || destination.excluded.contains(handler.getOwner().name())) return false;
        handler.send(new ClientboundTransferPacket(destination.host, destination.port));
        return true;
    }
}
