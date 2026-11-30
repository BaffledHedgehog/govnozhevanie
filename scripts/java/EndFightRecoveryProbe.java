package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.levelgen.feature.EndSpikeFeature;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.dimension.end.EnderDragonFight;
import dev.govnoshevanie2.mixin.EnderDragonFightAccessor;
import dev.govnoshevanie2.endprobe.mixin.EndFightSetupAccess;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Console-only probe. Run only on a disposable test world with gv2.endRecoveryProbe=true. */
public final class EndFightRecoveryProbe implements ModInitializer {
    private final Path work = Path.of(System.getProperty("gv2.endRecoveryProbeWork", "../.tools/end-fight-recovery-probe"));
    private final Path stageFile = work.resolve("pending.txt");
    private final Path reportFile = work.resolve("result.txt");
    private final List<String> checks = new ArrayList<>();
    private final List<String> failures = new ArrayList<>();
    private final Map<ChunkPos, Boolean> forcedChunks = new LinkedHashMap<>();
    private MinecraftServer server;
    private ServerLevel level;
    private BlockPos spikeCrystal;
    private boolean restartStage;
    private boolean done;
    private boolean protectionChecked;
    private boolean phantomChecked;
    private boolean portalChecked;
    private boolean killOnlyStage;
    private boolean duplicateStage;
    private int spikeChunkWarmupTicks;
    private int spikeChunkLoadedTicks;
    private int spikeCrystalStableTicks;
    private int phantomChunkWarmupTicks;
    private int phantomChunkLoadedTicks;
    private int ticks;
    private int stableTicks;
    private long scheduledAt;

    @Override public void onInitialize() {
        if (!Boolean.getBoolean("gv2.endRecoveryProbe")) return;
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            this.server = server;
            level = server.getLevel(Level.END);
            ServerTickEvents.END_SERVER_TICK.register(this::tick);
            restartStage = Files.exists(stageFile);
            if (level == null) fail("End server level unavailable");
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
            if (stopping == server && !done) fail("server stopped before probe stage completed");
            releaseProbeChunks();
        });
    }

    private void tick(MinecraftServer tickingServer) {
        if (done || tickingServer != server || level == null) return;
        try {
            if (++ticks == 1) {
                Files.createDirectories(work);
                if (restartStage) beginRestartStage();
                else beginInitialStage();
            }
            if (done) return;
            if (!protectionChecked) {
                checkDragonPortalProtection();
                protectionChecked = true;
            }
            if (!phantomChecked) {
                phantomChunkWarmupTicks++;
                if (level.isPositionTickingWithEntitiesLoaded(ChunkPos.ZERO.pack())) phantomChunkLoadedTicks++;
                else phantomChunkLoadedTicks = 0;
                if (phantomChunkWarmupTicks > 100) {
                    throw new IllegalStateException("fight entity chunk did not become ticking with entities loaded after 100 ticks");
                }
                if (phantomChunkWarmupTicks < 40 || phantomChunkLoadedTicks < 5) return;
                checkPhantomExclusion();
                phantomChecked = true;
            }
            if (ticks > 20) checkFightPortal();
            if (restartStage) tickRestartStage();
            else tickInitialStage();
        } catch (Throwable error) {
            fail(error.getClass().getSimpleName() + ": " + error.getMessage());
            try { finish(); } catch (Exception outputFailure) { outputFailure.printStackTrace(); server.halt(false); }
        }
    }

    private void beginInitialStage() throws Exception {
        ensureScannedFightState();
        require(!level.getDragonFight().hasPreviouslyKilledDragon(), "fresh native fight scan does not infer a prior victory");
        var spikes = EndSpikeFeature.getSpikesForLevel(level);
        require(!spikes.isEmpty(), "native End spike list exists");
        EndSpikeFeature.EndSpike spike = spikes.getFirst();
        spikeCrystal = new BlockPos(spike.getCenterX(), spike.getHeight() + 1, spike.getCenterZ());
        forceProbeChunk(spikeCrystal);
        checks.add("spike entity chunk forced; waiting for native entity loading before touching crystals");
    }

    private void beginRestartStage() throws Exception {
        String[] parts = Files.readString(stageFile).trim().split("\\s+");
        require(parts.length == 2, "pending restart marker has position and scheduled time");
        spikeCrystal = BlockPos.of(Long.parseLong(parts[0]));
        scheduledAt = Long.parseLong(parts[1]);
        ensureScannedFightState();
        forceProbeChunk(spikeCrystal);
        checks.add("pending deadline marker loaded after process restart");
    }

    private void ensureScannedFightState() {
        forceProbeChunk(BlockPos.ZERO);
        var fight = level.getDragonFight();
        require(fight != null, "native End fight exists");
        EndFightSetupAccess access = (EndFightSetupAccess) (Object) fight;
        if (access.gv2$needsStateScanning()) {
            if (!restartStage) {
                BlockPos anchor = ((EnderDragonFightAccessor) (Object) fight).gv2$getExitPortalLocation();
                require(anchor == null || !portalRingActive(anchor),
                        "always-active podium waits until native first-fight state scanning completes");
            }
            access.gv2$scanState();
            access.gv2$setNeedsStateScanning(false);
            fight.setDirty();
        }
    }

    private void forceProbeChunk(BlockPos pos) {
        ChunkPos chunk = ChunkPos.containing(pos);
        forcedChunks.computeIfAbsent(chunk,
                value -> level.getForceLoadedChunks().contains(value.pack()));
        level.setChunkForced(chunk.x(), chunk.z(), true);
        level.getChunkAt(pos);
    }

    private void releaseProbeChunks() {
        if (level == null) return;
        forcedChunks.forEach((chunk, wasForced) -> level.setChunkForced(chunk.x(), chunk.z(), wasForced));
        forcedChunks.clear();
    }

    private void tickInitialStage() throws Exception {
        if (scheduledAt == 0L) {
            ChunkPos chunk = ChunkPos.containing(spikeCrystal);
            spikeChunkWarmupTicks++;
            if (level.isPositionTickingWithEntitiesLoaded(chunk.pack())) spikeChunkLoadedTicks++;
            else spikeChunkLoadedTicks = 0;

            if (spikeChunkWarmupTicks > 100) {
                throw new IllegalStateException("spike entity chunk did not become ticking with entities loaded after 100 ticks");
            }
            if (spikeChunkWarmupTicks < 40 || spikeChunkLoadedTicks < 5) return;

            List<EndCrystal> loadedCrystals = crystalsAt(spikeCrystal);
            if (loadedCrystals.isEmpty()) {
                spikeCrystalStableTicks = 0;
                return;
            }
            if (loadedCrystals.size() > 1) {
                for (int i = 1; i < loadedCrystals.size(); i++) loadedCrystals.get(i).discard();
                spikeCrystalStableTicks = 0;
                checks.add("duplicate loaded spike crystals removed by fixture while preserving one native crystal");
                return;
            }

            // Keep the loaded crystal present for several level ticks so any stale persisted
            // recovery entry observes it and retires before this probe schedules a new one.
            if (++spikeCrystalStableTicks < 5) return;
            EndCrystal crystal = loadedCrystals.getFirst();
            require(!crystal.isRemoved(), "native spike crystal remains loaded after entity-chunk warmup");
            checks.add("native spike crystal remained unique for five ticks after entity-chunk warmup");
            destroyByNativeExplosion(crystal);
            scheduledAt = level.getGameTime();
            checks.add("native crystal damage/explosion scheduled its exact spike position");
            return;
        }

        long elapsed = level.getGameTime() - scheduledAt;
        int count = crystalsAt(spikeCrystal).size();
        if (elapsed < 400) {
            if (count != 0) throw new IllegalStateException("spike crystal appeared before 400 game ticks (elapsed=" + elapsed + ")");
            return;
        } else if (stableTicks == 0) {
            require(count == 1, "exactly one spike crystal respawned at/after 400 game ticks (elapsed=" + elapsed + ")");
            stableTicks = 1;
            checks.add("400-game-tick respawn produced exactly one crystal");
        } else if (++stableTicks >= 21) {
            require(count == 1, "respawned crystal remains unique for 20 additional ticks");
            EndCrystal respawned = crystalsAt(spikeCrystal).getFirst();
            destroyByNativeExplosion(respawned);
            scheduledAt = level.getGameTime();
            Files.writeString(stageFile, spikeCrystal.asLong() + " " + scheduledAt + System.lineSeparator());
            checks.add("second pending respawn saved for cross-restart verification");
            System.out.println("[end-fight-recovery-probe] PASS phase 1; stop cleanly, restart this disposable world, then keep probe enabled");
            finish(false);
        }
    }

    private void tickRestartStage() throws Exception {
        if (duplicateStage) {
            require(crystalsAt(spikeCrystal).size() == 1, "native-restored spike crystal remains unique while pending recovery is retired");
            if (++stableTicks >= 2) {
                requireNoPhantomCandidates();
                crystalsAt(spikeCrystal).getFirst().kill(level);
                scheduledAt = level.getGameTime();
                killOnlyStage = true;
                duplicateStage = false;
                checks.add("prepared crystal for /kill-only negative respawn check");
            }
            return;
        }
        if (killOnlyStage) {
            long elapsedAfterKill = level.getGameTime() - scheduledAt;
            int afterKillCount = crystalsAt(spikeCrystal).size();
            if (elapsedAfterKill < 400) {
                if (afterKillCount != 0) throw new IllegalStateException("/kill-only crystal unexpectedly respawned before 400 ticks");
                return;
            }
            require(afterKillCount == 0, "/kill does not schedule an explosion respawn");
            finish();
            return;
        }
        long elapsed = level.getGameTime() - scheduledAt;
        int count = crystalsAt(spikeCrystal).size();
        if (elapsed < 400) {
            if (count != 0) throw new IllegalStateException("persisted crystal appeared before 400 game ticks (elapsed=" + elapsed + ")");
            return;
        }
        require(count == 1, "persisted crystal respawned after restart at its game-time deadline");
        checks.add("persistent SavedData restored one crystal after restart");

        EndCrystal crystal = crystalsAt(spikeCrystal).getFirst();
        destroyByNativeExplosion(crystal);
        scheduledAt = level.getGameTime();
        EndCrystal simulatedNativeRestore = createCrystal(spikeCrystal);
        require(simulatedNativeRestore != null, "simulated native spike restoration entity created");
        require(crystalsAt(spikeCrystal).size() == 1, "native spike restoration occupies the unique target");
        checks.add("duplicate guard sees an already-restored native spike crystal");
        // The helper notices this entity on its next level tick and retires its pending entry.
        duplicateStage = true;
        stableTicks = 0;
    }

    private void checkDragonPortalProtection() {
        EnderDragon dragon = EntityTypes.ENDER_DRAGON.create(level, EntitySpawnReason.TRIGGERED);
        require(dragon != null && !dragon.canUsePortal(true), "Ender Dragon cannot use portal in its native End dimension");
        EnderDragon elsewhere = EntityTypes.ENDER_DRAGON.create(server.overworld(), EntitySpawnReason.TRIGGERED);
        require(elsewhere != null && !elsewhere.canUsePortal(true), "Ender Dragon cannot use a portal from another dimension");
        checks.add("native portal guard rejects dragon portal use in both dimensions");
    }

    private void checkFightPortal() {
        if (portalChecked) return;
        var fight = level.getDragonFight();
        require(fight != null, "native End fight exists");
        BlockPos anchor = ((EnderDragonFightAccessor) (Object) fight).gv2$getExitPortalLocation();
        if (anchor == null) return;
        require(portalRingActive(anchor), "all 20 native End podium portal cells are active");
        portalChecked = true;
        checks.add("End fight keeps all native podium portal cells active");
    }

    private boolean portalRingActive(BlockPos anchor) {
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            if (dx == 0 && dz == 0 || dx * dx + dz * dz > 6) continue;
            BlockPos pos = anchor.offset(dx, 0, dz);
            if (!level.hasChunkAt(pos) || !level.getBlockState(pos).is(net.minecraft.world.level.block.Blocks.END_PORTAL)) return false;
        }
        return true;
    }

    private void checkPhantomExclusion() throws Exception {
        EnderDragon phantom = EntityTypes.ENDER_DRAGON.create(level, EntitySpawnReason.TRIGGERED);
        require(phantom != null, "test phantom entity created");
        TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, server.registryAccess());
        phantom.saveWithoutId(output);
        CompoundTag tag = output.buildResult();
        EndDragonMechanics.preparePhantomSummon(tag);
        phantom.load(TagValueInput.create(ProblemReporter.DISCARDING, server.registryAccess(), tag));
        phantom.setPos(0.5, 128, 0.5);
        phantom.setNoAi(true);
        require(EndDragonMechanics.isPhantom(phantom), "test dragon is marked as a phantom");
        require(level.addFreshEntity(phantom), "test phantom loaded into the native End fight level");
        var fight = level.getDragonFight();
        ((EndFightSetupAccess) (Object) fight).gv2$findOrCreateDragon();
        var selected = level.getEntity(fight.dragonUUID());
        require(selected instanceof EnderDragon dragon && !EndDragonMechanics.isPhantom(dragon),
                "native fight selects or creates a real dragon while a phantom is loaded");
        require(!EndFightRecovery.nonPhantomCandidates(List.of(phantom)).contains(phantom),
                "native fight dragon selection excludes a phantom");
        phantom.discard();
        ((EnderDragon) selected).setNoAi(true);
        checks.add("phantom dragon was excluded from native fight candidates");
    }

    private void requireNoPhantomCandidates() throws Exception {
        checkPhantomExclusion();
    }

    private List<EndCrystal> crystalsAt(BlockPos pos) {
        return level.getEntities(EntityTypeTest.forClass(EndCrystal.class), new AABB(pos).inflate(0.5), crystal -> true);
    }

    private EndCrystal createCrystal(BlockPos pos) {
        EndCrystal crystal = EntityTypes.END_CRYSTAL.create(level, EntitySpawnReason.STRUCTURE);
        if (crystal == null) return null;
        crystal.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        crystal.setShowBottom(true);
        return level.addFreshEntity(crystal) ? crystal : null;
    }

    private void destroyByNativeExplosion(EndCrystal crystal) {
        crystal.hurtServer(level, level.damageSources().generic(), 1.0F);
        require(crystal.isRemoved(), "native End crystal damage removed exploded crystal");
    }

    private void require(boolean condition, String check) {
        if (!condition) throw new IllegalStateException(check);
        checks.add(check);
    }

    private void fail(String reason) {
        failures.add(reason);
        System.err.println("[end-fight-recovery-probe] FAIL: " + reason);
    }

    private void finish() throws Exception { finish(true); }
    private void finish(boolean finalStage) throws Exception {
        done = true;
        releaseProbeChunks();
        Files.createDirectories(work);
        Files.writeString(reportFile, (failures.isEmpty() ? "PASS" : "FAIL") + System.lineSeparator()
                + String.join(System.lineSeparator(), checks) + System.lineSeparator()
                + String.join(System.lineSeparator(), failures));
        System.out.println("[end-fight-recovery-probe] " + (failures.isEmpty() ? "PASS" : "FAIL")
                + " checks=" + checks + " failures=" + failures);
        if (finalStage) Files.deleteIfExists(stageFile);
        server.halt(false);
    }

}
