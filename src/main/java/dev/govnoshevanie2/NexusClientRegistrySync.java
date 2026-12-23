package dev.govnoshevanie2;

import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.fabricmc.fabric.api.networking.v1.context.PacketContextProvider;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Lazy per-recipient registry catch-up. A publication itself never removes bystanders from play. */
public final class NexusClientRegistrySync {
    private static final Map<MinecraftServer, State> SERVERS = new ConcurrentHashMap<>();
    private static final int MAX_PACKET_BYTES = 8 * 1024 * 1024;
    private static final int MAX_DEFERRED_CHAT = 128;
    private static final class State {
        final Map<UUID, Client> clients = new ConcurrentHashMap<>();
        final Map<UUID, ServerPlayer> pending = new ConcurrentHashMap<>();
    }
    private static final class Client {
        volatile RegistryAccess registries;
        volatile long version;
        volatile StreamCodec<io.netty.buffer.ByteBuf, ?> codec;
        volatile ServerGamePacketListenerImpl waiting;
        final ArrayDeque<Packet<?>> chat = new ArrayDeque<>();
    }
    private NexusClientRegistrySync() {}

    public static void initialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            var state = SERVERS.get(server);
            if (state == null) return;
            for (var entry : new ArrayList<>(state.pending.entrySet())) {
                if (!state.pending.remove(entry.getKey(), entry.getValue())) continue;
                var player = entry.getValue();
                var client = state.clients.get(entry.getKey());
                if (client != null && !player.isRemoved() && player.connection == client.waiting
                        && server.getPlayerList().getPlayer(entry.getKey()) == player) player.connection.switchToConfig();
                else {
                    if (client == null || client.waiting == player.connection) {
                        if (client != null) state.clients.remove(entry.getKey(), client);
                        NexusWorlds.cancelQueuedConfiguration(server,entry.getKey());
                    }
                }
            }
        });
    }

    /** Called with the exact composite captured by native SynchronizeRegistriesTask. */
    public static void configuration(MinecraftServer server, UUID player, RegistryAccess registries) {
        var client = SERVERS.computeIfAbsent(server, ignored -> new State()).clients.computeIfAbsent(player, ignored -> new Client());
        client.registries = registries;
        client.version = NexusRegistries.version(server);
        client.codec = GameProtocols.CLIENTBOUND_TEMPLATE.bind(RegistryFriendlyByteBuf.decorator(registries)).codec();
    }

    public static void joined(ServerPlayer player) {
        var state = SERVERS.computeIfAbsent(player.level().getServer(), ignored -> new State());
        var client = state.clients.get(player.getUUID());
        if (client == null) { configuration(player.level().getServer(), player.getUUID(), player.level().registryAccess()); return; }
        client.waiting = null;
        ArrayList<Packet<?>> replay;
        synchronized (client.chat) { replay = new ArrayList<>(client.chat); client.chat.clear(); }
        for (var packet : replay) player.connection.send(packet);
        if (client.version != NexusRegistries.version(player.level().getServer())) request(player);
    }

    public static void request(ServerPlayer player) {
        var server = player.level().getServer();
        var state = SERVERS.computeIfAbsent(server, ignored -> new State());
        var client = state.clients.computeIfAbsent(player.getUUID(), ignored -> new Client());
        synchronized (client) {
            if (client.waiting == player.connection) return;
            client.waiting = player.connection;
            NexusWorlds.queuedConfiguration(player.getUUID());
            state.pending.put(player.getUUID(), player);
        }
    }

    /** Runs before Connection/PacketEvents/Netty sees an unsafe play packet. Null defers native state to rejoin. */
    public static Packet<?> outbound(ServerGamePacketListenerImpl connection, Packet<?> packet) {
        return outbound(connection, packet, true);
    }

    private static Packet<?> outbound(ServerGamePacketListenerImpl connection, Packet<?> packet, boolean ownsDeferredChat) {
        if (packet instanceof ClientboundStartConfigurationPacket) return packet;
        var player = connection.player;
        var server = player.level().getServer();
        var state = SERVERS.get(server);
        var client = state == null ? null : state.clients.get(player.getUUID());
        if (client == null) return packet; // Native initial login is configured before the first JOIN.
        if (client.waiting == connection || ((dev.govnoshevanie2.mixin.NexusGameConnectionAccess) connection).nexus$waitingForConfiguration()) {
            if (ownsDeferredChat) deferChat(client, packet);
            return null;
        }
        if (client.version == NexusRegistries.version(server)) return packet;
        if (registryFree(packet)) return packet;
        if (client.registries == null || client.codec == null) { request(player); if (ownsDeferredChat) deferChat(client, packet); return null; }
        if (packet instanceof ClientboundBundlePacket bundle) {
            var children = new ArrayList<Packet<? super ClientGamePacketListener>>();
            for (var child : bundle.subPackets()) {
                var safe = outbound(connection, child, false);
                if (safe == null) {
                    // The entire native bundle is dropped. Its outermost owner
                    // preserves every chat child once, including earlier safe ones.
                    if (ownsDeferredChat) deferChat(client, packet);
                    return null;
                }
                @SuppressWarnings("unchecked") var typed = (Packet<? super ClientGamePacketListener>) safe;
                children.add(typed);
            }
            return new ClientboundBundlePacket(children);
        }
        try {
            var safe = NexusRegistryPackets.forRecipient(packet, client.registries, server.registryAccess());
            // Opaque chunk palettes/NBT were checked above, without serializing block data twice.
            if (!(safe instanceof ClientboundLevelChunkWithLightPacket || safe instanceof ClientboundChunksBiomesPacket))
                validate(connection, safe, client);
            return safe;
        } catch (RuntimeException missingRegistryReference) {
            // Fail closed only for this stale receiver. At the current version native encoding
            // handles malformed packets normally, so a non-registry bug cannot cause a retry loop.
            request(player);
            if (ownsDeferredChat) deferChat(client, packet);
            return null;
        }
    }

    /** Audited26.3 fields: primitives, positions, static block IDs/enums, light arrays and entity IDs only. */
    private static boolean registryFree(Packet<?> packet) {
        return packet instanceof ClientboundMoveEntityPacket || packet instanceof ClientboundEntityPositionSyncPacket
                || packet instanceof ClientboundTeleportEntityPacket || packet instanceof ClientboundRotateHeadPacket
                || packet instanceof ClientboundSetEntityMotionPacket || packet instanceof ClientboundSetHealthPacket
                || packet instanceof ClientboundSetExperiencePacket || packet instanceof ClientboundSetPassengersPacket
                || packet instanceof ClientboundRemoveEntitiesPacket || packet instanceof ClientboundEntityEventPacket
                || packet instanceof ClientboundHurtAnimationPacket || packet instanceof ClientboundAnimatePacket
                || packet instanceof ClientboundBlockUpdatePacket || packet instanceof ClientboundSectionBlocksUpdatePacket
                || packet instanceof ClientboundBlockEventPacket || packet instanceof ClientboundBlockDestructionPacket
                || packet instanceof ClientboundLightUpdatePacket || packet instanceof ClientboundLevelEventPacket
                || packet instanceof ClientboundGameEventPacket || packet instanceof ClientboundForgetLevelChunkPacket
                || packet instanceof ClientboundChunkBatchStartPacket || packet instanceof ClientboundChunkBatchFinishedPacket
                || packet instanceof ClientboundSetChunkCacheCenterPacket || packet instanceof ClientboundSetChunkCacheRadiusPacket
                || packet instanceof ClientboundSetSimulationDistancePacket || packet instanceof ClientboundSetHeldSlotPacket
                || packet instanceof ClientboundCooldownPacket || packet instanceof ClientboundContainerClosePacket
                || packet instanceof ClientboundContainerSetDataPacket
                || packet instanceof net.minecraft.network.protocol.common.ClientboundKeepAlivePacket
                || packet instanceof net.minecraft.network.protocol.common.ClientboundPingPacket;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void validate(ServerGamePacketListenerImpl connection, Packet<?> packet, Client client) {
        var raw = Unpooled.buffer(256, MAX_PACKET_BYTES);
        var actual = ((PacketContextProvider) connection).getPacketContext();
        PacketContext view = new PacketContext() {
            @Override public <T> T get(ReadKey<T> key) {
                // Polymer stores the authoritative original item inside its wire copy.
                // That private NBT must use the current server registries. The bound
                // StreamCodec still encodes/decodes public fields for this recipient.
                if (key == REGISTRY_ACCESS) return (T) connection.player.level().getServer().registryAccess();
                return actual.get(key);
            }
            @Override public <T> void set(Key<T> key, T value) { actual.set(key, value); }
        };
        try {
            PacketContext.runWithContext(new PacketContextProvider() {
                @Override public PacketContext getPacketContext() { return view; }
            }, () -> {
                var codec = (StreamCodec) client.codec;
                codec.encode(raw, packet);
            });
            // Decode the fresh wire copy as a client: no server PacketContext, Polymer item
            // recovery/cache lookup, or mutation of the authoritative original item is allowed.
            PacketContext.runWithoutContext(() -> {
                ((StreamCodec) client.codec).decode(raw);
                if (raw.isReadable()) throw new IllegalStateException("Unconsumed native play packet");
            });
        } finally { raw.release(); }
    }

    private static void deferChat(Client client, Packet<?> packet) {
        if (packet instanceof ClientboundBundlePacket bundle) { for (var child : bundle.subPackets()) deferChat(client, child); return; }
        if (!(packet instanceof ClientboundSystemChatPacket || packet instanceof ClientboundPlayerChatPacket
                || packet instanceof ClientboundDisguisedChatPacket || packet instanceof ClientboundDeleteChatPacket)) return;
        synchronized (client.chat) {
            if (client.chat.size() == MAX_DEFERRED_CHAT) client.chat.removeFirst();
            client.chat.addLast(packet);
        }
    }
    public static long clientVersion(ServerPlayer player) {
        var state = SERVERS.get(player.level().getServer());
        var client = state == null ? null : state.clients.get(player.getUUID());
        return client == null ? -1 : client.version;
    }
    public static boolean waiting(ServerPlayer player) {
        var state = SERVERS.get(player.level().getServer());
        var client = state == null ? null : state.clients.get(player.getUUID());
        return client != null && client.waiting != null;
    }
    public static RegistryAccess recipientRegistries(PacketContext context) {
        var server = context.get(PacketContext.SERVER_INSTANCE);
        var profile = context.get(PacketContext.GAME_PROFILE);
        var state = server == null ? null : SERVERS.get(server);
        var client = state == null || profile == null ? null : state.clients.get(profile.id());
        return client == null ? context.get(PacketContext.REGISTRY_ACCESS) : client.registries;
    }
    public static void disconnected(MinecraftServer server, UUID player) {
        var state = SERVERS.get(server);
        if (state != null) { state.clients.remove(player); state.pending.remove(player); }
    }
    public static void clear(MinecraftServer server) { SERVERS.remove(server); }
}
