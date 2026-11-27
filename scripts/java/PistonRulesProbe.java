package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.PistonType;
import net.minecraft.world.level.Level;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** Short, bounded native piston checks. Include only in the disposable probe mod. */
public final class PistonRulesProbe implements ModInitializer {
    private static final int MIN_FORCE_X = -38;
    private static final int MAX_FORCE_X = -22;
    private static final int FORCE_Z = 30;
    private static final int START_X = -600;
    private static final int PISTON_X = START_X - 1;
    private static final int FIXTURE_Z = 489;
    private static final int MAX_LINE = 257;
    private static final Path RESULT = Path.of("../.tools/piston-rules-result.json");

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> new Session(server).start()));
    }

    private static final class Session {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final List<String> checks = new ArrayList<>();
        private final List<String> failures = new ArrayList<>();
        private final Map<Long, Boolean> previousForce = new LinkedHashMap<>();
        private final Map<BlockPos, BlockState> originalStates = new LinkedHashMap<>();
        private int ticks;
        private boolean done;

        Session(MinecraftServer server) {
            this.server = server;
            this.level = server.overworld();
        }

        void start() {
            for (int x = MIN_FORCE_X; x <= MAX_FORCE_X; x++) {
                ChunkPos chunk = new ChunkPos(x, FORCE_Z);
                boolean forced = level.getForceLoadedChunks().contains(chunk.pack());
                previousForce.put(chunk.pack(), forced);
                if (!forced) level.setChunkForced(x, FORCE_Z, true);
            }
            ServerTickEvents.END_SERVER_TICK.register(this::tick);
            ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
                if (stopping == server && !done) {
                    fail("server stopped before the piston probe completed");
                    finish();
                }
            });
            System.out.println("GV2_PISTON_PROBE waiting for 17 already-forced fixture chunks");
        }

        private void tick(MinecraftServer tickingServer) {
            if (done || tickingServer != server) return;
            if (++ticks > 200) {
                fail("fixture row did not load within 200 ticks");
                finish();
                return;
            }
            if (!fixtureRowLoaded()) return;
            try {
                runLoadedFixture();
            } catch (Throwable error) {
                error.printStackTrace();
                fail(error.getClass().getSimpleName() + ": " + error.getMessage());
            } finally {
                finish();
            }
        }

        private boolean fixtureRowLoaded() {
            for (int x = MIN_FORCE_X; x <= MAX_FORCE_X; x++) {
                if (level.getChunkSource().getChunkNow(x, FORCE_Z) == null) return false;
            }
            return true;
        }

        private void runLoadedFixture() {
            int y = level.getMaxY() - 2;
            BlockPos piston = new BlockPos(PISTON_X, y, FIXTURE_Z);
            BlockPos support = piston.below();
            LinkedHashSet<BlockPos> fixture = new LinkedHashSet<>();
            fixture.add(piston);
            fixture.add(support);
            for (int dx = 0; dx <= MAX_LINE; dx++) fixture.add(new BlockPos(START_X + dx, y, FIXTURE_Z));
            snapshotEmptyLoaded(fixture, "main piston fixture");

            probeNativePushLimits(piston, y);
            probeNativePullLimits(piston, y);
            probeLodestoneMovement(piston, support, y);
            probeStickyLodestoneRetraction(piston, y);
            probeUnloadedBoundary(y);
        }

        private void probeNativePushLimits(BlockPos piston, int y) {
            BlockPos start = new BlockPos(START_X, y, FIXTURE_Z);
            for (int length : new int[] {13, 256, 257}) {
                clearLine(start, length + 1);
                for (int i = 0; i < length; i++) {
                    level.setBlock(start.offset(i, 0, 0), Blocks.STONE.defaultBlockState(), 2);
                }
                PistonStructureResolver resolver = new PistonStructureResolver(level, piston, Direction.EAST, true);
                boolean resolved = resolver.resolve();
                if (length < 257) {
                    require(resolved && resolver.getToPush().size() == length,
                            "native resolver accepts and collects " + length + " pushed blocks");
                } else {
                    require(!resolved, "native resolver rejects 257 blocks above the 256-block limit");
                }
            }
            clearLine(start, MAX_LINE + 1);
        }

        private void probeNativePullLimits(BlockPos piston, int y) {
            BlockPos start = piston.relative(Direction.EAST, 2);
            clearLine(start, MAX_LINE + 1);
            level.setBlock(start, Blocks.STONE.defaultBlockState(), 2);
            PistonStructureResolver ordinary = new PistonStructureResolver(level, piston, Direction.EAST, false);
            require(ordinary.resolve() && ordinary.getToPush().size() == 1,
                    "native sticky-piston pull moves one ordinary stone block");

            for (int length : new int[] {13, 256, 257}) {
                clearLine(start, MAX_LINE + 1);
                for (int i = 0; i < length; i++) {
                    level.setBlock(start.offset(i, 0, 0), Blocks.SLIME_BLOCK.defaultBlockState(), 2);
                }
                PistonStructureResolver resolver = new PistonStructureResolver(level, piston, Direction.EAST, false);
                boolean resolved = resolver.resolve();
                if (length < 257) {
                    require(resolved && resolver.getToPush().size() == length,
                            "native resolver accepts and collects " + length + " sticky-pulled blocks");
                } else {
                    require(!resolved, "native resolver rejects 257 sticky-pulled blocks above the 256-block limit");
                }
            }
            clearLine(start, MAX_LINE + 1);
        }

        private void probeLodestoneMovement(BlockPos piston, BlockPos support, int y) {
            BlockPos source = new BlockPos(START_X, y, FIXTURE_Z);
            BlockPos destination = source.east();
            BlockState pistonState = Blocks.PISTON.defaultBlockState()
                    .setValue(BlockStateProperties.FACING, Direction.EAST);
            level.setBlock(support, Blocks.REDSTONE_BLOCK.defaultBlockState(), 2);
            level.setBlock(piston, pistonState, 2);
            level.setBlock(source, Blocks.LODESTONE.defaultBlockState(), 2);

            boolean triggered = pistonState.triggerEvent(level, piston, 0, Direction.EAST.get3DDataValue());
            var moving = level.getBlockEntity(destination);
            if (moving instanceof PistonMovingBlockEntity entity) entity.finalTick();
            BlockState result = level.getBlockState(destination);
            require(triggered && result.is(Blocks.LODESTONE) && !result.is(Blocks.CRYING_OBSIDIAN),
                    "powered native piston moves lodestone without converting it to crying obsidian");
            clearLine(source, 2);
            level.setBlock(piston, Blocks.AIR.defaultBlockState(), 2);
            level.setBlock(support, Blocks.AIR.defaultBlockState(), 2);
        }

        private void probeStickyLodestoneRetraction(BlockPos piston, int y) {
            BlockPos head = piston.east();
            BlockPos source = head.east();
            BlockState pistonState = Blocks.STICKY_PISTON.defaultBlockState()
                    .setValue(BlockStateProperties.FACING, Direction.EAST)
                    .setValue(BlockStateProperties.EXTENDED, true);
            BlockState headState = Blocks.PISTON_HEAD.defaultBlockState()
                    .setValue(BlockStateProperties.FACING, Direction.EAST)
                    .setValue(BlockStateProperties.PISTON_TYPE, PistonType.STICKY)
                    .setValue(BlockStateProperties.SHORT, false);
            level.setBlock(piston, pistonState, 2);
            level.setBlock(head, headState, 2);
            level.setBlock(source, Blocks.LODESTONE.defaultBlockState(), 2);

            boolean triggered = pistonState.triggerEvent(level, piston, 1, Direction.EAST.get3DDataValue());
            var moving = level.getBlockEntity(head);
            if (moving instanceof PistonMovingBlockEntity entity) entity.finalTick();
            require(triggered && level.getBlockState(head).is(Blocks.LODESTONE)
                            && level.getBlockState(source).isAir(),
                    "sticky-piston retraction pulls lodestone from its source into the head position");
            level.setBlock(head, Blocks.AIR.defaultBlockState(), 2);
            level.setBlock(source, Blocks.AIR.defaultBlockState(), 2);
            level.setBlock(piston, Blocks.AIR.defaultBlockState(), 2);
        }

        private void probeUnloadedBoundary(int y) {
            int x = MIN_FORCE_X;
            int lastLoadedZ = FORCE_Z;
            int maxSearch = FORCE_Z + 64;
            while (lastLoadedZ < maxSearch
                    && level.getChunkSource().getChunkNow(x, lastLoadedZ + 1) != null) lastLoadedZ++;
            int unloadedZ = lastLoadedZ + 1;
            require(level.getChunkSource().getChunkNow(x, lastLoadedZ) != null
                            && level.getChunkSource().getChunkNow(x, unloadedZ) == null,
                    "found an already-loaded chunk edge without loading its neighbor");

            int boundary = unloadedZ * 16;
            BlockPos piston = new BlockPos(START_X, y, boundary - 2);
            BlockPos source = piston.south();
            BlockPos target = source.south();
            snapshotEmptyLoaded(List.of(source), "loaded edge source");
            require(level.getChunkSource().getChunkNow(x, unloadedZ) == null,
                    "unloaded target chunk is absent before resolver check");

            level.setBlock(source, Blocks.STONE.defaultBlockState(), 18);
            require(level.getChunkSource().getChunkNow(x, unloadedZ) == null,
                    "edge fixture setup preserves the unloaded target chunk");
            PistonStructureResolver resolver = new PistonStructureResolver(level, piston, Direction.SOUTH, true);
            boolean resolved = resolver.resolve();
            require(!resolved, "resolver refuses a push whose destination enters an unloaded chunk");
            require(level.getChunkSource().getChunkNow(x, unloadedZ) == null,
                    "resolver did not load the target chunk");
            var extended = Blocks.STICKY_PISTON.defaultBlockState()
                    .setValue(BlockStateProperties.FACING, Direction.SOUTH)
                    .setValue(BlockStateProperties.EXTENDED, true);
            level.setBlock(source, extended, 18);
            boolean retracted = extended.triggerEvent(level, source, 1, Direction.SOUTH.get3DDataValue());
            require(!retracted && level.getChunkSource().getChunkNow(x, unloadedZ) == null,
                    "sticky retraction leaves an unloaded head chunk untouched");
            level.setBlock(source, Blocks.AIR.defaultBlockState(), 18);
        }

        private void snapshotEmptyLoaded(Iterable<BlockPos> positions, String fixtureName) {
            LinkedHashMap<BlockPos, BlockState> snapshot = new LinkedHashMap<>();
            for (BlockPos pos : positions) {
                if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) {
                    throw new IllegalStateException(fixtureName + " includes an unloaded position: " + pos);
                }
                BlockState state = level.getBlockState(pos);
                if (!state.isAir() || level.getBlockEntity(pos) != null) {
                    throw new IllegalStateException(fixtureName + " is occupied at " + pos + " by " + state);
                }
                snapshot.put(pos.immutable(), state);
            }
            originalStates.putAll(snapshot);
        }

        private void clearLine(BlockPos start, int length) {
            for (int i = 0; i < length; i++) {
                BlockPos pos = start.offset(i, 0, 0);
                if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null) {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
                }
            }
        }

        private void require(boolean passed, String name) {
            if (!passed) throw new AssertionError(name);
            checks.add(name);
        }

        private void fail(String message) {
            failures.add(message);
            System.err.println("GV2_PISTON_PROBE_FAIL " + message);
        }

        private void finish() {
            if (done) return;
            done = true;
            try {
                for (var entry : originalStates.entrySet()) {
                    BlockPos pos = entry.getKey();
                    if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null) {
                        level.setBlock(pos, entry.getValue(), 2);
                    }
                }
            } catch (Throwable error) {
                failures.add("cleanup: " + error.getClass().getSimpleName() + ": " + error.getMessage());
            }
            for (int x = MIN_FORCE_X; x <= MAX_FORCE_X; x++) {
                long key = new ChunkPos(x, FORCE_Z).pack();
                Boolean wasForced = previousForce.get(key);
                if (wasForced != null && level.getForceLoadedChunks().contains(key) != wasForced) {
                    level.setChunkForced(x, FORCE_Z, wasForced);
                }
            }
            String status = failures.isEmpty() ? "PASS" : "FAIL";
            JsonObject result = new JsonObject();
            result.addProperty("status", status);
            result.add("checks", new Gson().toJsonTree(checks));
            result.add("failures", new Gson().toJsonTree(failures));
            try {
                Files.writeString(RESULT, result.toString());
            } catch (Exception error) {
                System.err.println("GV2_PISTON_PROBE_RESULT_WRITE_FAILED " + error);
            }
            System.out.println("GV2_PISTON_PROBE " + result);
        }
    }
}
