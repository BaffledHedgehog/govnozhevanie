package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;

/** Temporary two-process persistence probe. Include only in the disposable test mod. */
public final class CopperRestartProbe implements ModInitializer {
    private static final BlockPos HEART = new BlockPos(-602, 270, 478);
    private static final List<BlockPos> WIRES = List.of(
            new BlockPos(-602, 270, 479), new BlockPos(-602, 270, 480), new BlockPos(-602, 270, 481));
    private static final BlockPos ROD = new BlockPos(-601, 270, 481);
    private static final List<BlockPos> FIXTURE = List.of(HEART, WIRES.get(0), WIRES.get(1), WIRES.get(2), ROD);
    private static final List<ChunkPos> CHUNKS = List.of(new ChunkPos(-38, 29), new ChunkPos(-38, 30));
    private static final Path MARKER = Path.of("../.tools/copper-restart-stage.json");
    private static final Path RESULT = Path.of("../.tools/copper-restart-result.json");

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> new Session(server).start()));
    }

    private static final class Session {
        final MinecraftServer server;
        final ServerLevel level;
        final List<String> checks = new ArrayList<>();
        final List<String> failures = new ArrayList<>();
        final boolean restartStage;
        final Map<Long, Boolean> previousForce = new LinkedHashMap<>();
        int ticks;
        int poweredWait = -1;
        boolean fixturePlaced;
        boolean done;

        Session(MinecraftServer server) {
            this.server = server;
            this.level = server.overworld();
            this.restartStage = Files.exists(MARKER);
        }

        void start() {
            if (!restartStage) {
                for (ChunkPos pos : CHUNKS) {
                    boolean forced = level.getForceLoadedChunks().contains(pos.pack());
                    previousForce.put(pos.pack(), forced);
                    level.setChunkForced(pos.x(), pos.z(), true);
                }
            }
            ServerTickEvents.END_SERVER_TICK.register(this::tick);
            ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
                if (stopping == server && !done) {
                    fail("server stopped before probe completed");
                    finish(false);
                }
            });
            System.out.println("GV2_COPPER_RESTART_STAGE " + (restartStage ? "RESTORE" : "CREATE"));
        }

        void tick(MinecraftServer tickingServer) {
            if (done || tickingServer != server) return;
            ticks++;
            if (ticks > 240) {
                fail("timed out after " + ticks + " ticks");
                finish(false);
                return;
            }
            try {
                if (!restartStage) createStage();
                else restoreStage();
            } catch (Throwable t) {
                fail(t.getClass().getSimpleName() + ": " + t.getMessage());
                finish(false);
            }
        }

        void createStage() throws Exception {
            var network = CopperNetworks.get(level);
            if (network == null) return;
            if (!loaded(CHUNKS)) return;
            if (!fixturePlaced) {
                for (BlockPos pos : FIXTURE) {
                    if (!level.getBlockState(pos).isAir()) {
                        fail("fixture position was not air: " + pos);
                        restoreForceFlags();
                        finish(false);
                        return;
                    }
                }
                set(HEART, Content.MECHANISM_HEART.defaultBlockState());
                for (BlockPos pos : WIRES) set(pos, Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState());
                set(ROD, Blocks.LIGHTNING_ROD.waxed().unaffected().defaultBlockState().setValue(BlockStateProperties.FACING,
                        net.minecraft.core.Direction.WEST).setValue(BlockStateProperties.POWERED, true));
                level.scheduleTick(ROD, Blocks.LIGHTNING_ROD.waxed().unaffected(), 8);
                fixturePlaced = true;
                checks.add("fixture_placed");
                return;
            }
            var component = network.members.get(WIRES.getLast().asLong());
            if (component == null || component.dirty || component.hearts != 1 || component.nodes.size() != 4) return;
            if (level.getBlockState(ROD).getValue(BlockStateProperties.POWERED)
                    || component.rods != 0 || component.voltage != 0) return;
            if (!network.installedTickets.contains(CHUNKS.get(0).pack())
                    || !network.installedTickets.contains(CHUNKS.get(1).pack())) return;
            checks.add("cross_chunk_graph_and_own_tickets_ready");
            Files.writeString(MARKER, "{\"stage\":\"restore\"}");
            writeResult(true, "READY");
            restoreForceFlags();
            done = true;
            System.out.println("GV2_COPPER_RESTART_READY; stop server cleanly and restart with this probe enabled");
        }

        void restoreStage() throws Exception {
            var network = CopperNetworks.get(level);
            if (network == null || !loaded(CHUNKS)) return;
            if (ticks == 1) {
                if (level.getBlockState(HEART).is(Content.MECHANISM_HEART)
                        && WIRES.stream().allMatch(pos -> level.getBlockState(pos).is(Blocks.COPPER_BLOCK.waxed().unaffected()))) {
                    checks.add("fixture_blocks_survived_restart");
                } else {
                    fail("fixture blocks missing after restart");
                    finish(false);
                    return;
                }
            }
            var component = network.members.get(WIRES.getLast().asLong());
            if (component == null || component.dirty || component.hearts != 1 || component.nodes.size() != 4) return;
            if (!network.installedTickets.contains(CHUNKS.get(0).pack())
                    || !network.installedTickets.contains(CHUNKS.get(1).pack())) return;
            if (poweredWait < 0) {
                if (CopperNetworks.signal(level, WIRES.getLast()) != 0 || CopperNetworks.voltage(level, WIRES.getLast()) != 0) {
                    fail("restored graph accumulated supply without a powered rod");
                    finish(false);
                    return;
                }
                checks.add("restored_graph_zero_supply_and_owns_both_tickets");
                set(ROD, Blocks.LIGHTNING_ROD.waxed().unaffected().defaultBlockState().setValue(BlockStateProperties.FACING,
                        net.minecraft.core.Direction.WEST).setValue(BlockStateProperties.POWERED, true));
                poweredWait = 0;
                return;
            }
            if (++poweredWait < 1) return;
            if (CopperNetworks.voltage(level, WIRES.getLast()) != 1000
                    || CopperNetworks.signal(level, WIRES.getLast()) != 15) {
                fail("powered rod did not produce 1000 fresh power after restart; voltage="
                        + CopperNetworks.voltage(level, WIRES.getLast()));
                finish(false);
                return;
            }
            checks.add("powered_rod_produced_1000_after_restart");
            for (BlockPos pos : FIXTURE) set(pos, Blocks.AIR.defaultBlockState());
            checks.add("fixture_removed");
            finish(true);
        }

        boolean loaded(List<ChunkPos> chunks) {
            for (ChunkPos pos : chunks) if (level.getChunkSource().getChunkNow(pos.x(), pos.z()) == null) return false;
            return true;
        }

        void set(BlockPos pos, BlockState state) { level.setBlock(pos, state, 3); }
        void restoreForceFlags() {
            for (ChunkPos pos : CHUNKS) {
                if (previousForce.getOrDefault(pos.pack(), false)) continue;
                level.setChunkForced(pos.x(), pos.z(), false);
            }
        }
        void fail(String text) { failures.add(text); System.err.println("GV2_COPPER_RESTART_FAILURE " + text); }

        void finish(boolean success) {
            if (done) return;
            done = true;
            if (restartStage) {
                for (BlockPos pos : FIXTURE) set(pos, Blocks.AIR.defaultBlockState());
                try { Files.deleteIfExists(MARKER); }
                catch (Exception e) { fail("could not remove stage marker: " + e.getMessage()); success = false; }
            } else restoreForceFlags();
            try { writeResult(success, success ? "PASS" : "FAIL"); }
            catch (Exception e) { System.err.println("GV2_COPPER_RESTART_RESULT_ERROR " + e); }
            System.out.println("GV2_COPPER_RESTART_RESULT " + (success && failures.isEmpty() ? "PASS" : "FAIL")
                    + " checks=" + checks + " failures=" + failures);
        }

        void writeResult(boolean success, String status) throws Exception {
            String json = "{\"status\":\"" + status + "\",\"checks\":" + strings(checks)
                    + ",\"failures\":" + strings(failures) + "}";
            Files.writeString(RESULT, json);
        }

        String strings(List<String> values) {
            return "[" + String.join(",", values.stream().map(value -> "\"" + value.replace("\\", "\\\\")
                    .replace("\"", "\\\"") + "\"").toList()) + "]";
        }
    }
}
