package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Temporary native check for cached circular-saw tree work. Compile only into a disposable probe mod. */
public final class CircularSawProbe implements ModInitializer {
    private static final BlockPos SAW = new BlockPos(-600, 100, 485);
    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final List<String> checks = new ArrayList<>();
    private ServerLevel level;
    private Cow inside, outside, above;
    private boolean forcedBefore, initialized, done;
    private boolean harvestingComplete;
    private int ticks, expectedTicks;
    private int paidWorkTicks;
    private CircularSaw.State state;
    private boolean roundTripped;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            level = server.overworld();
            ChunkPos chunk = new ChunkPos(SAW.getX() >> 4, SAW.getZ() >> 4);
            forcedBefore = level.getForceLoadedChunks().contains(chunk.pack());
            if (!forcedBefore) level.setChunkForced(chunk.x(), chunk.z(), true);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (level == null || done) return;
            try { tick(server); } catch (Throwable failure) { finish(server, failure); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (!done && level != null) finish(server, new IllegalStateException("server stopped before probe completed"));
        });
    }

    private void tick(MinecraftServer server) throws Exception {
        if (++ticks > 1200) throw new AssertionError("circular saw fixture timed out");
        if (level.getChunkSource().getChunkNow(SAW.getX() >> 4, SAW.getZ() >> 4) == null) return;
        if (!initialized) { setup(); return; }
        if (harvestingComplete) { verifyIdle(server); return; }

        int demand = state.energy(level, SAW);
        require(demand == 50, "cached tree or living contact requests productive power");
        require(state.work(level, SAW, List.of(), demand), "powered saw performs one incremental tick");
        paidWorkTicks++;
        if (!roundTripped) {
            var encoded = CircularSaw.State.CODEC.encodeStart(JsonOps.INSTANCE, state)
                    .resultOrPartial(message -> { throw new IllegalStateException("saw snapshot encode: " + message); }).orElseThrow();
            state = CircularSaw.State.CODEC.parse(JsonOps.INSTANCE, encoded)
                    .resultOrPartial(message -> { throw new IllegalStateException("saw snapshot decode: " + message); }).orElseThrow();
            roundTripped = true;
            checks.add("codec round trip preserves incremental scan state and owner");
        }
        if (state != null && inside != null && inside.getHealth() < inside.getMaxHealth())
            require(outside.getHealth() == outside.getMaxHealth(), "entity outside circular radius is unharmed");

        boolean replanted = true;
        for (int x = -1; x <= 0; x++) for (int z = 0; z <= 1; z++)
            replanted &= level.getBlockState(logPos(x, 100, z)).is(Blocks.OAK_SAPLING);
        if (!replanted) return;
        harvestingComplete = true;
        require(paidWorkTicks == expectedTicks, "paid chopping ticks equal the sum of per-block tool times");
        require(level.getBlockState(logPos(0, 100, 0)).is(Blocks.OAK_SAPLING), "2x2 trunk bases are replanted");
        require(level.getBlockState(logPos(5, 101, 0)).isAir(), "connected leaf beyond radius four was collected");
        require(level.getBlockState(logPos(6, 101, 0)).is(Blocks.OAK_PLANKS), "planks are excluded from the tree");
        require(level.getBlockState(logPos(2, 100, 2)).is(Blocks.OAK_PLANKS), "unconnected planks inside the radius remain untouched");
        int logs = level.getEntitiesOfClass(ItemEntity.class, new AABB(SAW).inflate(8)).stream()
                .filter(item -> item.getItem().is(Items.OAK_LOG)).mapToInt(item -> item.getItem().getCount()).sum();
        require(logs >= 8, "completed native harvesting produces the eight trunk logs");
        require(inside.getHealth() < inside.getMaxHealth(), "living entity in the circular plane takes damage");
        require(inside.getHealth() <= inside.getMaxHealth() - 3.9F, "living entity receives four points of saw damage");
        require(outside.getHealth() == outside.getMaxHealth(), "living entity outside the radius takes no damage");
        require(above.getHealth() == above.getMaxHealth(), "living entity outside the one-block saw plane takes no damage");
    }

    private void verifyIdle(MinecraftServer server) {
        inside.discard(); outside.discard(); above.discard();
        ItemEntity item = new ItemEntity(level, SAW.getX() + .5, SAW.getY() + .5, SAW.getZ() + .5,
                new ItemStack(Items.OAK_LOG));
        if (!level.addFreshEntity(item)) throw new IllegalStateException("could not add item-only contact fixture");
        int idleDemand = state.energy(level, SAW);
        require(idleDemand == 5, "idle saw requests five energy");
        require(state.work(level, SAW, List.of(), 5), "powered idle tick is accepted");
        require(item.isAlive(), "item entities do not count as living saw contacts");
        require(level.getBlockState(logPos(6, 101, 0)).is(Blocks.OAK_PLANKS), "idle tick does not harvest blocks");
        finish(server, null);
    }

    private void setup() {
        for (int x = -6; x <= 6; x++) for (int y = 99; y <= 103; y++) for (int z = -3; z <= 3; z++) {
            BlockPos pos = logPos(x, y, z);
            originals.put(pos, level.getBlockState(pos));
            if (!level.getBlockState(pos).isAir()) throw new IllegalStateException("fixture occupied: " + pos);
        }
        // Four ground cells and two levels of trunk make a small 2x2 tree.
        for (int x = -1; x <= 0; x++) for (int z = 0; z <= 1; z++) {
            level.setBlock(logPos(x, 99, z), Blocks.DIRT.defaultBlockState(), 3);
            level.setBlock(logPos(x, 100, z), Blocks.OAK_LOG.defaultBlockState(), 3);
            level.setBlock(logPos(x, 101, z), Blocks.OAK_LOG.defaultBlockState(), 3);
            expectedTicks += ticks(Blocks.OAK_LOG.defaultBlockState(), logPos(x, 100, z));
            expectedTicks += ticks(Blocks.OAK_LOG.defaultBlockState(), logPos(x, 101, z));
        }
        // A connected canopy extends beyond the saw's four-block circle.
        BlockState leaf = Blocks.OAK_LEAVES.defaultBlockState()
                .setValue(LeavesBlock.DISTANCE, 1).setValue(LeavesBlock.PERSISTENT, true);
        for (int x = 1; x <= 5; x++) {
            level.setBlock(logPos(x, 101, 0), leaf, 3);
            expectedTicks += ticks(leaf, logPos(x, 101, 0));
        }
        level.setBlock(logPos(6, 101, 0), Blocks.OAK_PLANKS.defaultBlockState(), 3);
        level.setBlock(logPos(2, 100, 2), Blocks.OAK_PLANKS.defaultBlockState(), 3);
        inside = cow(level, SAW.getX() + 4.4, SAW.getY() + .1, SAW.getZ() + .5);
        outside = cow(level, SAW.getX() + 4.6, SAW.getY() + .1, SAW.getZ() + .5);
        above = cow(level, SAW.getX() + .5, SAW.getY() + 1.1, SAW.getZ() + .5);
        state = new CircularSaw.State();
        state.setOwner(new GameProfile(UUID.nameUUIDFromBytes("CircularSawProbe".getBytes()), "CircularSawProbe"));

        require(expectedTicks == 8 * ticks(Blocks.OAK_LOG.defaultBlockState(), logPos(0, 100, 0))
                        + 5 * ticks(Blocks.OAK_LEAVES.defaultBlockState()
                                .setValue(LeavesBlock.DISTANCE, 1).setValue(LeavesBlock.PERSISTENT, true), logPos(1, 101, 0)),
                "total cutting time uses per-block diamond tool speeds");
        initialized = true;
    }

    private Cow cow(ServerLevel world, double x, double y, double z) {
        Cow cow = EntityTypes.COW.create(world, EntitySpawnReason.COMMAND);
        if (cow == null) throw new IllegalStateException("could not create fixture cow");
        cow.setNoAi(true);
        cow.setNoGravity(true);
        cow.setPos(x, y, z);
        cow.setNoAi(true);
        cow.setNoGravity(true);
        if (!world.addFreshEntity(cow)) throw new IllegalStateException("could not add fixture cow");
        return cow;
    }

    private int ticks(BlockState block, BlockPos pos) {
        ItemStack tool = new ItemStack(block.is(net.minecraft.tags.BlockTags.LEAVES) ? Items.DIAMOND_HOE : Items.DIAMOND_AXE);
        return Math.max(1, (int) Math.ceil(block.getDestroySpeed(level, pos) * 30.0 / tool.getDestroySpeed(block)));
    }

    private static BlockPos logPos(int dx, int y, int dz) { return SAW.offset(dx, y - SAW.getY(), dz); }

    private void require(boolean passed, String label) {
        if (!passed) throw new AssertionError(label);
        if (!checks.contains(label)) checks.add(label);
    }

    private void finish(MinecraftServer server, Throwable failure) {
        if (done) return;
        done = true;
        try {
            if (state != null) state.close(level);
            for (var entry : originals.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
            if (inside != null) inside.discard();
            if (outside != null) outside.discard();
            if (above != null) above.discard();
            if (!forcedBefore) level.setChunkForced(SAW.getX() >> 4, SAW.getZ() >> 4, false);
            for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, new AABB(SAW).inflate(8))) item.discard();
            var report = new LinkedHashMap<String, Object>();
            report.put("status", failure == null ? "PASS" : "FAIL");
            report.put("checks", checks);
            report.put("ticks", ticks);
            report.put("paid_work_ticks", paidWorkTicks);
            report.put("expected_cut_ticks", expectedTicks);
            if (failure != null) { report.put("error", failure.toString()); failure.printStackTrace(); }
            Path work = Path.of(java.util.Objects.requireNonNull(System.getProperty("gv2.beamWork"), "missing gv2.beamWork"));
            Files.createDirectories(work);
            Files.writeString(work.resolve("circular-saw.json"), new com.google.gson.Gson().toJson(report));
            System.out.println("GV2_CIRCULAR_SAW " + report.get("status"));
        } catch (Exception outputFailure) { outputFailure.printStackTrace(); }
        if (!Boolean.getBoolean("gv2.sawSuite")) server.halt(false);
    }
}
