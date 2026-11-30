package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ClientInformation;
import com.mojang.authlib.GameProfile;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.level.chunk.LevelChunk;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;

/** Disposable, bounded End-world probe. Run only on a temporary test world. */
public final class UnreachableShaleProbe implements ModInitializer {
    private static final int RADIUS = 20;
    private final Map<BlockPos, net.minecraft.world.level.block.state.BlockState> saved = new HashMap<>();
    private final Set<Long> existingOre = new HashSet<>();
    private final List<String> checks = new ArrayList<>();
    private MinecraftServer server;
    private ServerLevel level;
    private BlockPos source;
    private boolean forcedBefore, forced, finished;
    private int age;
    private int warmup = 10;
    private String failure;
    private ServerPlayer actor;
    private int startupTicks;
    private long miningStarted;
    private int readyWait;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            level = s.getLevel(Level.END);
            ServerTickEvents.END_SERVER_TICK.register(this::tick);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> {
            if (!finished) finish("server stopped before probe completed");
        });
    }

    private void tick(MinecraftServer tickingServer) {
        if (finished || tickingServer != server) return;
        if (++startupTicks < 80) return;
        try {
            if (source == null) {
                setup();
                return;
            }
            if (warmup > 0) {
                if (!level.isPositionTickingWithEntitiesLoaded(net.minecraft.world.level.ChunkPos.containing(source).pack())) {
                    require(++readyWait < 200, "fixture chunk never reached native block-tick readiness");
                    return;
                }
                if (--warmup == 0) {
                    level.getBlockTicks().clearArea(new net.minecraft.world.level.levelgen.structure.BoundingBox(source));
                    level.setBlock(source, Content.UNREACHABLE_SHALE.defaultBlockState(), Block.UPDATE_ALL);
                    ((UnreachableShaleBlock) Content.UNREACHABLE_SHALE).attack(
                            Content.UNREACHABLE_SHALE.defaultBlockState(), level, source, actor);
                    miningStarted = level.getGameTime();
                    require(level.getBlockTicks().hasScheduledTick(source, Content.UNREACHABLE_SHALE),
                            "loaded fixture accepted the native delayed tick");
                }
                return;
            }
            if (++age == 2) require(level.getBlockState(source).is(Content.UNREACHABLE_SHALE),
                    "shale teleported before the three tick delay");
            else if (age == 5) checkDelayedTeleport();
            else if (age == 6) checkImmediateBreakAndLootXp();
            else if (age == 7) checkTnt();
            else if (age == 8) checkPistons();
            else if (age >= 10) finish(null);
        } catch (Throwable problem) {
            problem.printStackTrace();
            finish(problem.toString());
        }
    }

    private void setup() {
        checkCentralIslandExclusion();
        int chunkX = Integer.getInteger("gv2.unreachable_probe_chunk_x", 160);
        int chunkZ = Integer.getInteger("gv2.unreachable_probe_chunk_z", 0);
        LevelChunk chunk = null;
        search: for (int offsetX = -8; offsetX <= 8; offsetX++) for (int offsetZ = -8; offsetZ <= 8; offsetZ++) {
            if (Math.abs(offsetX) < 4 && Math.abs(offsetZ) < 4) continue;
            int currentChunkX = chunkX + offsetX, currentChunkZ = chunkZ + offsetZ;
            LevelChunk candidateChunk = level.getChunk(currentChunkX, currentChunkZ);
            int[] heights = SurfaceProfile.capture(candidateChunk);
            int maxSurfaceY = maxSurfaceY(heights);
            if (maxSurfaceY <= level.getMinY()) continue;
            for (int attempt = 0; attempt < OrePlacementPlan.UNREACHABLE_ATTEMPTS; attempt++) {
                OrePlacementPlan.UnreachableAttempt candidatePlan = OrePlacementPlan.forUnreachableChunk(
                        level.getSeed(), currentChunkX, currentChunkZ, attempt, level.getMinY(), maxSurfaceY);
                int localX = candidatePlan.x() & 15, localZ = candidatePlan.z() & 15;
                if (localX < 5 || localX > 10 || localZ < 5 || localZ > 10) continue;
                BlockPos candidate = new BlockPos(candidatePlan.x(), candidatePlan.y(), candidatePlan.z());
                if (!level.getBiome(candidate).is(OreGeneration.UNREACHABLE_BIOMES)
                        || !level.getBlockState(candidate).is(Content.UNREACHABLE_SHALE)
                        || !OreOrigins.isNatural(level, candidate, level.getBlockState(candidate))) continue;
                source = candidate.above(25);
                chunk = candidateChunk;
                break search;
            }
        }
        require(source != null, "probe area needs a naturally generated outer-island shale vein; set gv2.unreachable_probe_chunk_x/z");
        require(!level.isOutsideBuildHeight(source), "test block above the vein exceeds build height");
        long packed = chunk.getPos().pack();
        forcedBefore = level.getForceLoadedChunks().contains(packed);
        if (!forcedBefore) forced = level.setChunkForced(chunk.getPos().x(), chunk.getPos().z(), true);
        actor = ProbeActors.create(level, new GameProfile(java.util.UUID.randomUUID(), "GV2ShaleProbe"));
        actor.updateOptions(new ClientInformation("en_us", 2, net.minecraft.world.entity.player.ChatVisiblity.FULL,
                true, 0, net.minecraft.world.entity.HumanoidArm.RIGHT, false, true,
                net.minecraft.server.level.ParticleStatus.ALL));
        actor.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        actor.getAbilities().invulnerable = true;
        actor.setNoGravity(true);
        actor.setPos(source.getX()+.5, source.getY()+2, source.getZ()-2);
        level.addNewPlayer(actor);
        rememberExistingOre();
        remember(source);
        remember(source.east());
        remember(source.west());
        remember(source.west(2));
        remember(source.east(2));
        rememberExplosionArea();

        // The freshly generated candidate chunk already ran the feature. Leave its natural vein intact.
        checks.add("outer_biome_natural_generation=true");
        ensureEndStoneCandidates();

        age = 0;
    }

    private void checkCentralIslandExclusion() {
        boolean checked = false;
        for (int chunkX = -2; chunkX <= 2 && !checked; chunkX++) for (int chunkZ = -2; chunkZ <= 2 && !checked; chunkZ++) {
            LevelChunk chunk = level.getChunk(chunkX, chunkZ);
            int[] heights = SurfaceProfile.capture(chunk);
            int maxSurfaceY = maxSurfaceY(heights);
            if (maxSurfaceY <= level.getMinY()) continue;
            for (int attempt = 0; attempt < OrePlacementPlan.UNREACHABLE_ATTEMPTS; attempt++) {
                OrePlacementPlan.UnreachableAttempt plan = OrePlacementPlan.forUnreachableChunk(
                        level.getSeed(), chunkX, chunkZ, attempt, level.getMinY(), maxSurfaceY);
                BlockPos start = new BlockPos(plan.x(), plan.y(), plan.z());
                if (level.getBiome(start).is(OreGeneration.UNREACHABLE_BIOMES)
                        || !level.getBlockState(start).is(Blocks.END_STONE)) continue;
                boolean placed = new UnreachableShaleFeature().place(level, level.getChunkSource().getGenerator(),
                        net.minecraft.util.RandomSource.create(0L), new BlockPos(chunkX << 4, level.getMinY(), chunkZ << 4));
                require(!placed, "ore feature generated inside the central End island");
                checked = true;
                break;
            }
        }
        require(checked, "no eligible test coordinate found in bounded central-island sample");
        checks.add("central_island_excluded=true");
    }

    private void checkDelayedTeleport() {
        boolean moved = !level.getBlockState(source).is(Content.UNREACHABLE_SHALE) && findOre(source) != null;
        require(moved, "mining-start teleport did not occur: elapsed=" + (level.getGameTime()-miningStarted)
                + ", queued=" + level.getBlockTicks().hasScheduledTick(source, Content.UNREACHABLE_SHALE)
                + ", blockTicking=" + level.shouldTickBlocksAt(net.minecraft.world.level.ChunkPos.containing(source).pack())
                + ", entitiesTicking=" + level.isPositionTickingWithEntitiesLoaded(net.minecraft.world.level.ChunkPos.containing(source).pack())
                + ", chunkTicking=" + level.getChunkSource().isPositionTicking(net.minecraft.world.level.ChunkPos.containing(source).pack())
                + ", frozen=" + level.tickRateManager().isFrozen()
                + ", source=" + level.getBlockState(source));
        checks.add("three_tick_teleport=true");
        clearTemporaryOre();
        restoreSaved();
        ensureEndStoneCandidates();

        level.setBlock(source, Content.UNREACHABLE_SHALE.defaultBlockState(), Block.UPDATE_ALL);
        ((UnreachableShaleBlock) Content.UNREACHABLE_SHALE).attack(Content.UNREACHABLE_SHALE.defaultBlockState(), level, source, null);
        level.destroyBlock(source, false);
    }

    private void checkImmediateBreakAndLootXp() {
        require(!level.getBlockState(source).is(Content.UNREACHABLE_SHALE), "immediate break lost to scheduled teleport");
        checks.add("immediate_break_wins=true");
        clearTemporaryOre();
        restoreSaved();
        ensureEndStoneCandidates();

        level.setBlock(source, Content.UNREACHABLE_SHALE.defaultBlockState(), Block.UPDATE_ALL);
        var tool = new ItemStack(Items.DIAMOND_PICKAXE);
        var drops = Block.getDrops(level.getBlockState(source), level, source, null, null, tool);
        require(drops.stream().anyMatch(stack -> stack.is(Content.UNREACHABLE_GEM)), "native loot table did not drop unreachable gem");
        int oldOrbs = level.getEntitiesOfClass(ExperienceOrb.class,
                new net.minecraft.world.phys.AABB(source).inflate(4)).size();
        level.getBlockState(source).spawnAfterBreak(level, source, tool, true);
        require(level.getEntitiesOfClass(ExperienceOrb.class,
                new net.minecraft.world.phys.AABB(source).inflate(4)).size() > oldOrbs, "native block break did not emit XP");
        checks.add("native_gem_and_xp=true");
        level.getEntitiesOfClass(ExperienceOrb.class, new net.minecraft.world.phys.AABB(source).inflate(4))
                .forEach(ExperienceOrb::discard);
        level.destroyBlock(source, false);
    }

    private void checkTnt() {
        ensureEndStoneCandidates();
        level.setBlock(source, Content.UNREACHABLE_SHALE.defaultBlockState(), Block.UPDATE_ALL);
        ((UnreachableShaleBlock) Content.UNREACHABLE_SHALE).attack(Content.UNREACHABLE_SHALE.defaultBlockState(), level, source, null);
        level.explode(null, source.getX() + .5, source.getY() + .5, source.getZ() + .5,
                5.0F, Level.ExplosionInteraction.TNT);
        require(!level.getBlockState(source).is(Content.UNREACHABLE_SHALE), "TNT did not remove the ore immediately");
        checks.add("tnt_break_wins=true");
        clearTemporaryOre();
        restoreSaved();
    }

    private void checkPistons() {
        for (boolean extending : new boolean[]{true, false}) {
            clearTemporaryOre();
            restoreSaved();
            ensureEndStoneCandidates();
            level.setBlock(source, Content.UNREACHABLE_SHALE.defaultBlockState(), Block.UPDATE_ALL);
            BlockPos piston = extending ? source.west() : source.west(2);
            if (!extending) {
                remember(source.west());
                level.setBlock(source.west(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
            var resolver = new PistonStructureResolver(level, piston, Direction.EAST, extending);
            require(!resolver.resolve(), (extending ? "push" : "sticky pull") + " resolver should be cancelled");
            require(!level.getBlockState(source).is(Content.UNREACHABLE_SHALE) && findOre(source) != null,
                    (extending ? "push" : "sticky pull") + " attempt did not teleport the shale");
            checks.add(extending ? "piston_push_cancelled=true" : "sticky_piston_pull_cancelled=true");
        }
        clearTemporaryOre();
        restoreSaved();
        ensureEndStoneCandidates();
        remember(source.east());
        level.setBlock(source.east(), Blocks.OBSIDIAN.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(source, Content.UNREACHABLE_SHALE.defaultBlockState(), Block.UPDATE_ALL);
        require(!new PistonStructureResolver(level, source.west(), Direction.EAST, true).resolve()
                && !level.getBlockState(source).is(Content.UNREACHABLE_SHALE), "blocked piston attempt still teleports the ore");
        checks.add("blocked_piston_attempt_teleports=true");
        clearTemporaryOre();
        restoreSaved();
    }

    private BlockPos findOre(BlockPos center) {
        for (int dx = -RADIUS; dx <= RADIUS; dx++) for (int dy = -RADIUS; dy <= RADIUS; dy++)
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                if (dx * dx + dy * dy + dz * dz > RADIUS * RADIUS) continue;
                BlockPos pos = center.offset(dx, dy, dz);
                var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
                if (chunk != null && chunk.getBlockState(pos).is(Content.UNREACHABLE_SHALE)
                        && !existingOre.contains(pos.asLong())) return pos;
            }
        return null;
    }

    private void remember(BlockPos pos) { saved.putIfAbsent(pos.immutable(), level.getBlockState(pos)); }

    private static int maxSurfaceY(int[] heights) {
        int max = Integer.MIN_VALUE;
        for (int height : heights) if (height > max) max = height;
        return max;
    }

    private void rememberExplosionArea() {
        for (int dx = -5; dx <= 5; dx++) for (int dy = -5; dy <= 5; dy++)
            for (int dz = -5; dz <= 5; dz++) remember(source.offset(dx, dy, dz));
    }

    private void ensureEndStoneCandidates() {
        for (BlockPos candidate : List.of(source.east(), source.west(), source.east(2), source.west(2)))
            level.setBlock(candidate, Blocks.END_STONE.defaultBlockState(), Block.UPDATE_ALL);
    }

    private void clearTemporaryOre() {
        for (int dx = -RADIUS; dx <= RADIUS; dx++) for (int dy = -RADIUS; dy <= RADIUS; dy++)
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                if (dx * dx + dy * dy + dz * dz > RADIUS * RADIUS) continue;
                BlockPos pos = source.offset(dx, dy, dz);
                var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
                if (chunk != null && chunk.getBlockState(pos).is(Content.UNREACHABLE_SHALE)
                        && !existingOre.contains(pos.asLong()))
                    level.setBlock(pos, Blocks.END_STONE.defaultBlockState(), Block.UPDATE_ALL);
            }
    }

    private void rememberExistingOre() {
        for (int dx = -RADIUS; dx <= RADIUS; dx++) for (int dy = -RADIUS; dy <= RADIUS; dy++)
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                if (dx * dx + dy * dy + dz * dz > RADIUS * RADIUS) continue;
                BlockPos pos = source.offset(dx, dy, dz);
                var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
                if (chunk != null && chunk.getBlockState(pos).is(Content.UNREACHABLE_SHALE)) existingOre.add(pos.asLong());
            }
    }

    private void restoreSaved() { saved.forEach((pos, state) -> level.setBlock(pos, state, Block.UPDATE_ALL)); }

    private void finish(String problem) {
        if (finished) return;
        finished = true;
        failure = problem;
        try {
            if (source != null) { clearTemporaryOre(); restoreSaved(); }
            if (actor != null) level.removePlayerImmediately(actor, net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
            if (forced && !forcedBefore) level.setChunkForced(source.getX() >> 4, source.getZ() >> 4, false);
        } catch (Throwable cleanupFailure) {
            cleanupFailure.printStackTrace();
            if (failure == null) failure = "cleanup: " + cleanupFailure;
        }
        String result = "{\"status\":\"" + (failure == null ? "PASS" : "FAIL")
                + "\",\"checks\":[\"" + String.join("\",\"", checks) + "\"]"
                + (failure == null ? "" : ",\"error\":\"" + failure.replace('\\', '/').replace('"', '\'')
                        .replace('\n', ' ') + "\"") + "}";
        System.out.println("GV2_UNREACHABLE_SHALE_PROBE " + result);
        try { Files.writeString(Path.of(System.getProperty("gv2.shaleResult", "../unreachable-shale-probe.json")), result, StandardCharsets.UTF_8); }
        catch (Exception writeFailure) { writeFailure.printStackTrace(); }
        server.halt(false);
    }

    private static void require(boolean valid, String message) { if (!valid) throw new AssertionError(message); }
}
