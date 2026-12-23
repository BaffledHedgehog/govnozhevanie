package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.SharedConstants;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Native event path, saved-data codec and bounded startup topology regressions. */
public final class CopperTopologyProbe implements ModInitializer {
    private static final BlockPos HEART = new BlockPos(280, 300, 280);
    private final List<String> checks = new ArrayList<>();
    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private ServerLevel level;
    private CopperNetworks.Network network;
    private boolean done, placed, forced, pulsed;
    private int age;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> { level = server.overworld(); network = CopperNetworks.get(level); });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || level == null) return;
            try { if (++age > 220) throw new AssertionError("native graph/pulse timeout"); tick(); }
            catch (Throwable failure) { finish(failure); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> { if (!done) finish(new AssertionError("stopped early")); });
    }

    private void tick() {
        if (!placed) {
            codecAndReachability();
            var chunk = ChunkPos.containing(HEART);
            forced = !level.getForceLoadedChunks().contains(chunk.pack());
            level.setChunkForced(chunk.x(), chunk.z(), true);
            level.getChunk(chunk.x(), chunk.z());
            // Actual native setBlock->OreIndexMixin->CopperNetworks.changed, not a
            // direct call to the relevance predicate or a mocked copper graph.
            int before = network.data.nodes.size();
            int installed = network.installedTickets.size();
            for (int x = 0; x < 8; x++) for (int z = 0; z < 8; z++) {
                var pos = HEART.offset(x - 6, 8, z - 6);
                set(pos, Blocks.COPPER_BLOCK.weathering().unaffected().defaultBlockState());
                set(pos, Blocks.COPPER_BLOCK.asList().get(1).defaultBlockState());
                set(pos, Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState());
                require(!network.data.nodes.containsKey(pos.asLong()), "orphan_state_change_not_registered_" + x + "_" + z);
            }
            require(network.data.nodes.size() == before && network.installedTickets.size() == installed,
                    "native_orphan_oxidation_neither_indexes_nor_adds_tickets");
            set(HEART, Content.MECHANISM_HEART.defaultBlockState());
            set(HEART.east(), Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState());
            set(HEART.east(2), Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState());
            set(HEART.east(3), Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState());
            set(HEART.east(3).north(), Blocks.CHEST.defaultBlockState());
            ((ChestBlockEntity) level.getBlockEntity(HEART.east(3).north())).setItem(4, new ItemStack(Items.DIAMOND, 17));
            placed = true;
            return;
        }
        var component = network.members.get(HEART.east(2).asLong());
        if (component == null || component.dirty || component.hearts != 1) return;
        if (!pulsed) {
            require(component.nodes.size() == 4, "native_heart_graph_kept_after_orphan_changes");
            require(CopperNetworks.absorbExplosion(level, HEART.east(2).above(), 2), "native_anchored_network_accepts_energy");
            pulsed = true;
            return;
        }
        if (CopperNetworks.voltage(level, HEART.east(2)) <= 0) return;
        require(true, "native_heart_network_remains_powered");
        require(((ChestBlockEntity) level.getBlockEntity(HEART.east(3).north())).getItem(4).getCount() == 17,
                "container_contents_unchanged");
        var ops = RegistryOps.create(NbtOps.INSTANCE, level.registryAccess());
        var saved = CopperData.CODEC.encodeStart(ops, network.data).getOrThrow();
        var restored = CopperData.CODEC.parse(ops, saved).getOrThrow();
        require(restored.pulses.stream().anyMatch(p -> p.power() == 200), "native_energy_pulse_survives_saved_data_roundtrip");
        var restore = new CopperSavedTopology(restored, pos -> Long.MIN_VALUE, pos -> {});
        for (int steps = 0; !restore.step(2); steps++) if (steps > 200) throw new AssertionError("native saved graph stalled");
        require(restored.nodes.containsKey(HEART.asLong()) && restored.nodes.containsKey(HEART.east(3).asLong()),
                "actual_native_saved_graph_survives_topology_restore");
        finish(null);
    }

    private void codecAndReachability() {
        var ops = RegistryOps.create(NbtOps.INSTANCE, level.registryAccess());
        var orphanRoot = new CompoundTag();
        var orphanNodes = new ListTag();
        var wire = Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState();
        for (int i = 0; i < 8192; i++) orphanNodes.add(CopperData.Node.CODEC.encodeStart(ops,
                new CopperData.Node(new BlockPos(10000 + i, 80, 10000).asLong(), 0, wire)).getOrThrow());
        orphanRoot.put("nodes", orphanNodes);
        var tickets = new ListTag(); tickets.add(LongTag.valueOf(ChunkPos.pack(625, 625))); orphanRoot.put("tickets", tickets);
        var state = new MechanismMiner.State(41, 101, 202, Optional.of(new UUID(3, 7)), Optional.of("ProbeOwner"), 500L, .7F);
        var miners = new ListTag(); miners.add(CopperData.Miner.CODEC.encodeStart(ops, new CopperData.Miner(47, state)).getOrThrow());
        orphanRoot.put("miners", miners);
        var orphan = CopperData.CODEC.parse(ops, orphanRoot).getOrThrow();
        require(orphan.nodes.isEmpty() && orphan.tickets.isEmpty(), "heartless_saved_cache_pruned_before_runtime_map_and_tickets");
        require(orphan.miners.get(47).cursor() == 41 && orphan.miners.get(47).ownerId().equals(new UUID(3, 7)),
                "pruning_preserves_machine_progress_and_owner");
        require(orphanRoot.getListOrEmpty("nodes").size() == 8192, "native_input_nbt_not_mutated");
        streamingRecovery(orphanRoot);

        var mixedRoot = orphanRoot.copy();
        var mixed = mixedRoot.getListOrEmpty("nodes");
        var anchor = new BlockPos(10, 90, 10);
        var firstBeam = anchor.east(2);
        var secondBeam = new BlockPos(90000, 90, 10);
        List<CopperData.Node> keep = List.of(
                new CopperData.Node(anchor.asLong(), CopperNetworks.HEART, Content.MECHANISM_HEART.defaultBlockState()),
                new CopperData.Node(anchor.east().asLong(), 0, wire),
                new CopperData.Node(firstBeam.asLong(), CopperNetworks.RESPONSIVE, Content.LASER_EXCHANGER.defaultBlockState()),
                new CopperData.Node(secondBeam.asLong(), CopperNetworks.RESPONSIVE, Content.LASER_EXCHANGER.defaultBlockState()),
                new CopperData.Node(secondBeam.east().asLong(), 0, wire),
                new CopperData.Node(secondBeam.east(2).asLong(), 0, null));
        for (var node : keep) mixed.add(CopperData.Node.CODEC.encodeStart(ops, node).getOrThrow());
        var nonTouching = new CopperData.Node(anchor.below().asLong(), 0,
                Blocks.CUT_COPPER_SLAB.asList().getFirst().defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE, SlabType.BOTTOM));
        mixed.add(CopperData.Node.CODEC.encodeStart(ops, nonTouching).getOrThrow());
        var data = CopperData.CODEC.parse(ops, mixedRoot).getOrThrow();
        var retained = new ArrayList<Long>();
        var plan = new CopperSavedTopology(data, pos -> pos == firstBeam.asLong() ? secondBeam.asLong()
                : pos == secondBeam.asLong() ? firstBeam.asLong() : Long.MIN_VALUE, retained::add);
        require(data.tickets.isEmpty() && retained.isEmpty(), "unverified_saved_tickets_never_restored");
        int steps = 0;
        while (true) {
            int before = retained.size(); boolean done = plan.step(2);
            require(retained.size() - before <= 2, "restore_work_budget_" + steps);
            if (done) break;
            if (++steps > 20) throw new AssertionError("cached graph did not finish");
        }
        require(steps >= 2 && data.nodes.size() == keep.size(), "bounded_restore_keeps_only_heart_connected_graph");
        for (var node : keep) require(data.nodes.containsKey(node.pos()), "heart_laser_or_legacy_node_preserved_" + node.pos());
        require(!data.nodes.containsKey(nonTouching.pos()), "native_face_contact_prunes_adjacent_disconnected_slab");
        require(data.miners.get(47).cursor() == 41, "mixed_graph_pruning_preserves_device_state");
        var roundtrip = CopperData.CODEC.parse(ops, CopperData.CODEC.encodeStart(ops, data).getOrThrow()).getOrThrow();
        require(roundtrip.nodes.size() == keep.size() && roundtrip.miners.get(47).cursor() == 41,
                "pruned_topology_and_machine_state_roundtrip");
    }

    private void streamingRecovery(CompoundTag orphanRoot) {
        Path temporary = null;
        try {
            var root = new CompoundTag();
            root.putInt("DataVersion", SharedConstants.getCurrentVersion().dataVersion().version());
            var payload = orphanRoot.copy();
            var ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            var terminals = new ListTag();
            terminals.add(CopperData.Terminal.CODEC.encodeStart(ops,
                    new CopperData.Terminal(901, CopperNetworks.CONTAINER, Blocks.BARREL.defaultBlockState())).getOrThrow());
            payload.put("terminals", terminals);
            var pulses = new ListTag();
            pulses.add(CopperData.Pulse.CODEC.encodeStart(ops, new CopperData.Pulse(91, 123456, 137)).getOrThrow());
            payload.put("pulses", pulses);
            var saws = new ListTag();
            var saw = new CompoundTag(); saw.putLong("pos", 903);
            var sawState = new CompoundTag(); sawState.putInt("scan_cursor", 21); sawState.putInt("work_ticks", 57);
            sawState.putLong("seed", 113); saw.put("state", sawState); saws.add(saw); payload.put("saws", saws);
            root.put("data", payload);
            // Incompressible metadata exercises the actual oversized-file class,
            // while remaining bounded and without millions of heap-retained tags.
            byte[] padding = new byte[3 * 1024 * 1024]; new java.util.Random(71).nextBytes(padding);
            root.putByteArray("recovery_fixture_padding", padding);
            temporary = Files.createTempFile("gv2-copper-topology-", ".dat");
            NbtIo.writeCompressed(root, temporary);
            require(Files.size(temporary) > 2L * 1024 * 1024, "native_oversized_saved_file_fixture");
            byte[] originalDigest = java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(temporary));
            var recovered = CopperSavedDataRecovery.readHeartless(temporary, level);
            require(recovered != null && recovered.nodes.isEmpty() && recovered.tickets.isEmpty(),
                    "streaming_native_reader_skips_heartless_topology");
            require(recovered.terminals.get(901).state().is(Blocks.BARREL)
                            && recovered.pulses.stream().anyMatch(p -> p.power() == 137 && p.until() == 123456)
                            && recovered.miners.get(47).cursor() == 41,
                    "streaming_recovery_preserves_terminal_energy_and_miner");
            var recoveredTag = (CompoundTag) CopperData.CODEC.encodeStart(ops, recovered).getOrThrow();
            require(recoveredTag.getListOrEmpty("saws").getCompoundOrEmpty(0).getCompoundOrEmpty("state").getIntOr("scan_cursor", 0) == 21,
                    "streaming_recovery_preserves_saw_progress");
            require(java.util.Arrays.equals(originalDigest, java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(temporary))),
                    "streaming_recovery_does_not_rewrite_original_file");
            var storage = level.getDataStorage();
            try {
                storage.set(CopperData.TYPE, recovered); recovered.setDirty(); storage.saveAndJoin();
                var folder = DimensionType.getStorageFolder(level.dimension(), level.getServer().getWorldPath(LevelResource.ROOT)).resolve("data");
                var nativeFile = Govnoshevanie2.id("copper_networks").withSuffix(".dat").resolveAgainst(folder);
                var persisted = NbtIo.readCompressed(nativeFile, NbtAccounter.unlimitedHeap()).getCompoundOrEmpty("data");
                require(persisted.getListOrEmpty("nodes").isEmpty() && persisted.getListOrEmpty("miners").size() == 1
                                && persisted.getListOrEmpty("saws").size() == 1,
                        "recovered_cache_cleanly_saved_by_native_saved_data_storage");
            } finally { storage.set(CopperData.TYPE, network.data); network.data.setDirty(); }
            // A real heart must veto the streaming projection regardless of its
            // location in the large list; the ordinary native loader owns it.
            payload.getListOrEmpty("nodes").add(CopperData.Node.CODEC.encodeStart(ops,
                    new CopperData.Node(HEART.asLong(), CopperNetworks.HEART, Content.MECHANISM_HEART.defaultBlockState())).getOrThrow());
            NbtIo.writeCompressed(root, temporary);
            require(CopperSavedDataRecovery.readHeartless(temporary, level) == null, "streaming_recovery_never_discards_anchored_saved_graph");
            NbtIo.write(root, temporary);
            require(CopperSavedDataRecovery.readHeartless(temporary, level) == null, "uncompressed_native_heart_still_vetoes_recovery");
            payload.getListOrEmpty("nodes").removeLast();
            NbtIo.write(root, temporary);
            var uncompressed = CopperSavedDataRecovery.readHeartless(temporary, level);
            require(uncompressed != null && uncompressed.nodes.isEmpty() && uncompressed.miners.get(47).cursor() == 41,
                    "uncompressed_legacy_native_saved_data_preserves_machines");
            var actualLegacy = System.getProperty("gv2.copperLegacyFile");
            if (actualLegacy != null) {
                var legacyFile = Path.of(actualLegacy);
                long originalSize = Files.size(legacyFile);
                var actualRecovered = CopperSavedDataRecovery.readHeartless(legacyFile, level);
                require(actualRecovered != null && actualRecovered.nodes.isEmpty() && actualRecovered.tickets.isEmpty(),
                        "actual_4410749_node_legacy_file_streamed_without_materializing_nodes");
                require(actualRecovered.terminals.size() == 575 && Files.size(legacyFile) == originalSize,
                        "actual_legacy_terminal_records_and_original_file_preserved");
            }
        } catch (Exception failure) { throw new RuntimeException("streaming recovery regression", failure); }
        finally { if (temporary != null) try { Files.deleteIfExists(temporary); } catch (java.io.IOException failure) { throw new RuntimeException(failure); } }
    }

    private void set(BlockPos pos, BlockState state) { originals.putIfAbsent(pos, level.getBlockState(pos)); level.setBlock(pos, state, 3); }
    private void require(boolean good, String message) { if (!good) throw new AssertionError(message); checks.add(message); }
    private void finish(Throwable failure) {
        if (done) return; done = true;
        if (failure != null) failure.printStackTrace();
        if (level != null) {
            // Fixture items must not become cleanup drops.
            if (level.getBlockEntity(HEART.east(3).north()) instanceof ChestBlockEntity chest) chest.clearContent();
            for (var entry : originals.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
            if (forced) { var pos = ChunkPos.containing(HEART); level.setChunkForced(pos.x(), pos.z(), false); }
        }
        try { Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), new GsonBuilder().setPrettyPrinting()
                .create().toJson(Map.of("status", failure == null ? "PASS" : "FAIL", "checks", checks,
                        "error", failure == null ? "" : failure.toString()))); }
        catch (Exception problem) { throw new RuntimeException(problem); }
    }
}
