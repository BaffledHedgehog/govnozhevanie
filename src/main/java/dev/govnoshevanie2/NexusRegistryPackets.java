package dev.govnoshevanie2;

import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundChunksBiomesPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.common.ClientboundUpdateTagsPacket;
import net.minecraft.world.level.chunk.PalettedContainerFactory;

/** Recipient-local copies of shared preencoded biome bytes; never changes live chunks/packets. */
public final class NexusRegistryPackets {
    private NexusRegistryPackets() {}

    public static Packet<?> forRecipient(Packet<?> packet, RegistryAccess recipient, RegistryAccess current) {
        NexusRegistryItemPackets.validate(packet, recipient, current);
        if (packet instanceof ClientboundLevelChunkWithLightPacket chunk) {
            if (((NexusBiomeWireSource) chunk.chunkData()).nexus$sourceRegistries() == null)
                throw new NeedsSync("unavailable chunk registry snapshot");
            validateBiomes(chunk.chunkData().getReadBuffer(), (NexusBiomeWireSource) chunk.chunkData(), recipient, true);
            chunk.chunkData().forEachBlockEntityTag(chunk.x(), chunk.z(), (pos, type, tag) -> validateNbt(tag, recipient, current));
            return packet; // Its native encoder re-encodes biomes after AntiXray's readiness queue.
        }
        if (packet instanceof ClientboundChunksBiomesPacket update) {
            for (var data : update.chunkBiomeData()) {
                if (((NexusBiomeWireSource) (Object) data).nexus$sourceRegistries() == null)
                    throw new NeedsSync("unavailable biome-update registry snapshot");
                validateBiomes(data.getReadBuffer(), (NexusBiomeWireSource) (Object) data, recipient, false);
            }
            return packet;
        }
        if (packet instanceof net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket block)
            validateNbt(block.getTag(), recipient, current);
        // Tag payloads contain naked numeric IDs, not Holder codecs. Validate these explicitly.
        if (packet instanceof ClientboundUpdateTagsPacket tags) {
            for (var entry : tags.tags().entrySet()) {
                var previous = recipient.lookup(entry.getKey()).orElse(null);
                var latest = current.lookup(entry.getKey()).orElse(null);
                for (var ids : entry.getValue().tags().values()) for (int id : ids) {
                    if (previous == null || latest == null || id < 0 || id >= previous.size()
                            || !sameKey(previous, latest, id)) throw new NeedsSync("tag registry " + entry.getKey().identifier());
                }
            }
        }
        return packet;
    }

    private static void validateBiomes(FriendlyByteBuf in, NexusBiomeWireSource source, RegistryAccess recipient, boolean hasBlocks) {
        try {
            if (source.nexus$sourceRegistries() == recipient) return;
            int sections = source.nexus$sectionCount();
            if (sections <= 0 || sections > 512) throw new NeedsSync("invalid chunk section count");
            var factory = PalettedContainerFactory.create(source.nexus$sourceRegistries());
            var target = recipient.lookupOrThrow(Registries.BIOME);
            for (int section = 0; section < sections; section++) {
                if (hasBlocks) { in.skipBytes(4); skipBlockPalette(in); }
                var biomes = factory.createForBiomes(); biomes.read(in);
                biomes.getAll(holder -> {
                    var key = holder.unwrapKey().orElseThrow();
                    if (target.get(key).isEmpty()) throw new NeedsSync("biome " + key.identifier());
                });
            }
            if (in.isReadable()) throw new NeedsSync("chunk section count mismatch");
        } finally { in.release(); }
    }

    /** Native block-entity payloads are opaque NBT to the packet codec, including rich text/items. */
    static void validateNbt(net.minecraft.nbt.Tag root, RegistryAccess recipient, RegistryAccess current) {
        if (root == null) return;
        var pending = new java.util.ArrayDeque<net.minecraft.nbt.Tag>(); pending.add(root);
        var checked = new java.util.HashSet<String>();
        int visited = 0;
        while (!pending.isEmpty()) {
            if (++visited > 1_000_000) throw new NeedsSync("oversized registry-dependent NBT");
            var tag = pending.removeLast();
            if (tag instanceof net.minecraft.nbt.CompoundTag compound) {
                for (var entry : compound.entrySet()) {
                    validateReferences(entry.getKey(), checked, recipient, current);
                    pending.add(entry.getValue());
                }
            } else if (tag instanceof net.minecraft.nbt.ListTag list) {
                for (var child : list) pending.add(child);
            } else if (tag instanceof net.minecraft.nbt.StringTag) {
                validateReferences(tag.asString().orElseThrow(), checked, recipient, current);
            }
        }
    }
    private static void validateReferences(String value, java.util.Set<String> checked, RegistryAccess recipient, RegistryAccess current) {
        var match = NEXUS_ID.matcher(value);
        while (match.find()) {
            String text = match.group();
            if (!checked.add(text)) continue;
            var id = net.minecraft.resources.Identifier.parse(text);
            boolean known = recipient.registries().anyMatch(entry -> entry.value().containsKey(id));
            if (!known && current.registries().anyMatch(entry -> entry.value().containsKey(id)))
                throw new NeedsSync("NBT registry reference " + text);
        }
    }
    private static final java.util.regex.Pattern NEXUS_ID = java.util.regex.Pattern.compile("govnoshevanie2:nexus/[a-z0-9_./-]+");

    /** Called only by native STREAM_CODEC getters, preserving the original packet/readiness identity. */
    public static byte[] forEncoding(byte[] bytes, NexusBiomeWireSource source, boolean hasBlocks) {
        var context = net.fabricmc.fabric.api.networking.v1.context.PacketContext.get();
        if (context == null || source.nexus$sourceRegistries() == null) return bytes;
        var recipient = NexusClientRegistrySync.recipientRegistries(context);
        if (recipient == null || recipient == source.nexus$sourceRegistries()) return bytes;
        return biomes(bytes, source, recipient, hasBlocks);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static boolean sameKey(net.minecraft.core.Registry previous, net.minecraft.core.Registry latest, int id) {
        Object before = previous.byId(id), after = latest.byId(id);
        return before != null && after != null && java.util.Objects.equals(previous.getKey(before), latest.getKey(after));
    }

    static byte[] biomes(byte[] bytes, NexusBiomeWireSource source, RegistryAccess recipient, boolean hasBlocks) {
        RegistryAccess original = source.nexus$sourceRegistries();
        int sections = source.nexus$sectionCount();
        if (original == null || sections <= 0 || sections > 512) throw new NeedsSync("unavailable chunk registry snapshot");
        var sourceFactory = PalettedContainerFactory.create(original);
        var targetFactory = PalettedContainerFactory.create(recipient);
        var targetBiomes = recipient.lookupOrThrow(Registries.BIOME);
        var in = new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes));
        var out = new FriendlyByteBuf(Unpooled.buffer(bytes.length + 256, 8 * 1024 * 1024));
        try {
            for (int section = 0; section < sections; section++) {
                if (hasBlocks) {
                    int start = in.readerIndex();
                    in.skipBytes(4); // Native26.3: nonempty-block and fluid counts.
                    skipBlockPalette(in);
                    out.writeBytes(in, start, in.readerIndex() - start); // Preserve Polymer/AntiXray bytes exactly.
                }
                var old = sourceFactory.createForBiomes();
                old.read(in);
                var replacement = targetFactory.createForBiomes();
                for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++) {
                    var key = old.get(x, y, z).unwrapKey().orElseThrow();
                    var holder = targetBiomes.get(key).orElseThrow(() -> new NeedsSync("biome " + key.identifier()));
                    replacement.set(x, y, z, holder);
                }
                writeDetachedPalette(replacement, out);
            }
            if (in.isReadable()) throw new NeedsSync("chunk section count mismatch");
            byte[] result = new byte[out.readableBytes()];
            out.getBytes(0, result);
            return result;
        } finally { in.release(); out.release(); }
    }

    /** A detached biome repack has no AntiXray block section or packet bookkeeping. */
    static void writeDetachedPalette(net.minecraft.world.level.chunk.PalettedContainer<?> palette, FriendlyByteBuf buffer) {
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("antixray")) {
            ScopedValue.where(dev.govnoshevanie2.mixin.AntiXrayArgumentsAccess.nexus$packetInfo(), (Object) null)
                    .where(dev.govnoshevanie2.mixin.AntiXrayArgumentsAccess.nexus$sectionIndex(), -1)
                    .run(() -> palette.write(buffer));
        } else palette.write(buffer);
    }

    /** Native26.3 block palette framing; do not resolve or rewrite Polymer/AntiXray state IDs. */
    private static void skipBlockPalette(FriendlyByteBuf in) {
        int bits = in.readUnsignedByte();
        if (bits == 0) { in.readVarInt(); return; }
        if (bits > 32) throw new NeedsSync("invalid block palette width");
        if (bits <= 8) {
            int entries = in.readVarInt();
            if (entries < 1 || entries > 256) throw new NeedsSync("invalid block palette length");
            for (int i = 0; i < entries; i++) in.readVarInt();
        }
        int perLong = 64 / bits;
        in.skipBytes(((4096 + perLong - 1) / perLong) * Long.BYTES);
    }

    static final class NeedsSync extends RuntimeException {
        NeedsSync(String message) { super(message); }
    }
}
