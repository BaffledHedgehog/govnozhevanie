import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.client.multiplayer.RegistryDataCollector;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.common.ClientboundUpdateTagsPacket;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;
import net.minecraft.network.protocol.common.ServerboundResourcePackPacket;
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.network.protocol.common.ServerboundClientInformationPacket;
import net.minecraft.network.protocol.configuration.ClientboundFinishConfigurationPacket;
import net.minecraft.network.protocol.configuration.ClientboundRegistryDataPacket;
import net.minecraft.network.protocol.configuration.ClientboundSelectKnownPacks;
import net.minecraft.network.protocol.configuration.ConfigurationProtocols;
import net.minecraft.network.protocol.configuration.ServerboundFinishConfigurationPacket;
import net.minecraft.network.protocol.configuration.ServerboundSelectKnownPacks;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundChunkBatchFinishedPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.common.ClientboundPostEffectsPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.GameProtocols;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundChunkBatchReceivedPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.handshake.ClientIntent;
import net.minecraft.network.protocol.login.ClientboundLoginCompressionPacket;
import net.minecraft.network.protocol.login.ClientboundLoginFinishedPacket;
import net.minecraft.network.protocol.login.LoginProtocols;
import net.minecraft.network.protocol.login.ServerboundHelloPacket;
import net.minecraft.network.protocol.login.ServerboundLoginAcknowledgedPacket;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.packs.resources.ResourceProvider;
import net.minecraft.world.entity.EntityType;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.entity.HumanoidArm;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import java.util.zip.Deflater;

/** Minimal vanilla-protocol client for checking packet framing and entity type/metadata alignment. */
public final class ProtocolProbe implements AutoCloseable {
    private final Socket socket = new Socket();
    private final DataInputStream in;
    private final DataOutputStream out;
    private int compressionThreshold = -1;
    private ProtocolInfo<?> protocol;
    private ProtocolInfo<net.minecraft.network.protocol.game.ServerGamePacketListener> gameOutbound;
    private final Map<Integer, EntityType<?>> entities = new HashMap<>();
    private int entityPackets;
    private int metadataPackets;
    private int stopSounds;
    private int postEffects;
    private int ownPlayerId = -1;
    private int ordinaryPhaseHits;
    private final Map<String, Integer> sounds = new java.util.TreeMap<>();
    private final int durationSeconds;
    private final Map<UUID, String> expected = new HashMap<>();
    private final Map<UUID, String> observedExpected = new HashMap<>();
    private boolean scopeProbe;
    private long playStartedNanos;
    private boolean scopeUseSent;
    private boolean scopeReleaseSent;

    private ProtocolProbe(String host, int port, int durationSeconds) throws IOException {
        this.durationSeconds = durationSeconds;
        socket.connect(new InetSocketAddress(host, port), 5000);
        socket.setSoTimeout(1000);
        in = new DataInputStream(socket.getInputStream());
        out = new DataOutputStream(socket.getOutputStream());
    }

    public static void main(String[] args) throws Exception {
        String host = args.length > 0 ? args[0] : "127.0.0.1";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 25565;
        int seconds = args.length > 2 ? Integer.parseInt(args[2]) : 15;
        String name = args.length > 3 ? args[3] : "ProtocolProbe";
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        try (ProtocolProbe probe = new ProtocolProbe(host, port, seconds)) {
            for (int i = 4; i < args.length; i++) {
                if (args[i].equals("--scope")) {
                    probe.scopeProbe = true;
                    continue;
                }
                String[] pair = args[i].split(":", 2);
                if (pair.length != 2) throw new IllegalArgumentException("expected UUID:type, got " + args[i]);
                probe.expected.put(UUID.fromString(pair[0]), pair[1].toLowerCase());
            }
            probe.run(host, port, name);
        }
    }

    private void run(String host, int port, String name) throws Exception {
        long started = System.nanoTime();
        writeHandshake(host, port);
        protocol = LoginProtocols.CLIENTBOUND;
        send(LoginProtocols.SERVERBOUND, new ServerboundHelloPacket(name,
                UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8))));
        RegistryDataCollector collector = new RegistryDataCollector();
        boolean inConfiguration = false;
        boolean inPlay = false;
        while ((System.nanoTime() - started) / 1_000_000_000L < durationSeconds) {
            byte[] frame;
            try { frame = readFrame(); }
            catch (java.net.SocketTimeoutException timeout) { sendScheduledScopeActions(); continue; }
            if (frame == null) throw new IOException("server closed connection");
            ByteBuf peek = Unpooled.wrappedBuffer(frame);
            int packetId = readVarInt(peek);
            peek.release();
            Packet<?> packet = decode(protocol, frame);
            if (!inPlay && !(packet instanceof ClientboundRegistryDataPacket)) System.out.println("{\"event\":\"packet\",\"phase\":\"" + protocol.id().id()
                    + "\",\"type\":\"" + packet.type().id() + "\",\"wireId\":" + packetId + "}");
            if (packet.type().id().getPath().contains("disconnect")) throw new IOException("server disconnected: " + packet);
            if (protocol == LoginProtocols.CLIENTBOUND) {
                if (packet instanceof ClientboundLoginCompressionPacket compression) {
                    compressionThreshold = compression.getCompressionThreshold();
                } else if (packet instanceof ClientboundLoginFinishedPacket) {
                    send(LoginProtocols.SERVERBOUND, ServerboundLoginAcknowledgedPacket.INSTANCE);
                    protocol = ConfigurationProtocols.CLIENTBOUND;
                    inConfiguration = true;
                    send(ConfigurationProtocols.SERVERBOUND, new ServerboundClientInformationPacket(
                            new ClientInformation("en_us", 2, ChatVisiblity.FULL, true, 0,
                                    HumanoidArm.RIGHT, false, true, ParticleStatus.ALL)));
                } else if (packet.type().id().toString().contains("disconnect")) {
                    throw new IOException("login rejected: " + packet);
                }
                continue;
            }
            if (inConfiguration) {
                if (packet instanceof ClientboundKeepAlivePacket keepAlive) {
                    send(ConfigurationProtocols.SERVERBOUND, new ServerboundKeepAlivePacket(keepAlive.getId()));
                } else if (packet instanceof ClientboundPingPacket ping) {
                    send(ConfigurationProtocols.SERVERBOUND, new ServerboundPongPacket(ping.getId()));
                } else if (packet instanceof ClientboundResourcePackPushPacket pack) {
                    validatePack(pack, true);
                } else if (packet instanceof ClientboundRegistryDataPacket registry) {
                    collector.appendContents(registry.registry(), registry.entries());
                } else if (packet instanceof ClientboundUpdateTagsPacket tags) {
                    collector.appendTags(tags.tags());
                } else if (packet instanceof ClientboundSelectKnownPacks) {
                    send(ConfigurationProtocols.SERVERBOUND, new ServerboundSelectKnownPacks(List.of()));
                } else if (packet instanceof ClientboundFinishConfigurationPacket) {
                    var access = collector.collectGameRegistries(ResourceProvider.EMPTY, RegistryAccess.EMPTY, false);
                    gameOutbound = GameProtocols.SERVERBOUND_TEMPLATE.bind(RegistryFriendlyByteBuf.decorator(access), new ProbeContext());
                    protocol = GameProtocols.CLIENTBOUND_TEMPLATE.bind(RegistryFriendlyByteBuf.decorator(access));
                    send(ConfigurationProtocols.SERVERBOUND, ServerboundFinishConfigurationPacket.INSTANCE);
                    inConfiguration = false;
                    inPlay = true;
                    playStartedNanos = System.nanoTime();
                    System.out.println("{\"event\":\"play\",\"protocol\":\"" + ConnectionProtocol.PLAY.id() + "\"}");
                }
                continue;
            }
            if (!inPlay) continue;
            if (packet instanceof ClientboundBundlePacket bundle) {
                for (Packet<?> child : bundle.subPackets()) inspect(child);
            } else inspect(packet);
            sendScheduledScopeActions();
            if (packet instanceof ClientboundLoginPacket) {
                ownPlayerId = ((ClientboundLoginPacket)packet).playerId();
                sendGame( new ServerboundPlayerLoadedPacket());
            } else if (packet instanceof ClientboundResourcePackPushPacket pack) {
                validatePack(pack, false);
            } else if (packet instanceof ClientboundKeepAlivePacket keepAlive) {
                sendGame(
                        new ServerboundKeepAlivePacket(keepAlive.getId()));
            } else if (packet instanceof ClientboundPingPacket ping) {
                sendGame(
                        new ServerboundPongPacket(ping.getId()));
            } else if (packet instanceof ClientboundPlayerPositionPacket position) {
                var p = position.change();
                var xyz = p.position();
                sendGame(
                        new ServerboundAcceptTeleportationPacket(position.id(), xyz.x, xyz.y, xyz.z, p.yRot(), p.xRot()));
            } else if (packet instanceof ClientboundChunkBatchFinishedPacket) {
                sendGame( new ServerboundChunkBatchReceivedPacket(64.0f));
            }
            if (packetId < 0) throw new IOException("negative packet id");
        }
        if (!inPlay) throw new IOException("did not enter PLAY before timeout");
        if (!expected.isEmpty() && observedExpected.size() != expected.size()) {
            throw new IOException("expected entities not observed: " + expected.keySet().stream().filter(id -> !observedExpected.containsKey(id)).toList());
        }
        var soundJson = sounds.entrySet().stream().map(entry -> "\"" + escape(entry.getKey()) + "\":" + entry.getValue())
                .collect(java.util.stream.Collectors.joining(","));
        System.out.println("{\"result\":\"ok\",\"seconds\":" + durationSeconds + ",\"entityPackets\":" + entityPackets
                + ",\"metadataPackets\":" + metadataPackets + ",\"expectedEntities\":" + observedExpected.size()
                + ",\"stopSounds\":" + stopSounds + ",\"postEffects\":" + postEffects
                + ",\"ordinaryPhaseHits\":" + ordinaryPhaseHits + ",\"sounds\":{" + soundJson + "}}");
    }

    private void inspect(Packet<?> packet) throws IOException {
        if (scopeProbe && packet instanceof ClientboundSetPlayerTeamPacket team
                && team.getName().equals("gv2_scope")) {
            System.out.println("{\"event\":\"scope_team\",\"name\":\"" + escape(team.getName())
                    + "\",\"method\":\"" + team.getTeamAction() + "\",\"playerAction\":\""
                    + team.getPlayerAction() + "\",\"members\":[" + team.getPlayers().stream()
                    .map(member -> "\"" + escape(member) + "\"").collect(java.util.stream.Collectors.joining(",")) + "]}");
        }
        if (scopeProbe && packet instanceof ClientboundBlockUpdatePacket block) {
            logScopeBlock(block.getPos(), block.getBlockState());
        } else if (scopeProbe && packet instanceof ClientboundSectionBlocksUpdatePacket section) {
            section.runUpdates(this::logScopeBlock);
        }
        if (packet instanceof ClientboundDamageEventPacket damage && damage.entityId() == ownPlayerId
                && entities.get(damage.sourceCauseId()) == net.minecraft.world.entity.EntityTypes.MANNEQUIN) {
            ordinaryPhaseHits++;
            System.out.println("{\"event\":\"ordinary_phase_hit\",\"count\":" + ordinaryPhaseHits + "}");
        }
        if (packet instanceof ClientboundSoundPacket sound) {
            inspectSound(sound.getSound().value().location().toString());
        } else if (packet instanceof ClientboundSoundEntityPacket sound) {
            inspectSound(sound.getSound().value().location().toString());
        } else if (packet instanceof ClientboundStopSoundPacket) {
            stopSounds++;
        } else if (packet instanceof ClientboundPostEffectsPacket effects) {
            postEffects++;
            System.out.println("{\"event\":\"post_effects\",\"active\":\"" + escape(effects.postEffects().toString()) + "\"}");
        } else if (packet instanceof ClientboundLevelEventPacket event && (event.getType() == 2001 || event.getType() == 2014)) {
            System.out.println("{\"event\":\"block_break\",\"type\":" + event.getType() + ",\"state\":\""
                    + escape(Block.stateById(event.getData()).toString()) + "\"}");
        }
        if (packet instanceof ClientboundAddEntityPacket spawn) {
            entities.put(spawn.getId(), spawn.getType());
            entityPackets++;
            String type = String.valueOf(BuiltInRegistries.ENTITY_TYPE.getKey(spawn.getType()));
            String required = expected.get(spawn.getUUID());
            if (spawn.getType() == net.minecraft.world.entity.EntityTypes.ITEM_DISPLAY) {
                System.out.println("{\"event\":\"world_display\",\"id\":" + spawn.getId() + ",\"x\":" + spawn.getX()
                        + ",\"y\":" + spawn.getY() + ",\"z\":" + spawn.getZ() + "}");
            }
            if (required != null) {
                System.out.println("{\"event\":\"spawn\",\"id\":" + spawn.getId() + ",\"uuid\":\"" + spawn.getUUID() + "\",\"type\":\"" + escape(type) + "\"}");
                if (!type.equals(required) && !type.endsWith(":" + required)) throw new IOException("UUID " + spawn.getUUID() + " expected " + required + " but spawned " + type);
                observedExpected.put(spawn.getUUID(), type);
            }
        } else if (packet instanceof ClientboundSetEntityDataPacket metadata) {
            metadataPackets++;
            EntityType<?> type = entities.get(metadata.id());
            for (SynchedEntityData.DataValue<?> value : metadata.packedItems()) {
                if (scopeProbe && value.id() == 0 && value.value() instanceof Byte flags
                        && (type == net.minecraft.world.entity.EntityTypes.MANNEQUIN
                        || type == net.minecraft.world.entity.EntityTypes.ZOMBIE
                        || type == net.minecraft.world.entity.EntityTypes.PIG
                        || type == net.minecraft.world.entity.EntityTypes.COW)) {
                    System.out.println("{\"event\":\"scope_flags\",\"id\":" + metadata.id() + ",\"type\":\""
                            + escape(String.valueOf(BuiltInRegistries.ENTITY_TYPE.getKey(type))) + "\",\"flags\":" + (flags & 0xff) + "}");
                }
                if (scopeProbe && type == net.minecraft.world.entity.EntityTypes.ITEM_DISPLAY
                        && value.value() instanceof net.minecraft.world.item.ItemStack item) {
                    var itemModel = item.get(DataComponents.ITEM_MODEL);
                    if (itemModel != null) System.out.println("{\"event\":\"scope_control_model\",\"id\":"
                            + metadata.id() + ",\"model\":\"" + escape(itemModel.toString()) + "\"}");
                }
                if (type == net.minecraft.world.entity.EntityTypes.ITEM_DISPLAY
                        && value.value() instanceof net.minecraft.world.item.ItemStack item) {
                    var tint = item.get(net.minecraft.core.component.DataComponents.CUSTOM_MODEL_DATA);
                    if (tint != null && !tint.colors().isEmpty()) {
                        System.out.println("{\"event\":\"echo_tint\",\"id\":" + metadata.id()
                                + ",\"color\":" + tint.colors().getFirst() + "}");
                    }
                }
                if (type == net.minecraft.world.entity.EntityTypes.FISHING_BOBBER && value.id() == 9 && value.value() instanceof Float) {
                    throw new IOException("wire type mismatch: FISHING_BOBBER entity " + metadata.id() + " field 9 is Float");
                }
                if (type == net.minecraft.world.entity.EntityTypes.ZOMBIE && value.id() == 15 && value.value() instanceof net.minecraft.world.entity.HumanoidArm) {
                    throw new IOException("wire type mismatch: ZOMBIE entity " + metadata.id() + " field 15 is HumanoidArm");
                }
            }
        }
    }

    private void sendScheduledScopeActions() throws IOException {
        if (!scopeProbe || playStartedNanos == 0) return;
        long elapsedSeconds = (System.nanoTime() - playStartedNanos) / 1_000_000_000L;
        if (!scopeUseSent && elapsedSeconds >= 10) {
            sendGame(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 1, 0.0f, 0.0f));
            scopeUseSent = true;
            System.out.println("{\"event\":\"scope_use\",\"elapsedSeconds\":" + elapsedSeconds + "}");
        }
        if (scopeUseSent && !scopeReleaseSent && elapsedSeconds >= 25) {
            sendGame(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM,
                    BlockPos.ZERO, Direction.DOWN, 2));
            scopeReleaseSent = true;
            System.out.println("{\"event\":\"scope_release\",\"elapsedSeconds\":" + elapsedSeconds + "}");
        }
    }

    private void logScopeBlock(BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        if (pos.getX() >= -606 && pos.getX() <= -600 && pos.getY() >= 99 && pos.getY() <= 104
                && pos.getZ() >= 469 && pos.getZ() <= 485) {
            System.out.println("{\"event\":\"scope_block\",\"x\":" + pos.getX() + ",\"y\":" + pos.getY()
                    + ",\"z\":" + pos.getZ() + ",\"state\":\"" + escape(state.toString()) + "\"}");
        }
    }

    private void inspectSound(String name) {
        if (name.contains("phaseleon") || name.contains("block.stone") || name.contains("block.wood")
                || name.equals("minecraft:entity.player.hurt")
                || name.equals("govnoshevanie2:scope_open")
                || name.equals("govnoshevanie2:drilling_suspension_use")) {
            sounds.merge(name, 1, Integer::sum);
            System.out.println("{\"event\":\"sound\",\"name\":\"" + escape(name) + "\"}");
        }
    }

    private static String escape(String value) { return value.replace("\\", "\\\\").replace("\"", "\\\""); }

    private void validatePack(ClientboundResourcePackPushPacket pack, boolean configuration) throws Exception {
        packReply(pack.id(), ServerboundResourcePackPacket.Action.ACCEPTED, configuration);
        var connection = java.net.URI.create(pack.url()).toURL().openConnection();
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(5000);
        byte[] bytes;
        try (var stream = connection.getInputStream()) { bytes = stream.readNBytes(8_000_001); }
        if (bytes.length > 8_000_000) throw new IOException("probe pack exceeds 8 MB limit");
        var hash = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-1").digest(bytes));
        if (!hash.equalsIgnoreCase(pack.hash())) throw new IOException("resource pack hash mismatch");
        int entries = 0;
        long expanded = 0;
        byte[] buffer = new byte[8192];
        try (var zip = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(bytes))) {
            while (zip.getNextEntry() != null) {
                if (++entries > 10000) throw new IOException("too many pack entries");
                int read;
                while ((read = zip.read(buffer)) >= 0) {
                    if ((expanded += read) > 32_000_000) throw new IOException("expanded pack exceeds 32 MB limit");
                }
            }
        }
        if (entries == 0) throw new IOException("empty pack ZIP");
        packReply(pack.id(), ServerboundResourcePackPacket.Action.DOWNLOADED, configuration);
        // Acknowledgement permits server-side pack-dependent paths. This probe has no renderer.
        packReply(pack.id(), ServerboundResourcePackPacket.Action.SUCCESSFULLY_LOADED, configuration);
        System.out.println("{\"event\":\"pack_validated\",\"sha1\":\"" + hash + "\",\"entries\":"
                + entries + ",\"rendered\":false}");
    }

    private void packReply(UUID id, ServerboundResourcePackPacket.Action action, boolean configuration) throws IOException {
        var packet = new ServerboundResourcePackPacket(id, action);
        if (configuration) send(ConfigurationProtocols.SERVERBOUND, packet);
        else sendGame( packet);
    }

    private <L extends net.minecraft.network.PacketListener> void send(ProtocolInfo<L> info, Packet<? super L> packet) throws IOException {
        encode(info, packet);
    }

    private void sendGame(Packet<? super net.minecraft.network.protocol.game.ServerGamePacketListener> packet) throws IOException {
        send(gameOutbound, packet);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void encode(ProtocolInfo info, Packet packet) throws IOException {
        ByteBuf body = Unpooled.buffer();
        ((StreamCodec<ByteBuf, Packet>) info.codec()).encode(body, packet);
        writeFrame(body);
    }

    private Packet<?> decode(ProtocolInfo<?> info, byte[] body) throws IOException {
        ByteBuf data = Unpooled.wrappedBuffer(body);
        try {
            var packet = (Packet<?>) ((StreamCodec<ByteBuf, ?>) info.codec()).decode(data);
            if (data.isReadable()) throw new IOException("undecoded trailing bytes: " + data.readableBytes() + " in " + packet.type());
            return packet;
        }
        catch (RuntimeException error) { throw new IOException("decode failed under " + info.id() + ": " + error, error); }
        finally { data.release(); }
    }

    private void writeHandshake(String host, int port) throws IOException {
        ByteBuf body = Unpooled.buffer();
        writeVarInt(body, 0);
        writeVarInt(body, SharedConstants.getProtocolVersion());
        writeString(body, host);
        body.writeShort(port);
        writeVarInt(body, ClientIntent.LOGIN.id());
        writeFrame(body);
    }

    private byte[] readFrame() throws IOException {
        int length = readVarInt(in);
        if (length < 0 || length > 8_000_000) throw new IOException("invalid frame length " + length);
        byte[] bytes = in.readNBytes(length);
        if (bytes.length != length) return null;
        if (compressionThreshold < 0) return bytes;
        ByteBuf wrapped = Unpooled.wrappedBuffer(bytes);
        int uncompressedLength = readVarInt(wrapped);
        if (uncompressedLength < 0 || uncompressedLength > 8_000_000) throw new IOException("invalid uncompressed frame size");
        byte[] payload = new byte[wrapped.readableBytes()]; wrapped.readBytes(payload);
        wrapped.release();
        if (uncompressedLength == 0) return payload;
        Inflater inflater = new Inflater(); inflater.setInput(payload);
        byte[] decoded = new byte[uncompressedLength];
        try {
            int actual = inflater.inflate(decoded);
            if (actual != uncompressedLength || !inflater.finished()) throw new IOException("bad compressed frame");
        } catch (DataFormatException ex) { throw new IOException("bad zlib frame", ex); }
        finally { inflater.end(); }
        return decoded;
    }

    private void writeFrame(ByteBuf body) throws IOException {
        int n = body.readableBytes(); byte[] data = new byte[n]; body.readBytes(data);
        body.release();
        ByteBuf frame = Unpooled.buffer();
        if (compressionThreshold >= 0) {
            if (n >= compressionThreshold) {
                writeVarInt(frame, n);
                Deflater deflater = new Deflater(); deflater.setInput(data); deflater.finish();
                byte[] compressed = new byte[n + 128]; int size = deflater.deflate(compressed); deflater.end();
                frame.writeBytes(compressed, 0, size);
            } else { writeVarInt(frame, 0); frame.writeBytes(data); }
        } else frame.writeBytes(data);
        int length = frame.readableBytes();
        try {
            writeVarInt(out, length);
            byte[] framed = new byte[length]; frame.readBytes(framed); out.write(framed); out.flush();
        } finally { frame.release(); }
    }

    private static int readVarInt(DataInputStream stream) throws IOException {
        int value = 0, shift = 0;
        while (shift < 35) { int b = stream.readUnsignedByte(); value |= (b & 0x7f) << shift; if ((b & 0x80) == 0) return value; shift += 7; }
        throw new IOException("oversized varint");
    }
    private static int readVarInt(ByteBuf buf) { int value = 0, shift = 0; while (shift < 35) { int b = buf.readUnsignedByte(); value |= (b & 0x7f) << shift; if ((b & 0x80) == 0) return value; shift += 7; } throw new IllegalArgumentException("oversized varint"); }
    private static void writeVarInt(ByteBuf buf, int value) { while ((value & -128) != 0) { buf.writeByte(value & 127 | 128); value >>>= 7; } buf.writeByte(value); }
    private static void writeVarInt(DataOutputStream stream, int value) throws IOException { while ((value & -128) != 0) { stream.writeByte(value & 127 | 128); value >>>= 7; } stream.writeByte(value); }
    private static void writeString(ByteBuf buf, String value) { byte[] bytes = value.getBytes(StandardCharsets.UTF_8); writeVarInt(buf, bytes.length); buf.writeBytes(bytes); }
    @Override public void close() throws IOException { socket.close(); }

    private static final class ProbeContext implements GameProtocols.Context {
        public boolean hasInfiniteMaterials() { return false; }
        public boolean canUseCommandBlocks() { return false; }
    }
}
