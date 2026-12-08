package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Two-process native persistence test for linked barrel stock ownership. */
public final class LinkedBarrelPersistenceProbe implements ModInitializer {
    private static final BlockPos A_POS = new BlockPos(3, 280, 12);
    private static final BlockPos B_POS = new BlockPos(7, 280, 12);
    private static final ChunkPos CHUNK = new ChunkPos(0, 0);
    private static final AABB DROPS = new AABB(0, 277, 8, 11, 286, 17);
    private static final Path WORK = Path.of(System.getProperty("gv2.beamWork", ".tools/ronin-check"));
    private static final Path SIDECAR = WORK.resolve("barrel-persistence-fixture.json");
    private final Path report = Path.of(System.getProperty("gv2.edgeReport"));
    private final String phase = System.getProperty("gv2.barrelPhase", "prepare");
    private final List<String> checks = new ArrayList<>();
    private final Set<BlockPos> ownedBlocks = new LinkedHashSet<>();
    private final Set<UUID> foreignDrops = new LinkedHashSet<>();
    private final Map<Long, Boolean> forceState = new LinkedHashMap<>();
    private final Map<BlockPos, BlockState> originalStates = new LinkedHashMap<>();
    private MinecraftServer server;
    private ServerLevel level;
    private LinkedBarrelBlockEntity first;
    private LinkedBarrelBlockEntity second;
    private ItemStack expectedDiamond;
    private ItemStack expectedGold;
    private UUID firstId;
    private UUID secondId;
    private boolean done;
    private int ticks;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            level = s.overworld();
            captureForceState();
            forceChunk(true);
            ServerTickEvents.END_SERVER_TICK.register(ticking -> {
                if (ticking == server && !done) tick();
            });
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> {
            if (s == server && !done) finish(new AssertionError("server stopped before barrel persistence phase finished"), false);
        });
    }

    private void tick() {
        try {
            if (++ticks > 200) throw new AssertionError("barrel persistence fixture timeout in " + phase);
            if (level.getChunkSource().getChunkNow(CHUNK.x(), CHUNK.z()) == null) return;
            if ("prepare".equals(phase)) prepare();
            else if ("check".equals(phase)) check();
            else throw new AssertionError("unknown barrel persistence phase: " + phase);
        } catch (Throwable failure) {
            failure.printStackTrace();
            finish(failure, false);
        }
    }

    private void prepare() throws Exception {
        for (var pos : List.of(A_POS, B_POS)) {
            if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null)
                throw new AssertionError("fixture endpoint is occupied: " + pos);
            originalStates.put(pos, level.getBlockState(pos));
        }
        for (var item : level.getEntitiesOfClass(ItemEntity.class, DROPS)) foreignDrops.add(item.getUUID());

        level.setBlock(A_POS, Content.LINKED_BARREL.defaultBlockState(), 3);
        ownedBlocks.add(A_POS);
        level.setBlock(B_POS, Content.LINKED_BARREL.defaultBlockState(), 3);
        ownedBlocks.add(B_POS);
        first = (LinkedBarrelBlockEntity) level.getBlockEntity(A_POS);
        second = (LinkedBarrelBlockEntity) level.getBlockEntity(B_POS);
        if (first == null || second == null) throw new AssertionError("linked barrel block entity creation failed");

        expectedDiamond = new ItemStack(Items.DIAMOND, 64);
        expectedDiamond.set(DataComponents.CUSTOM_NAME, Component.literal("Restart fixture diamond"));
        expectedDiamond.set(DataComponents.LORE, new ItemLore(List.of(Component.literal("Persistent shared stock"))));
        expectedGold = new ItemStack(Items.GOLD_INGOT, 37);
        var custom = new CompoundTag();
        custom.putString("fixture_marker", "barrel-persistence-v1");
        expectedGold.set(DataComponents.CUSTOM_DATA, CustomData.of(custom));
        first.setItem(0, expectedDiamond.copy());
        second.setItem(0, expectedGold.copy());

        if (!LinkedBarrels.connect(level, first, second)) throw new AssertionError("fixture endpoints did not connect");
        firstId = first.endpoint;
        secondId = second.endpoint;
        var stock = LinkedBarrels.data(level).byEndpoint.get(firstId);
        require(stock != null && stock == LinkedBarrels.data(level).byEndpoint.get(secondId),
                "prepare connects two endpoints to one central stock");
        require(stock.items.get(0).getCount() == 64 && stock.items.get(1).getCount() == 37,
                "prepare stores 64 named diamonds and 37 marked gold ingots");

        var ops = RegistryOps.create(JsonOps.INSTANCE, level.registryAccess());
        var sidecar = new JsonObject();
        sidecar.addProperty("dimension", level.dimension().identifier().toString());
        sidecar.addProperty("first_x", A_POS.getX()); sidecar.addProperty("first_y", A_POS.getY()); sidecar.addProperty("first_z", A_POS.getZ());
        sidecar.addProperty("second_x", B_POS.getX()); sidecar.addProperty("second_y", B_POS.getY()); sidecar.addProperty("second_z", B_POS.getZ());
        sidecar.addProperty("first_id", firstId.toString()); sidecar.addProperty("second_id", secondId.toString());
        sidecar.add("expected_diamond", ItemStack.CODEC.encodeStart(ops, expectedDiamond).getOrThrow());
        sidecar.add("expected_gold", ItemStack.CODEC.encodeStart(ops, expectedGold).getOrThrow());
        Files.createDirectories(WORK);
        Files.writeString(SIDECAR, new GsonBuilder().setPrettyPrinting().create().toJson(sidecar));
        checks.add("fixture_sidecar_written");
        restoreForceState();
        writeReport("PASS", null);
        done = true;
        System.out.println("GV2_LINKED_BARREL_PERSISTENCE_READY; stop cleanly and restart with phase=check");
    }

    private void check() throws Exception {
        var sidecar = JsonParser.parseString(Files.readString(SIDECAR)).getAsJsonObject();
        require(level.dimension().identifier().toString().equals(sidecar.get("dimension").getAsString()),
                "check runs in the fixture's saved dimension");
        var aPos = new BlockPos(sidecar.get("first_x").getAsInt(), sidecar.get("first_y").getAsInt(), sidecar.get("first_z").getAsInt());
        var bPos = new BlockPos(sidecar.get("second_x").getAsInt(), sidecar.get("second_y").getAsInt(), sidecar.get("second_z").getAsInt());
        firstId = UUID.fromString(sidecar.get("first_id").getAsString());
        secondId = UUID.fromString(sidecar.get("second_id").getAsString());
        var ops = RegistryOps.create(JsonOps.INSTANCE, level.registryAccess());
        expectedDiamond = ItemStack.CODEC.parse(ops, sidecar.get("expected_diamond")).getOrThrow();
        expectedGold = ItemStack.CODEC.parse(ops, sidecar.get("expected_gold")).getOrThrow();
        originalStates.put(aPos, Blocks.AIR.defaultBlockState());
        originalStates.put(bPos, Blocks.AIR.defaultBlockState());
        ownedBlocks.add(aPos); ownedBlocks.add(bPos);
        for (var item : level.getEntitiesOfClass(ItemEntity.class, DROPS)) foreignDrops.add(item.getUUID());

        if (!(level.getBlockEntity(aPos) instanceof LinkedBarrelBlockEntity a)
                || !(level.getBlockEntity(bPos) instanceof LinkedBarrelBlockEntity b))
            throw new AssertionError("persisted endpoint block entities missing after restart");
        first = a; second = b;
        require(first.endpoint.equals(firstId) && second.endpoint.equals(secondId), "both endpoint UUIDs survive restart");
        var data = LinkedBarrels.data(level);
        var stock = data.byEndpoint.get(firstId);
        require(stock != null && stock == data.byEndpoint.get(secondId) && stock.positions.size() == 2,
                "restart restores one central inventory shared by both endpoints");
        require(same(stock.items.get(0), expectedDiamond) && same(stock.items.get(1), expectedGold)
                        && same(first.getItem(0), expectedDiamond) && same(second.getItem(1), expectedGold),
                "restart preserves exact counts and item components at both endpoints");
        require(first.getItem(0) == second.getItem(0) && first.getItem(1) == second.getItem(1),
                "both restarted endpoints expose the same live ItemStack objects");
        require(!first.saveWithFullMetadata(level.registryAccess()).contains("Items")
                        && !second.saveWithFullMetadata(level.registryAccess()).contains("Items"),
                "endpoint NBT contains no duplicate shared inventory after restart");

        level.setBlock(aPos, Blocks.AIR.defaultBlockState(), 3);
        require(second.getItem(0).getCount() == 64 && second.getItem(1).getCount() == 37
                        && matchingDrops(expectedDiamond) == 0 && matchingDrops(expectedGold) == 0,
                "breaking one endpoint leaves all contents in the surviving barrel");
        level.setBlock(bPos, Blocks.AIR.defaultBlockState(), 3);
        second.preRemoveSideEffects(bPos, Content.LINKED_BARREL.defaultBlockState());
        require(matchingDrops(expectedDiamond) == 64 && matchingDrops(expectedGold) == 37
                        && !data.byEndpoint.containsKey(firstId) && !data.byEndpoint.containsKey(secondId),
                "breaking the final endpoint drops each item exactly once");
        checks.add("phase_check_complete");
        finish(null, true);
    }

    private static boolean same(ItemStack actual, ItemStack expected) {
        return actual.getCount() == expected.getCount() && ItemStack.isSameItemSameComponents(actual, expected);
    }

    private int matchingDrops(ItemStack expected) {
        return level.getEntitiesOfClass(ItemEntity.class, DROPS).stream()
                .filter(item -> !foreignDrops.contains(item.getUUID())
                        && ItemStack.isSameItemSameComponents(item.getItem(), expected))
                .mapToInt(item -> item.getItem().getCount()).sum();
    }

    private void require(boolean passed, String label) {
        if (!passed) throw new AssertionError(label);
        checks.add(label);
    }

    private void captureForceState() {
        long packed = CHUNK.pack();
        forceState.put(packed, level.getForceLoadedChunks().contains(packed));
    }
    private void forceChunk(boolean forced) { level.setChunkForced(CHUNK.x(), CHUNK.z(), forced); }
    private void restoreForceState() {
        for (var entry : forceState.entrySet()) if (!entry.getValue()) forceChunk(false);
    }

    private void finish(Throwable failure, boolean cleanSidecar) {
        if (done) return;
        done = true;
        try {
            if ("check".equals(phase) || failure != null) {
                for (var pos : ownedBlocks) {
                    var state = originalStates.getOrDefault(pos, Blocks.AIR.defaultBlockState());
                    level.setBlock(pos, state, 3);
                }
                for (var item : level.getEntitiesOfClass(ItemEntity.class, DROPS))
                    if (!foreignDrops.contains(item.getUUID())) item.discard();
            }
            restoreForceState();
            if (cleanSidecar && failure == null) Files.deleteIfExists(SIDECAR);
        } catch (Throwable cleanup) {
            if (failure == null) failure = cleanup;
            cleanup.printStackTrace();
        }
        try { writeReport(failure == null ? "PASS" : "FAIL", failure); }
        catch (Throwable outputFailure) { outputFailure.printStackTrace(); }
    }

    private void writeReport(String status, Throwable failure) throws Exception {
        Files.createDirectories(report.toAbsolutePath().getParent());
        var result = new LinkedHashMap<String, Object>();
        result.put("phase", phase);
        result.put("status", status);
        result.put("checks", checks);
        result.put("error", failure == null ? "" : failure.toString());
        Files.writeString(report, new GsonBuilder().setPrettyPrinting().create().toJson(result));
    }
}
