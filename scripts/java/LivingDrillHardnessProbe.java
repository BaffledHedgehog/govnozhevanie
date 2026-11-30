package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import dev.govnoshevanie2.drillhardness.mixin.DrillHardnessAttachmentAccessors;

/** Native block/patch and production-clock check for living-drill hardness scaling. */
public final class LivingDrillHardnessProbe implements ModInitializer {
    private static final int BASE_X = 30_004, BASE_Y = 200, BASE_Z = 30_004;
    private final Path result = Path.of(System.getProperty("gv2.drillHardnessProbeResult",
            "../.tools/scanner-beam-check/living-drill-hardness/result.json"));
    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final Map<net.minecraft.world.level.ChunkPos, Boolean> forced = new LinkedHashMap<>();
    private final Map<LevelChunk, AttachmentSnapshot> attachmentSnapshots = new LinkedHashMap<>();
    private final List<String> checks = new ArrayList<>();
    private final List<String> failures = new ArrayList<>();
    private MinecraftServer server;
    private ServerLevel level;
    private boolean done;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            this.server = server;
            this.level = server.overworld();
            ServerTickEvents.END_SERVER_TICK.register(this::tick);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (server == this.server && !done) cleanup();
        });
    }

    private void tick(MinecraftServer tickingServer) {
        if (done || tickingServer != server) return;
        try {
            runChecks();
            finish("PASS", null);
        } catch (Throwable failure) {
            failures.add(failure.getClass().getSimpleName() + ": " + failure.getMessage());
            failure.printStackTrace();
            finish("FAIL", failure.toString());
        }
    }

    private void runChecks() {
        List<Block> coal = installPatch(0, Blocks.COAL_ORE, Blocks.COAL_ORE);
        List<Block> deepslateCoal = installPatch(1, Blocks.DEEPSLATE_COAL_ORE, Blocks.DEEPSLATE_COAL_ORE);
        List<Block> quartz = installPatch(2, Blocks.NETHER_QUARTZ_ORE, Blocks.NETHER_QUARTZ_ORE);
        List<Block> debris = installPatch(3, Blocks.ANCIENT_DEBRIS, Blocks.ANCIENT_DEBRIS);
        List<Block> mixed = installPatch(4, Blocks.COAL_ORE, Blocks.DEEPSLATE_COAL_ORE);
        List<Block> changing = installPatch(5, Blocks.COAL_ORE, Blocks.DEEPSLATE_COAL_ORE);

        checkRate("coal", coal, 3_000, 600);
        checkRate("deepslate_coal", deepslateCoal, 4_500, 900);
        checkRate("nether_quartz", quartz, 3_000, 600);
        checkRate("ancient_debris", debris, 30_000, 6_000);
        checkRate("mixed_coal_deepslate", mixed, 3_750, 750);
        checkHardnessChange(changing);
    }

    private List<Block> installPatch(int index, Block first, Block second) {
        int x = BASE_X + index * 8;
        List<Block> composition = new ArrayList<>(8);
        List<BlockPos> positions = positions(x);
        for (int i = 0; i < positions.size(); i++) {
            BlockPos pos = positions.get(i);
            force(pos);
            BlockState original = level.getBlockState(pos);
            require(original.isAir(), "hardness fixture space occupied at " + pos + ": " + original);
            originals.putIfAbsent(pos.immutable(), original);
            BlockState state = (index == 4 || index == 5) && i >= 4 ? second.defaultBlockState() : first.defaultBlockState();
            level.setBlock(pos, state, Block.UPDATE_ALL);
            OreOrigins.markNatural(level, pos);
            composition.add(state.getBlock());
        }
        return composition;
    }

    private void checkRate(String name, List<Block> composition, int expectedHardness, int expectedTicks) {
        List<BlockPos> positions = positions(BASE_X + fixtureIndex(name) * 8);
        OrePatch patch = scan(positions.getFirst(), 8);
        int hardness = patch.averageHardnessMilli();
        require(hardness == expectedHardness,
                name + " patch hardness=" + hardness + ", expected=" + expectedHardness);
        long formulaTicks = DrillWorkRate.ticksForWork(DrillProductionData.WORK_PER_ROLL, 8, hardness);
        require(formulaTicks == expectedTicks, name + " helper ticks=" + formulaTicks + ", expected=" + expectedTicks);

        long now = level.getGameTime() + 10_000L;
        DrillProductionData.Production start = DrillProductionData.update(level, patch.patchKey(), now, 8, hardness);
        DrillProductionData.Production before = DrillProductionData.update(
                level, patch.patchKey(), now + expectedTicks - 1L, 8, hardness);
        require(start != null && before != null && before.due() == 0,
                name + " completed before its expected hardness interval");
        DrillProductionData.Production due = DrillProductionData.update(
                level, patch.patchKey(), now + expectedTicks, 8, hardness);
        require(due != null && due.due() == 1,
                name + " did not complete at " + expectedTicks + " ticks; credit=" + (due == null ? "null" : due.credit()));
        checks.add(name + ": native 8-block OrePatch mean=" + hardness + " milli, one shared roll at "
                + expectedTicks + " simulated world ticks");
    }

    private void checkHardnessChange(List<Block> composition) {
        int x = BASE_X + 5 * 8;
        List<BlockPos> positions = positions(x);
        OrePatch firstScan = scan(positions.getFirst(), 8);
        require(firstScan.averageHardnessMilli() == 3_750, "pre-change mixed patch average is not 3.75");
        long now = level.getGameTime() + 20_000L;
        DrillProductionData.update(level, firstScan.patchKey(), now, 8, firstScan.averageHardnessMilli());
        DrillProductionData.Production accrued = DrillProductionData.update(
                level, firstScan.patchKey(), now + 300, 8, firstScan.averageHardnessMilli());
        require(accrued.credit() == 1_920, "mixed patch did not accrue 300 ticks before hardness change");

        BlockPos changed = positions.getFirst();
        level.setBlock(changed, Blocks.ANCIENT_DEBRIS.defaultBlockState(), Block.UPDATE_ALL);
        OreOrigins.markNatural(level, changed);
        OrePatch secondScan = scan(changed, 8);
        int hardness = secondScan.averageHardnessMilli();
        require(hardness == 7_125, "post-change mean=" + hardness + ", expected=7125");
        DrillProductionData.Production changedProduction = DrillProductionData.update(
                level, secondScan.patchKey(), now + 300, 8, hardness);
        require(changedProduction.credit() == 1_920,
                "hardness refresh reset already accumulated progress: " + changedProduction.credit());
        long remainingTicks = DrillWorkRate.ticksUntilWork(DrillProductionData.WORK_PER_ROLL,
                changedProduction.credit(), changedProduction.remainder(), 8, hardness);
        require(remainingTicks == 855, "post-change remaining work ticks=" + remainingTicks + ", expected=855");
        DrillProductionData.Production before = DrillProductionData.update(
                level, secondScan.patchKey(), now + 300 + remainingTicks - 1, 8, hardness);
        DrillProductionData.Production due = DrillProductionData.update(
                level, secondScan.patchKey(), now + 300 + remainingTicks, 8, hardness);
        require(before.due() == 0 && due.due() == 1, "patch hardness change did not preserve the shared clock boundary");
        checks.add("mixed patch hardness rebuild preserved 1920 work and completed after 855 ticks at new mean");
    }

    private OrePatch scan(BlockPos origin, int expectedSize) {
        OrePatch patch = new OrePatch(level, origin, false);
        OrePatch.Status status = patch.step(256);
        require(status == OrePatch.Status.READY && patch.positions.size() == expectedSize,
                "native OrePatch scan=" + status + ", size=" + patch.positions.size());
        return patch;
    }

    private List<BlockPos> positions(int x) {
        List<BlockPos> result = new ArrayList<>(8);
        for (int dx = 0; dx <= 1; dx++) for (int dy = 0; dy <= 1; dy++) for (int dz = 0; dz <= 1; dz++)
            result.add(new BlockPos(x + dx, BASE_Y + dy, BASE_Z + dz));
        return result;
    }

    private int fixtureIndex(String name) {
        return switch (name) {
            case "coal" -> 0;
            case "deepslate_coal" -> 1;
            case "nether_quartz" -> 2;
            case "ancient_debris" -> 3;
            case "mixed_coal_deepslate" -> 4;
            default -> throw new IllegalArgumentException(name);
        };
    }

    private void force(BlockPos pos) {
        net.minecraft.world.level.ChunkPos chunk = new net.minecraft.world.level.ChunkPos(pos.getX() >> 4, pos.getZ() >> 4);
        forced.computeIfAbsent(chunk, value -> level.getForceLoadedChunks().contains(value.pack()));
        level.setChunkForced(chunk.x(), chunk.z(), true);
        LevelChunk loaded = level.getChunk(chunk.x(), chunk.z());
        attachmentSnapshots.computeIfAbsent(loaded, this::snapshotAttachments);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private AttachmentSnapshot snapshotAttachments(LevelChunk chunk) {
        AttachmentTarget target = (AttachmentTarget)chunk;
        AttachmentType originsType = DrillHardnessAttachmentAccessors.OriginsAttachment.gv2$getAttachment();
        AttachmentType productionType = DrillHardnessAttachmentAccessors.ProductionAttachment.gv2$getAttachment();
        Object origins = target.getAttached(originsType);
        Object production = target.getAttached(productionType);
        LongOpenHashSet placed = null, natural = null;
        long originRevision = 0;
        if (origins != null) {
            var data = (DrillHardnessAttachmentAccessors.OriginsData)origins;
            placed = new LongOpenHashSet(data.gv2$getPlaced());
            natural = new LongOpenHashSet(data.gv2$getNatural());
            originRevision = data.gv2$getRevision();
        }
        java.util.LinkedHashMap<Object, Object> patches = null;
        long machineRevision = 0;
        boolean dirty = false;
        if (production != null) {
            var data = (DrillHardnessAttachmentAccessors.ProductionData)production;
            patches = new java.util.LinkedHashMap<>((Map<Object, Object>)data.gv2$getPatches());
            machineRevision = data.gv2$getMachineRevision();
            dirty = data.gv2$isDirty();
        }
        return new AttachmentSnapshot(origins, placed, natural, originRevision,
                production, patches, machineRevision, dirty);
    }

    private void finish(String status, String error) {
        if (done) return;
        done = true;
        cleanup();
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("status", status);
        output.put("checks", checks);
        output.put("failures", failures);
        if (error != null) output.put("error", error);
        try {
            Files.createDirectories(result.toAbsolutePath().getParent());
            Files.writeString(result, new GsonBuilder().setPrettyPrinting().create().toJson(output));
        } catch (Exception failure) { failure.printStackTrace(); }
        System.out.println("GV2_LIVING_DRILL_HARDNESS " + new GsonBuilder().create().toJson(output));
        if (server != null) server.halt(false);
    }

    private void cleanup() {
        if (level != null) {
            for (var entry : originals.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), Block.UPDATE_ALL);
            originals.clear();
            restoreAttachments();
            forced.forEach((chunk, wasForced) -> level.setChunkForced(chunk.x(), chunk.z(), wasForced));
            forced.clear();
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void restoreAttachments() {
        AttachmentType originsType = DrillHardnessAttachmentAccessors.OriginsAttachment.gv2$getAttachment();
        AttachmentType productionType = DrillHardnessAttachmentAccessors.ProductionAttachment.gv2$getAttachment();
        for (var entry : attachmentSnapshots.entrySet()) {
            LevelChunk chunk = entry.getKey();
            AttachmentSnapshot snapshot = entry.getValue();
            AttachmentTarget target = (AttachmentTarget)chunk;
            if (snapshot.origins() == null) {
                target.removeAttached(originsType);
            } else {
                var data = (DrillHardnessAttachmentAccessors.OriginsData)snapshot.origins();
                data.gv2$getPlaced().clear();
                data.gv2$getPlaced().addAll(snapshot.placed());
                data.gv2$getNatural().clear();
                data.gv2$getNatural().addAll(snapshot.natural());
                data.gv2$setRevision(snapshot.originRevision());
                target.setAttached(originsType, snapshot.origins());
            }
            if (snapshot.production() == null) {
                target.removeAttached(productionType);
            } else {
                var data = (DrillHardnessAttachmentAccessors.ProductionData)snapshot.production();
                var patches = (java.util.LinkedHashMap<Object, Object>)data.gv2$getPatches();
                patches.clear();
                patches.putAll(snapshot.patches());
                data.gv2$setMachineRevision(snapshot.machineRevision());
                data.gv2$setDirty(snapshot.dirty());
                target.setAttached(productionType, snapshot.production());
            }
            chunk.markUnsaved();
        }
        attachmentSnapshots.clear();
    }

    private record AttachmentSnapshot(Object origins, LongOpenHashSet placed, LongOpenHashSet natural,
                                      long originRevision, Object production,
                                      java.util.LinkedHashMap<Object, Object> patches,
                                      long machineRevision, boolean dirty) { }

    private void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
