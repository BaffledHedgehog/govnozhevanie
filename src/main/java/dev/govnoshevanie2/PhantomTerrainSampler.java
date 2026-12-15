package dev.govnoshevanie2;

import com.mojang.serialization.JsonOps;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.ServerLevelData;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.logging.Logger;

/**
 * Reads full, decorated chunks in a detached server level with the source dimension's
 * generator and seed. The detached level is never registered with the server or ticked;
 * it has its own chunk cache and bounded, non-persistent chunk tickets.
 */
final class PhantomTerrainSampler {
    private static final int MAX_PENDING_CHUNKS = 64;
    private static final int MAX_CACHED_CHUNKS = 12;
    private static final Logger LOGGER = Logger.getLogger("Govnoshevanie2");
    private static final Map<MinecraftServer, PhantomTerrainSampler> SERVERS = new IdentityHashMap<>();
    private static final Map<ServerLevel, ResourceKey<Level>> ISOLATED_LEVELS = new IdentityHashMap<>();

    static boolean isIsolated(ServerLevel level) {
        synchronized (ISOLATED_LEVELS) { return ISOLATED_LEVELS.containsKey(level); }
    }

    static ResourceKey<Level> sourceDimension(Level level) {
        if(level instanceof SampleLevel sample)return sample.sourceKey;
        if (level instanceof ServerLevel serverLevel) {
            synchronized (ISOLATED_LEVELS) {
                var source = ISOLATED_LEVELS.get(serverLevel);
                if (source != null) return source;
            }
        }
        // The structure state is constructed inside ServerLevel's constructor,
        // before the instance can be registered in ISOLATED_LEVELS.
        var id = level.dimension().identifier();
        if (id.getNamespace().equals(Govnoshevanie2.ID) && id.getPath().startsWith("phantom/")) {
            String original = id.getPath().substring("phantom/".length());
            int slash = original.indexOf('/');
            if (slash > 0) return ResourceKey.create(Registries.DIMENSION,
                    net.minecraft.resources.Identifier.fromNamespaceAndPath(original.substring(0, slash), original.substring(slash + 1)));
        }
        return level.dimension();
    }

    static NexusProfile nexusProfile(ServerLevel level){return level instanceof SampleLevel sample?sample.nexusProfile:null;}

    static void initialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            PhantomTerrainSampler sampler;
            synchronized (SERVERS) { sampler = SERVERS.get(server); }
            if (sampler != null) sampler.tick();
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents.UNLOAD.register((server,level)->{
            PhantomTerrainSampler sampler; synchronized(SERVERS){sampler=SERVERS.get(server);}
            if(sampler!=null)sampler.unloadSource(level.dimension());
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(PhantomTerrainSampler::stop);
    }

    static BlockSample get(ServerLevel source, BlockPos pos) {
        if (!source.getWorldBorder().isWithinBounds(pos)) return null;
        PhantomTerrainSampler sampler;
        synchronized (SERVERS) {
            sampler = SERVERS.get(source.getServer());
            if (sampler == null) {
                try {
                    sampler = new PhantomTerrainSampler(source.getServer());
                    SERVERS.put(source.getServer(), sampler);
                } catch (IOException | RuntimeException e) {
                    LOGGER.severe("Could not create phantom terrain sampler: " + e);
                    return null;
                }
            }
        }
        return sampler.getSample(source, pos);
    }

    private final MinecraftServer server;
    private final Path scratch;
    private final LevelStorageSource storage;
    private final LevelStorageSource.LevelStorageAccess storageAccess;
    private final Map<ResourceKey<Level>, TerrainLevel> levels = new HashMap<>();
    private final Queue<ChunkRef> pending = new ArrayDeque<>();
    private final java.util.Set<ChunkRef> queued = new java.util.HashSet<>();
    private final LinkedHashMap<ChunkRef, LevelChunk> cached = new LinkedHashMap<>(16, .75F, true);
    private Pending active;

    private PhantomTerrainSampler(MinecraftServer server) throws IOException {
        this.server = server;
        Path worldRoot = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        scratch = worldRoot.resolve("gv2_phantom_terrain").normalize();
        if (!scratch.startsWith(worldRoot) || scratch.equals(worldRoot)) throw new IOException("Invalid phantom cache path");
        deleteTree(scratch);
        Files.createDirectories(scratch);
        storage = LevelStorageSource.createDefault(scratch);
        storageAccess = storage.createAccess("terrain");
    }

    private BlockSample getSample(ServerLevel source, BlockPos pos) {
        var sourceChunk = new ChunkPos(pos.getX() >> 4, pos.getZ() >> 4);
        TerrainLevel terrain;
        try {
            terrain = levels.computeIfAbsent(source.dimension(), ignored -> createLevel(source));
        } catch (RuntimeException e) {
            LOGGER.severe("Could not create isolated phantom dimension " + source.dimension().identifier() + ": " + e);
            return null;
        }
        ChunkRef ref = new ChunkRef(terrain, sourceChunk.pack());
        LevelChunk chunk = cached.get(ref);
        if (chunk == null) {
            enqueue(ref);
            return null;
        }
        return new BlockSample(terrain.level, chunk, chunk.getBlockState(pos), chunk.getBlockEntity(pos));
    }

    private TerrainLevel createLevel(ServerLevel source) {
        var ops = RegistryOps.create(JsonOps.INSTANCE, server.registryAccess());
        // The registry's default stem can differ from the live world's preset
        // (notably flat/custom worlds). Clone the generator actually in use.
        var codec = net.minecraft.world.level.chunk.ChunkGenerator.CODEC;
        var encoded = codec.encodeStart(ops, source.getChunkSource().getGenerator()).getOrThrow();
        var independentStem = new LevelStem(source.dimensionTypeRegistration(), codec.parse(ops, encoded).getOrThrow());
        var hiddenDimension = ResourceKey.create(Registries.DIMENSION, Govnoshevanie2.id(
                "phantom/" + source.dimension().identifier().getNamespace() + "/" + source.dimension().identifier().getPath()));
        var level = new SampleLevel(source,storageAccess,isolatedLevelData(source),hiddenDimension,independentStem);
        level.noSave = true;
        synchronized (ISOLATED_LEVELS) { ISOLATED_LEVELS.put(level, source.dimension()); }
        var cache = level.getChunkSource();
        cache.setViewDistance(2);
        cache.setSimulationDistance(2);
        return new TerrainLevel(level, cache);
    }

    /** Runtime dimensions may have independent seeds and clocks; preserve both in their detached clone. */
    private static final class SampleLevel extends ServerLevel {
        private final long sampleSeed;
        private final ResourceKey<Level> sourceKey;
        private final NexusProfile nexusProfile;
        private final net.minecraft.world.clock.ServerClockManager sampleClock;
        SampleLevel(ServerLevel source,LevelStorageSource.LevelStorageAccess storage,ServerLevelData data,ResourceKey<Level> key,LevelStem stem){
            this.sampleSeed=source.getSeed();this.sampleClock=source.clockManager();this.sourceKey=source.dimension();this.nexusProfile=NexusWorlds.profile(source);
            super(source.getServer(),net.minecraft.util.Util.backgroundExecutor(),storage,data,key,stem,source.isDebug(),
                    net.minecraft.world.level.biome.BiomeManager.obfuscateSeed(source.getSeed()),java.util.List.of(),false);
        }
        @Override public long getSeed(){return sampleSeed;}
        @Override public net.minecraft.world.clock.ServerClockManager clockManager(){return sampleClock;}
    }
    private void unloadSource(ResourceKey<Level> source){
        var terrain=levels.remove(source);if(terrain==null)return;
        pending.removeIf(ref->ref.level==terrain);queued.removeIf(ref->ref.level==terrain);
        cached.keySet().removeIf(ref->{if(ref.level!=terrain)return false;terrain.cache.updateChunkForced(ChunkPos.unpack(ref.packedPos),false);return true;});
        if(active!=null&&active.ref.level==terrain){terrain.cache.updateChunkForced(ChunkPos.unpack(active.ref.packedPos),false);active.future.cancel(false);active=null;}
        terrain.cache.deactivateTicketsOnClosing();
        synchronized(ISOLATED_LEVELS){ISOLATED_LEVELS.remove(terrain.level);}
        try{terrain.level.close();}catch(IOException e){LOGGER.warning("Could not close detached terrain level: "+e);}
    }

    private static ServerLevelData isolatedLevelData(ServerLevel source) {
        var original = (net.minecraft.world.level.storage.PrimaryLevelData) source.getServer().getWorldData();
        var special = source.isDebug()
                ? net.minecraft.world.level.storage.PrimaryLevelData.SpecialWorldProperty.DEBUG
                : source.isFlat()
                ? net.minecraft.world.level.storage.PrimaryLevelData.SpecialWorldProperty.FLAT
                : net.minecraft.world.level.storage.PrimaryLevelData.SpecialWorldProperty.NONE;
        return new net.minecraft.world.level.storage.PrimaryLevelData(original.getLevelSettings(), special,
                com.mojang.serialization.Lifecycle.stable());
    }

    private void enqueue(ChunkRef ref) {
        if (cached.containsKey(ref) || queued.contains(ref) || active != null && active.ref.equals(ref)
                || pending.size() + (active == null ? 0 : 1) >= MAX_PENDING_CHUNKS) return;
        queued.add(ref);
        pending.add(ref);
    }

    private void tick() {
        long deadline = System.nanoTime() + 2_000_000L;
        for (var terrain : levels.values()) {
            if (System.nanoTime() >= deadline) break;
            for (int tasks = 0; tasks < 16 && System.nanoTime() < deadline && terrain.cache.pollTask(); tasks++) {}
            if (System.nanoTime() >= deadline) break;
            terrain.cache.tick(() -> System.nanoTime() < deadline, false);
        }
        if (System.nanoTime() >= deadline) return;
        if (active != null && active.future.isDone()) completeActive();
        if (active == null && !pending.isEmpty()) startNext();
    }

    private void startNext() {
        ChunkRef ref = pending.remove();
        queued.remove(ref);
        TerrainLevel terrain = ref.level;
        ChunkPos pos = ChunkPos.unpack(ref.packedPos);
        terrain.cache.updateChunkForced(pos, true);
        CompletableFuture<ChunkResult<net.minecraft.world.level.chunk.ChunkAccess>> future =
                terrain.cache.getChunkFuture(pos.x(), pos.z(), ChunkStatus.FULL, true);
        active = new Pending(ref, future);
    }

    private void completeActive() {
        Pending done = active;
        active = null;
        try {
            var result = done.future.join();
            if (result.isSuccess() && result.orElse(null) instanceof LevelChunk chunk) {
                cached.put(done.ref, chunk);
                while (cached.size() > MAX_CACHED_CHUNKS) {
                    var eldest = cached.entrySet().iterator().next();
                    cached.remove(eldest.getKey());
                    var oldPos = ChunkPos.unpack(eldest.getKey().packedPos);
                    eldest.getKey().level.cache.updateChunkForced(oldPos, false);
                }
            } else {
                done.ref.level.cache.updateChunkForced(ChunkPos.unpack(done.ref.packedPos), false);
            }
        } catch (CompletionException e) {
            done.ref.level.cache.updateChunkForced(ChunkPos.unpack(done.ref.packedPos), false);
            LOGGER.severe("Isolated phantom terrain generation failed: " + e.getCause());
        }
    }

    private static void stop(MinecraftServer server) {
        PhantomTerrainSampler sampler;
        synchronized (SERVERS) { sampler = SERVERS.remove(server); }
        if (sampler != null) sampler.close();
    }

    private void close() {
        for (var entry : cached.entrySet())
            entry.getKey().level.cache.updateChunkForced(ChunkPos.unpack(entry.getKey().packedPos), false);
        cached.clear();
        if (active != null) {
            active.ref.level.cache.updateChunkForced(ChunkPos.unpack(active.ref.packedPos), false);
            active = null;
        }
        for (var terrain : levels.values()) {
            try {
                terrain.cache.deactivateTicketsOnClosing();
                terrain.level.close();
            } catch (IOException e) {
                LOGGER.warning("Could not close phantom terrain dimension: " + e);
            }
            synchronized (ISOLATED_LEVELS) { ISOLATED_LEVELS.remove(terrain.level); }
        }
        levels.clear();
        try {
            storageAccess.close();
        } catch (IOException e) {
            LOGGER.warning("Could not close phantom terrain storage: " + e);
        }
        try {
            deleteTree(scratch);
        } catch (IOException e) {
            LOGGER.warning("Could not remove temporary phantom terrain: " + e);
        }
    }

    private static void deleteTree(Path path) throws IOException {
        if (!Files.exists(path)) return;
        try (var paths = Files.walk(path)) {
            for (Path child : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(child);
        }
    }

    record BlockSample(ServerLevel level, LevelChunk chunk, net.minecraft.world.level.block.state.BlockState state,
                       net.minecraft.world.level.block.entity.BlockEntity blockEntity) {}
    private record TerrainLevel(ServerLevel level, ServerChunkCache cache) {}
    private record ChunkRef(TerrainLevel level, long packedPos) {}
    private record Pending(ChunkRef ref, CompletableFuture<ChunkResult<net.minecraft.world.level.chunk.ChunkAccess>> future) {}
}
