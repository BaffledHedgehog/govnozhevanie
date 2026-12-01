package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.ticks.LevelChunkTicks;

import java.nio.file.Files;
import java.nio.file.Path;

/** Native placement and cold-restart regression for scheduling before chunk tick registration. */
public final class DrillLoadProbe implements ModInitializer {
    private static final BlockPos POS = new BlockPos(32100, 280, 32100);
    private final Path work = Path.of(System.getProperty("gv2.drillLoadWork"));
    private final boolean restart = Boolean.getBoolean("gv2.drillLoadRestart");
    private ServerLevel level;
    private boolean forcedBefore, initialized, done, owned;
    private int age;

    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
    }

    private void tick(MinecraftServer server) {
        if (done) return;
        try {
            if (!initialized) {
                level = server.overworld();
                Files.createDirectories(work);
                forcedBefore = level.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.containing(POS).pack());
                level.setChunkForced(POS.getX() >> 4, POS.getZ() >> 4, true);
                var chunk = level.getChunk(POS);
                if (!restart) {
                    require(level.getBlockState(POS).isAir(), "fixture position is occupied");
                    level.setBlock(POS, Content.LIVING_DRILL.defaultBlockState(), 3);
                    owned = true;
                    BlockPos unloaded = POS.offset(1600, 0, 0);
                    require(!level.hasChunkAt(unloaded), "attachment fixture must be unloaded");
                    new LivingDrillBlockEntity(unloaded, Content.LIVING_DRILL.defaultBlockState()).setLevel(level);
                    require(!level.hasChunkAt(unloaded), "attaching a drill loaded a chunk");
                } else {
                    require(level.getBlockState(POS).is(Content.LIVING_DRILL), "saved drill did not reload");
                    owned = true;
                    require(level.getBlockEntity(POS) instanceof LivingDrillBlockEntity, "saved drill block entity missing");
                    var ticks = (LevelChunkTicks<?>) chunk.getBlockTicks();
                    var next = ticks.getAll().filter(t -> t.type() == Content.LIVING_DRILL && t.pos().equals(POS))
                            .mapToLong(t -> t.triggerTick()).min();
                    require(next.isPresent() && next.getAsLong() <= level.getGameTime() + 1,
                            "cold-loaded drill did not get an immediate wake-up");
                }
                initialized = true;
                return;
            }
            if (++age < 40) return;
            require(level.getBlockTicks().hasScheduledTick(POS, Content.LIVING_DRILL),
                    "drill did not run and schedule its next idle wake-up");
            finish(server, null);
        } catch (Throwable failure) {
            failure.printStackTrace();
            finish(server, failure);
        }
    }

    private void finish(MinecraftServer server, Throwable failure) {
        if (done) return;
        done = true;
        if (level != null) {
            if (owned && (restart || failure != null)) level.setBlock(POS, Blocks.AIR.defaultBlockState(), 3);
            level.setChunkForced(POS.getX() >> 4, POS.getZ() >> 4, forcedBefore);
        }
        try {
            var report = new com.google.gson.JsonObject();
            report.addProperty("status", failure == null ? "PASS" : "FAIL");
            report.addProperty("restart", restart);
            if (failure != null) report.addProperty("error", failure.toString());
            Files.writeString(work.resolve(restart ? "phase2.json" : "phase1.json"), report.toString());
        } catch (Exception outputFailure) { throw new RuntimeException(outputFailure); }
        server.halt(false);
    }

    private static void require(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
