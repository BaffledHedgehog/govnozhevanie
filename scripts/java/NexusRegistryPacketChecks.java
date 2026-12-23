package dev.govnoshevanie2;

import com.mojang.serialization.Lifecycle;
import io.netty.buffer.Unpooled;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import java.util.*;

/** Native global-palette framing, recipient widths, unchanged block bytes and unknown-key refusal. */
final class NexusRegistryPacketChecks {
    static void run(ServerLevel level, List<String> checks) {
        var base = level.registryAccess();
        var nativeBiomes = base.lookupOrThrow(Registries.BIOME);
        var members = new ArrayList<Holder.Reference<Biome>>();
        members.add(nativeBiomes.getOrThrow(Biomes.PLAINS));
        nativeBiomes.listElements().filter(holder -> !holder.is(Biomes.PLAINS)).limit(8).forEach(members::add);
        require(members.size() == 9, "native biome fixture requires nine native biomes");
        var old = new MappedRegistry<Biome>(Registries.BIOME, Lifecycle.stable());
        var expanded = new MappedRegistry<Biome>(Registries.BIOME, Lifecycle.stable());
        for (var member : members) {
            old.register(member.unwrapKey().orElseThrow(), member.value(), RegistrationInfo.BUILT_IN);
            expanded.register(member.unwrapKey().orElseThrow(), member.value(), RegistrationInfo.BUILT_IN);
        }
        var plainJson = NexusJson.encode(Biome.DIRECT_CODEC, members.getFirst().value(), base);
        for (int i = 9; i < 17; i++) expanded.register(ResourceKey.create(Registries.BIOME, Govnoshevanie2.id("sync_fixture/" + i)),
                NexusJson.decode(Biome.DIRECT_CODEC, plainJson, base), RegistrationInfo.BUILT_IN);
        old.bindAllTagsToEmpty(); old.freeze(); expanded.bindAllTagsToEmpty(); expanded.freeze();
        var previous = access(base, old);
        var current = access(base, expanded);
        var factory = PalettedContainerFactory.create(current);
        var biomes = factory.createForBiomes();
        for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++)
            biomes.set(x, y, z, expanded.getOrThrow(members.get((x + 4 * z + 16 * y) % 9).unwrapKey().orElseThrow()));
        require(biomes.bitsPerEntry() == 5, "source global biome width must be five bits");
        detachedPaletteScopes(biomes, checks);
        var blocks = factory.createForBlockStates();
        blocks.set(0, 0, 0, Blocks.STONE.defaultBlockState());
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        buffer.writeShort(1); buffer.writeShort(0); NexusRegistryPackets.writeDetachedPalette(blocks, buffer);
        int blockEnd = buffer.writerIndex();
        NexusRegistryPackets.writeDetachedPalette(biomes, buffer);
        byte[] source = new byte[buffer.readableBytes()]; buffer.getBytes(0, source); buffer.release();
        byte[] baseline = source.clone();
        NexusBiomeWireSource metadata = new NexusBiomeWireSource() {
            public RegistryAccess nexus$sourceRegistries() { return current; }
            public int nexus$sectionCount() { return 1; }
        };
        byte[] wire = NexusRegistryPackets.biomes(source, metadata, previous, true);
        require(Arrays.equals(source, baseline), "recipient repack mutated shared packet bytes");
        require(Arrays.equals(Arrays.copyOf(source, blockEnd), Arrays.copyOf(wire, blockEnd)), "recipient repack altered block/AntiXray bytes");
        var reader = new FriendlyByteBuf(Unpooled.wrappedBuffer(wire));
        require(reader.readShort() == 1 && reader.readShort() == 0, "native block/fluid counts changed");
        var oldFactory = PalettedContainerFactory.create(previous);
        var decodedBlocks = oldFactory.createForBlockStates(); decodedBlocks.read(reader);
        require(decodedBlocks.get(0, 0, 0).is(Blocks.STONE) && decodedBlocks.get(1, 0, 0).isAir(), "native block values changed");
        var decoded = oldFactory.createForBiomes(); decoded.read(reader);
        require(decoded.bitsPerEntry() == 4 && !reader.isReadable(), "recipient global biome width or section framing mismatch");
        for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++)
            require(decoded.get(x, y, z).unwrapKey().equals(biomes.get(x, y, z).unwrapKey()), "biome key changed after recipient repack");
        reader.release();
        // Simulate a later AntiXray in-place block-storage write: encoding must read the latest bytes.
        source[blockEnd - 1] ^= 1;
        var later = NexusRegistryPackets.biomes(source, metadata, previous, true);
        require(later[blockEnd - 1] == source[blockEnd - 1] && later[blockEnd - 1] != wire[blockEnd - 1], "recipient repack cached pre-obfuscation block bytes");
        checks.add("registry_native_global_biomes_5_to_4_bits_all64_keys_blockbytes_sharedpacket_and_late_antixray_write_preserved");

        biomes.set(0, 0, 0, expanded.getOrThrow(ResourceKey.create(Registries.BIOME, Govnoshevanie2.id("sync_fixture/16"))));
        var unknown = new FriendlyByteBuf(Unpooled.buffer()); NexusRegistryPackets.writeDetachedPalette(biomes, unknown);
        byte[] unknownBytes = new byte[unknown.readableBytes()]; unknown.getBytes(0, unknownBytes); unknown.release();
        try { NexusRegistryPackets.biomes(unknownBytes, metadata, previous, false); throw new AssertionError("unknown biome reached stale recipient"); }
        catch (NexusRegistryPackets.NeedsSync expected) { }
        checks.add("registry_unknown_biome_refused_before_wire_in_biome_only_update");
        var richNbt = new net.minecraft.nbt.CompoundTag();
        richNbt.putInt("govnoshevanie2:sync_fixture/16", 1);
        // The production candidate prefix is used by actual Nexus IDs, including enchantment map keys.
        var actualPrefix = new MappedRegistry<Biome>(Registries.BIOME, Lifecycle.stable());
        actualPrefix.register(Biomes.PLAINS, members.getFirst().value(), RegistrationInfo.BUILT_IN);
        var newId = Govnoshevanie2.id("nexus/sync_fixture/biome/new");
        actualPrefix.register(ResourceKey.create(Registries.BIOME, newId),
                NexusJson.decode(Biome.DIRECT_CODEC, plainJson, base), RegistrationInfo.BUILT_IN);
        actualPrefix.bindAllTagsToEmpty(); actualPrefix.freeze();
        richNbt.putInt(newId.toString(), 1);
        var beforeNbt = richNbt.copy();
        try { NexusRegistryPackets.validateNbt(richNbt, previous, access(base, actualPrefix)); throw new AssertionError("unknown NBT map-key registry reference reached stale recipient"); }
        catch (NexusRegistryPackets.NeedsSync expected) { }
        require(beforeNbt.equals(richNbt), "NBT validation changed source rich item data");
        checks.add("registry_opaque_nbt_new_registry_map_keys_refused_without_source_mutation");
        itemPacketPreflight(base, checks);
    }

    private static void itemPacketPreflight(RegistryAccess base, List<String> checks) {
        var old = base.lookupOrThrow(Registries.ENCHANTMENT);
        var expanded = new MappedRegistry<net.minecraft.world.item.enchantment.Enchantment>(Registries.ENCHANTMENT, Lifecycle.stable());
        for (var entry : old.listElements().toList()) expanded.register(entry.key(), entry.value(), RegistrationInfo.BUILT_IN);
        var key = ResourceKey.create(Registries.ENCHANTMENT, Govnoshevanie2.id("nexus/sync_fixture/enchantment/new"));
        // Native registries reject registering the same value instance under a
        // second key. Decode a distinct real definition for this new holder.
        var prototype = old.listElements().findFirst().orElseThrow().value();
        var definition = NexusJson.encode(net.minecraft.world.item.enchantment.Enchantment.DIRECT_CODEC, prototype, base).getAsJsonObject();
        definition.addProperty("description", "Registry preflight fixture");
        var newHolder = expanded.register(key, NexusJson.decode(net.minecraft.world.item.enchantment.Enchantment.DIRECT_CODEC, definition, base), RegistrationInfo.BUILT_IN);
        expanded.bindAllTagsToEmpty(); expanded.freeze();
        RegistryAccess.Frozen current = new RegistryAccess.Frozen() {
            @Override @SuppressWarnings("unchecked")
            public <E> Optional<Registry<E>> lookup(ResourceKey<? extends Registry<? extends E>> registry) {
                return registry.equals(Registries.ENCHANTMENT) ? Optional.of((Registry<E>) (Object) expanded) : base.lookup(registry);
            }
            @Override public java.util.stream.Stream<RegistryAccess.RegistryEntry<?>> registries() {
                return java.util.stream.Stream.concat(base.registries().filter(entry -> !entry.key().equals(Registries.ENCHANTMENT)),
                        java.util.stream.Stream.of(new RegistryAccess.RegistryEntry<>(Registries.ENCHANTMENT, expanded)));
            }
        };
        var stack = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_HELMET);
        var enchants = new net.minecraft.world.item.enchantment.ItemEnchantments.Mutable(net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY);
        enchants.set(newHolder, 3); stack.set(net.minecraft.core.component.DataComponents.ENCHANTMENTS, enchants.toImmutable());
        var before = stack.copy();
        var bundle = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BUNDLE);
        bundle.set(net.minecraft.core.component.DataComponents.BUNDLE_CONTENTS, new net.minecraft.world.item.component.BundleContents(
                List.of(net.minecraft.world.item.ItemStackTemplate.fromNonEmptyStack(stack))));
        var bundleBefore = bundle.copy();
        var offers = new net.minecraft.world.item.trading.MerchantOffers();
        offers.add(new net.minecraft.world.item.trading.MerchantOffer(new net.minecraft.world.item.trading.ItemCost(net.minecraft.world.item.Items.EMERALD), stack, 10, 3, .1F));
        var particle = new net.minecraft.core.particles.ItemParticleOption(net.minecraft.core.particles.ParticleTypes.ITEM,
                net.minecraft.world.item.ItemStackTemplate.fromNonEmptyStack(stack));
        List<net.minecraft.network.protocol.Packet<?>> packets = List.of(
                new net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket(1, 0, List.of(stack), net.minecraft.world.item.ItemStack.EMPTY),
                new net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket(1, 0, List.of(net.minecraft.world.item.ItemStack.EMPTY), stack),
                new net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket(1, 0, 3, stack),
                new net.minecraft.network.protocol.game.ClientboundSetCursorItemPacket(stack),
                new net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket(3, stack),
                new net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket(55, List.of(com.mojang.datafixers.util.Pair.of(net.minecraft.world.entity.EquipmentSlot.HEAD, stack))),
                new net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket(55, List.of(new net.minecraft.network.syncher.SynchedEntityData.DataValue<>(8,
                        net.minecraft.network.syncher.EntityDataSerializers.ITEM_STACK, stack))),
                new net.minecraft.network.protocol.game.ClientboundMerchantOffersPacket(1, offers, 1, 3, true, true),
                new net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket(particle, false, false, 1, 2, 3, 0, 0, 0, 0, 1),
                new net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket(1, 0, 3, bundle),
                new net.minecraft.network.protocol.game.ClientboundBundlePacket(List.of(new net.minecraft.network.protocol.game.ClientboundSetCursorItemPacket(stack))));
        for (var packet : packets) {
            try { NexusRegistryPackets.forRecipient(packet, base, current); throw new AssertionError("new authoritative item reached stale Polymer codec: " + packet.getClass().getSimpleName()); }
            catch (NexusRegistryPackets.NeedsSync expected) { }
            require(NexusRegistryPackets.forRecipient(packet, current, current) == packet, "current item preflight changed native packet identity");
            require(net.minecraft.world.item.ItemStack.matches(stack, before) && net.minecraft.world.item.ItemStack.matches(bundle, bundleBefore),
                    "item preflight mutated authoritative stack/components");
        }
        checks.add("registry_item_nbt_preflight_inventory_carried_slot_cursor_equipment_metadata_trades_particles_nested_bundle_before_stale_polymer_codec_source_immutable");
    }

    private static void detachedPaletteScopes(net.minecraft.world.level.chunk.PalettedContainer<?> palette, List<String> checks) {
        if (!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("antixray")) return;
        var packetInfo = dev.govnoshevanie2.mixin.AntiXrayArgumentsAccess.nexus$packetInfo();
        var sectionIndex = dev.govnoshevanie2.mixin.AntiXrayArgumentsAccess.nexus$sectionIndex();
        boolean wasPacketBound = packetInfo.isBound(), wasSectionBound = sectionIndex.isBound();
        Object previousPacket = wasPacketBound ? packetInfo.get() : null;
        Integer previousSection = wasSectionBound ? sectionIndex.get() : null;
        var unbound = new FriendlyByteBuf(Unpooled.buffer());
        try { NexusRegistryPackets.writeDetachedPalette(palette, unbound); }
        finally { unbound.release(); }
        Object outerPacket = new Object();
        // A non-ChunkPacketInfo token also proves the inner write cannot access or
        // mutate the real outer packet: native AntiXray would fail its cast.
        ScopedValue.where(packetInfo, outerPacket).where(sectionIndex, 13).run(() -> {
            var nested = new FriendlyByteBuf(Unpooled.buffer());
            try { NexusRegistryPackets.writeDetachedPalette(palette, nested); }
            finally { nested.release(); }
            require(packetInfo.get() == outerPacket && sectionIndex.get() == 13,
                    "detached palette changed outer AntiXray bindings");
            var failed = new FriendlyByteBuf(Unpooled.buffer()); failed.release();
            try {
                NexusRegistryPackets.writeDetachedPalette(palette, failed);
                throw new AssertionError("released-buffer fixture unexpectedly encoded");
            } catch (io.netty.util.IllegalReferenceCountException expected) { }
            require(packetInfo.get() == outerPacket && sectionIndex.get() == 13,
                    "failed detached palette write leaked AntiXray bindings");
        });
        require(packetInfo.isBound() == wasPacketBound && sectionIndex.isBound() == wasSectionBound,
                "detached palette write leaked previously absent AntiXray scope");
        if (wasPacketBound) require(packetInfo.get() == previousPacket, "preexisting packet binding changed");
        if (wasSectionBound) require(Objects.equals(sectionIndex.get(), previousSection), "preexisting section binding changed");
        checks.add("registry_detached_palette_antixray_absent_and_nested_scopes_restore_even_on_exception");
    }
    private static RegistryAccess.Frozen access(RegistryAccess base, Registry<Biome> biomes) {
        return new RegistryAccess.Frozen() {
            @Override @SuppressWarnings("unchecked")
            public <E> Optional<Registry<E>> lookup(ResourceKey<? extends Registry<? extends E>> key) {
                return key.equals(Registries.BIOME) ? Optional.of((Registry<E>) (Object) biomes) : base.lookup(key);
            }
            @Override public java.util.stream.Stream<RegistryAccess.RegistryEntry<?>> registries() {
                return java.util.stream.Stream.concat(base.registries().filter(entry -> !entry.key().equals(Registries.BIOME)),
                        java.util.stream.Stream.of(new RegistryAccess.RegistryEntry<>(Registries.BIOME, biomes)));
            }
        };
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
