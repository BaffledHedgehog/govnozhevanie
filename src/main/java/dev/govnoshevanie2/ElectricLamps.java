package dev.govnoshevanie2;

import it.unimi.dsi.fastutil.longs.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.lighting.LevelLightEngine;

import java.util.*;
import java.util.concurrent.*;

/** Extended light is detached from native four-bit storage and never saved into chunk light. */
public final class ElectricLamps {
    private static final Map<ServerLevel, State> WORLDS = new IdentityHashMap<>();
    private static final ConcurrentHashMap<LevelLightEngine, State> ENGINES = new ConcurrentHashMap<>();
    private static final ScopedValue<Boolean> EXPLICIT_UPDATE = ScopedValue.newInstance();
    private static ExecutorService worker;
    private static State busy;
    private static int nextWorld;
    private record Terrain(Map<Long, PalettedContainer<BlockState>> sections, Set<Long> missing, int reads) {}
    private record Computed(LampLightField.Result field, Map<Long, BitSet> changed, Terrain terrain) {}
    private ElectricLamps() {}

    public static void initialize() {
        ServerLifecycleEvents.SERVER_STARTING.register(server -> worker = Executors.newSingleThreadExecutor(task -> {
            var thread = new Thread(task, "gv2-electric-light"); thread.setDaemon(true); thread.setPriority(Thread.MIN_PRIORITY); return thread;
        }));
        ServerLevelEvents.LOAD.register((server, level) -> state(level));
        ServerLevelEvents.UNLOAD.register((server, level) -> {
            var state = WORLDS.remove(level); if (state != null) { state.closed = true; ENGINES.remove(level.getLightEngine()); }
        });
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, generated) -> {
            if (PhantomTerrainSampler.isIsolated(level)) return;
            var state = state(level); state.loaded.add(chunk.getPos().pack());
            if (state.near(chunk.getPos().x(), chunk.getPos().z())) state.dirty = true;
        });
        ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
            var state = WORLDS.get(level); if (state == null) return;
            long key = chunk.getPos().pack(); state.loaded.remove(key);
            // Previously captured palettes remain valid while a chunk is unloaded.
            state.lamps.keySet().removeIf(pos -> chunkKey(pos) == key);
        });
        // Registered after the copper network: this tick's completed reservations are authoritative.
        ServerTickEvents.END_LEVEL_TICK.register(level -> { var state = WORLDS.get(level); if (state != null) state.power(); });
        ServerTickEvents.END_SERVER_TICK.register(server -> tick());
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            for (var state : WORLDS.values()) state.closed = true;
            if (worker != null) worker.shutdownNow();
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> { WORLDS.clear(); ENGINES.clear(); busy = null; worker = null; });
    }
    static State state(ServerLevel level) {
        var state = WORLDS.computeIfAbsent(level, State::new);
        ENGINES.putIfAbsent(level.getLightEngine(), state); return state;
    }
    public static void found(ServerLevel level, BlockPos pos) { state(level).lamps.putIfAbsent(pos.asLong(), Long.MIN_VALUE); }
    static void paid(ServerLevel level, BlockPos pos) { state(level).lamps.put(pos.asLong(), level.getGameTime()); }
    public static void changed(LevelChunk chunk, BlockPos pos, BlockState old, BlockState current) {
        if (old == null || old == current || !(chunk.getLevel() instanceof ServerLevel level)
                || !level.getServer().isSameThread() || PhantomTerrainSampler.isIsolated(level)) return;
        var state = WORLDS.get(level); if (state == null) return;
        if (current.is(Content.ELECTRIC_LAMP)) state.lamps.putIfAbsent(pos.asLong(), Long.MIN_VALUE);
        else if (old.is(Content.ELECTRIC_LAMP)) state.lamps.remove(pos.asLong());
        if (!state.sources.isEmpty() && differentLightProperties(old, current) && state.near(pos)) state.dirty = true;
    }
    private static long chunkKey(long pos) { return ChunkPos.pack(BlockPos.getX(pos) >> 4, BlockPos.getZ(pos) >> 4); }

    /** Read paths use one immutable, volatile publication; native propagation never reads this field. */
    public static int light(LevelLightEngine engine, BlockPos pos) {
        var state = ENGINES.get(engine); if (state == null) return 0;
        var values = state.visible.get(SectionPos.asLong(pos));
        return values == null ? 0 : Math.min(15, values[((pos.getY() & 15) << 8) | ((pos.getZ() & 15) << 4) | (pos.getX() & 15)] & 255);
    }
    static int extended(ServerLevel level, BlockPos pos) {
        var state = WORLDS.get(level); if (state == null) return 0;
        var values = state.visible.get(SectionPos.asLong(pos));
        return values == null ? 0 : values[((pos.getY() & 15) << 8) | ((pos.getZ() & 15) << 4) | (pos.getX() & 15)] & 255;
    }
    public static void mergePacket(LevelLightEngine engine, ChunkPos chunk, BitSet selected, ClientboundLightUpdatePacketData packet) {
        var state = ENGINES.get(engine); if (state == null) return;
        var view = state.visible;
        if (view.isEmpty() && !EXPLICIT_UPDATE.isBound()) return;
        var mask = packet.blockYMask(); var empty = packet.emptyBlockYMask(); var updates = packet.blockUpdates();
        var ordered = new HashMap<Integer, byte[]>(); int ordinal = 0;
        for (int bit = mask.nextSetBit(0); bit >= 0; bit = mask.nextSetBit(bit + 1)) ordered.put(bit, updates.get(ordinal++));
        for (int bit = 0; bit < engine.getLightSectionCount(); bit++) {
            if (selected != null && !selected.get(bit)) continue;
            var values = view.get(SectionPos.asLong(chunk.x(), engine.getMinLightSection() + bit, chunk.z()));
            if (values == null) {
                // Native absent layers also need an explicit clear after our last source was removed.
                if (selected != null && !mask.get(bit)) empty.set(bit);
                continue;
            }
            byte[] nativeLight = ordered.get(bit); byte[] merged = nativeLight == null ? new byte[2048] : nativeLight.clone();
            for (int cell = 0; cell < 2048; cell++) {
                int existing = merged[cell] & 255;
                int low = Math.max(existing & 15, Math.min(15, values[cell * 2] & 255));
                int high = Math.max(existing >>> 4, Math.min(15, values[cell * 2 + 1] & 255));
                merged[cell] = (byte)(low | (high << 4));
            }
            ordered.put(bit, merged); mask.set(bit); empty.clear(bit);
        }
        updates.clear();
        for (int bit = mask.nextSetBit(0); bit >= 0; bit = mask.nextSetBit(bit + 1)) updates.add(ordered.get(bit));
    }
    private static void tick() {
        long deadline = System.nanoTime() + 1_000_000;
        if (busy != null) {
            var state = busy;
            if (state.closed) { if (state.future != null) state.future.cancel(true); busy = null; }
            else if (state.future != null && state.future.isDone()) {
                try {
                    var computed = state.future.get();
                    if (computed != null && state.jobEpoch == state.sourceEpoch) {
                        var result = computed.field(); state.visible = result.levels();
                        state.terrain = computed.terrain().sections(); state.missing = computed.terrain().missing();
                        state.lastDiskReads = computed.terrain().reads(); state.completedJobs++;
                        computed.changed().forEach((key, bits) -> state.notices.computeIfAbsent(key, ignored -> new BitSet()).or(bits));
                        state.lastSolveNanos = result.elapsedNanos(); state.lastVisited = result.visited();
                    }
                } catch (CancellationException ignored) {
                } catch (Exception failure) {
                    System.err.println("Electric lamp lighting failed: " + failure);
                    if (!state.closed) { state.dirty = true; state.retryAfter = state.level.getGameTime() + 100; }
                }
                state.future = null; state.builder = null; busy = null;
            } else if (state.builder != null && state.future == null) state.capture(deadline);
        }
        if (busy == null && worker != null && !worker.isShutdown() && !WORLDS.isEmpty()) {
            var states = new ArrayList<>(WORLDS.values());
            for (int i = 0; i < states.size(); i++) {
                var state = states.get(Math.floorMod(nextWorld++, states.size()));
                if (state.closed || !state.dirty || state.sources.isEmpty() || state.level.getGameTime() < state.retryAfter) continue;
                state.dirty = false; state.jobEpoch = state.sourceEpoch;
                state.builder = new Capture(state); busy = state; break;
            }
        }
        // At most two chunk packets per server tick across all dimensions.
        int remaining = 2;
        for (var state : WORLDS.values()) {
            while (remaining > 0 && !state.notices.isEmpty()) { state.send(state.notices.firstLongKey()); remaining--; }
        }
    }
    static final class State {
        final ServerLevel level;
        final LongOpenHashSet loaded = new LongOpenHashSet();
        final Long2LongOpenHashMap lamps = new Long2LongOpenHashMap();
        final LongOpenHashSet activeSources = new LongOpenHashSet();
        final LongArrayList paidSources = new LongArrayList();
        final Long2ObjectLinkedOpenHashMap<BitSet> notices = new Long2ObjectLinkedOpenHashMap<>();
        List<BlockPos> sources = List.of();
        volatile Map<Long, byte[]> visible = Map.of();
        Map<Long, PalettedContainer<BlockState>> terrain = Map.of();
        Set<Long> missing = Set.of();
        volatile boolean closed;
        volatile long sourceEpoch;
        boolean dirty;
        Capture builder; Future<Computed> future; long jobEpoch;
        long lastSolveNanos, maxSnapshotNanos; int lastVisited, lastDiskReads, completedJobs;
        long retryAfter;
        State(ServerLevel level) { this.level = level; }
        boolean near(BlockPos pos) {
            for (var source : sources) if (Math.abs((long)source.getX() - pos.getX()) + Math.abs((long)source.getY() - pos.getY())
                    + Math.abs((long)source.getZ() - pos.getZ()) <= 201) return true;
            return false;
        }
        boolean near(int cx, int cz) {
            for (var source : sources) if (distance(source.getX(), cx * 16) + distance(source.getZ(), cz * 16) <= 200) return true;
            return false;
        }
        void power() {
            paidSources.clear(); boolean same = true; long now = level.getGameTime();
            var entries = lamps.long2LongEntrySet().iterator();
            while (entries.hasNext()) {
                var entry = entries.next(); var pos = BlockPos.of(entry.getLongKey());
                var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
                if (chunk == null) continue;
                var block = chunk.getBlockState(pos);
                if (!block.is(Content.ELECTRIC_LAMP)) { entries.remove(); continue; }
                boolean paid = entry.getLongValue() == now;
                if (paid) { paidSources.add(entry.getLongKey()); same &= activeSources.contains(entry.getLongKey()); }
                if (block.getValue(BlockStateProperties.POWERED) != paid)
                    level.setBlock(pos, block.setValue(BlockStateProperties.POWERED, paid), 2);
            }
            if (!same || paidSources.size() != activeSources.size()) {
                var lit = new ArrayList<BlockPos>(paidSources.size());
                for (long pos : paidSources) lit.add(BlockPos.of(pos));
                lit.sort(Comparator.comparingLong(BlockPos::asLong));
                activeSources.clear(); activeSources.addAll(paidSources);
                sources = List.copyOf(lit); sourceEpoch++; dirty = !lit.isEmpty(); retryAfter = 0;
                if (lit.isEmpty()) { publish(Map.of()); terrain = Map.of(); missing = Set.of(); }
            }
        }
        void capture(long deadline) {
            if (jobEpoch != sourceEpoch) { builder = null; busy = null; return; }
            long started = System.nanoTime(); int chunks = 0;
            while (builder.cursor < builder.chunks.length && chunks < 8 && System.nanoTime() < deadline) {
                long key = builder.chunks[builder.cursor++]; int cx = ChunkPos.getX(key), cz = ChunkPos.getZ(key);
                if (!near(cx, cz)) continue;
                var chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    // C2ME can publish CHUNK_LOAD before getChunkNow is ready.
                    if (loaded.contains(key)) dirty = true;
                    continue;
                }
                for (int index = 0; index < chunk.getSections().length; index++) {
                    int sy = (chunk.getMinY() >> 4) + index;
                    if (!builder.touches(cx, sy, cz)) continue;
                    builder.sections.put(SectionPos.asLong(cx, sy, cz), chunk.getSections()[index].getStates().copy());
                }
                chunks++;
            }
            maxSnapshotNanos = Math.max(maxSnapshotNanos, System.nanoTime() - started);
            if (builder.cursor == builder.chunks.length) {
                var captured = builder; var previous = visible; int min = level.getMinY(), max = level.getMaxY() - 1;
                int firstLightSection = level.getLightEngine().getMinLightSection(); long expected = jobEpoch;
                var previousTerrain = terrain; var absent = missing; var chunkMap = level.getChunkSource().chunkMap;
                var registries = level.registryAccess();
                future = worker.submit(() -> {
                    var terrain = readTerrain(captured, previousTerrain, absent, chunkMap, registries, min, max,
                            () -> closed || sourceEpoch != expected);
                    if (terrain == null) return null;
                    var snapshot = new LampLightField.Snapshot(terrain.sections(), captured.sources, min, max);
                    var result = LampLightField.solve(snapshot, () -> closed || sourceEpoch != expected);
                    if (result == null) return null;
                    var changes = new LinkedHashMap<Long, BitSet>();
                    for (var entry : previous.entrySet()) if (!Arrays.equals(entry.getValue(), result.levels().get(entry.getKey()))) markChange(changes, entry.getKey(), firstLightSection);
                    for (var entry : result.levels().entrySet()) if (!Arrays.equals(entry.getValue(), previous.get(entry.getKey()))) markChange(changes, entry.getKey(), firstLightSection);
                    return new Computed(result, changes, terrain);
                });
                builder = null;
            }
        }
        void publish(Map<Long, byte[]> next) {
            var previous = visible; visible = next;
            for (var entry : previous.entrySet()) if (!Arrays.equals(entry.getValue(), next.get(entry.getKey()))) notice(entry.getKey());
            for (var entry : next.entrySet()) if (!Arrays.equals(entry.getValue(), previous.get(entry.getKey()))) notice(entry.getKey());
        }
        void notice(long section) {
            int offset = SectionPos.y(section) - level.getLightEngine().getMinLightSection();
            if (offset >= 0 && offset < level.getLightEngine().getLightSectionCount())
                notices.computeIfAbsent(ChunkPos.pack(SectionPos.x(section), SectionPos.z(section)), ignored -> new BitSet()).set(offset);
        }
        void send(long key) {
            var bits = notices.remove(key); int x = ChunkPos.getX(key), z = ChunkPos.getZ(key);
            if (level.getChunkSource().getChunkNow(x, z) == null) return;
            var chunk = new ChunkPos(x, z); var players = PlayerLookup.tracking(level, chunk); if (players.isEmpty()) return;
            var packet = ScopedValue.where(EXPLICIT_UPDATE, true).call(() -> new ClientboundLightUpdatePacket(chunk, level.getLightEngine(), new BitSet(), bits));
            for (var player : players) player.connection.send(packet);
        }
    }
    private static void markChange(Map<Long, BitSet> chunks, long section, int minimumSection) {
        chunks.computeIfAbsent(ChunkPos.pack(SectionPos.x(section), SectionPos.z(section)), ignored -> new BitSet())
                .set(SectionPos.y(section) - minimumSection);
    }
    private static Terrain readTerrain(Capture captured, Map<Long, PalettedContainer<BlockState>> previous,
            Set<Long> previouslyMissing, ChunkMap storage, RegistryAccess registries, int minY, int maxY,
            java.util.function.BooleanSupplier cancelled) throws Exception {
        var sections = new HashMap<Long, PalettedContainer<BlockState>>();
        previous.forEach((key, palette) -> {
            if (captured.touches(SectionPos.x(key), SectionPos.y(key), SectionPos.z(key))) sections.put(key, palette);
        });
        sections.putAll(captured.sections);
        var columns = new LongOpenHashSet();
        for (var source : captured.sources) {
            for (int x = (source.getX() - 200) >> 4; x <= (source.getX() + 200) >> 4; x++)
                for (int z = (source.getZ() - 200) >> 4; z <= (source.getZ() + 200) >> 4; z++)
                    if (distance(source.getX(), x * 16) + distance(source.getZ(), z * 16) <= 200) columns.add(ChunkPos.pack(x, z));
        }
        var missing = new HashSet<Long>(); int reads = 0;
        var air = new PalettedContainer<>(Blocks.AIR.defaultBlockState(), PalettedContainerFactory.create(registries).blockStatesStrategy());
        for (long column : columns) {
            if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) return null;
            int x = ChunkPos.getX(column), z = ChunkPos.getZ(column); boolean complete = true;
            for (int y = minY >> 4; y <= maxY >> 4; y++)
                if (captured.touches(x, y, z) && !sections.containsKey(SectionPos.asLong(x, y, z))) { complete = false; break; }
            if (complete) continue;
            if (previouslyMissing.contains(column)) { missing.add(column); continue; }
            // This is native asynchronous region I/O, not getChunk/requestChunk/loadChunk.
            var saved = storage.read(new ChunkPos(x, z)).get(5, TimeUnit.SECONDS); reads++;
            if (saved.isEmpty() || !"minecraft:full".equals(saved.get().getStringOr("Status", ""))) { missing.add(column); continue; }
            var decoded = ChunkBlockSnapshots.decode(saved.get(), registries);
            if (decoded == null) { missing.add(column); continue; }
            for (int y = minY >> 4; y <= maxY >> 4; y++) if (captured.touches(x, y, z))
                sections.putIfAbsent(SectionPos.asLong(x, y, z), decoded.getOrDefault(y, air));
        }
        return new Terrain(Map.copyOf(sections), Set.copyOf(missing), reads);
    }
    private static final class Capture {
        final List<BlockPos> sources; final long[] chunks;
        final Map<Long, PalettedContainer<BlockState>> sections = new HashMap<>(); int cursor;
        Capture(State state) { sources = state.sources; chunks = state.loaded.toLongArray(); }
        boolean touches(int x, int y, int z) {
            for (var source : sources) if (distance(source.getX(), x * 16) + distance(source.getY(), y * 16)
                    + distance(source.getZ(), z * 16) <= 200) return true;
            return false;
        }
    }
    private static long distance(int coordinate, int minimum) {
        return coordinate < minimum ? (long)minimum - coordinate : Math.max(0L, (long)coordinate - minimum - 15);
    }
    static boolean differentLightProperties(BlockState first, BlockState second) {
        if (first.getLightDampening() != second.getLightDampening()) return true;
        // Emission from other lamps/torches belongs to the native engine, not this field.
        // Equal opacity alone is insufficient for stairs, slabs and other rotating shapes.
        boolean firstEmpty = !first.canOcclude() || !first.useShapeForLightOcclusion();
        boolean secondEmpty = !second.canOcclude() || !second.useShapeForLightOcclusion();
        if (firstEmpty && secondEmpty) return false;
        if (firstEmpty != secondEmpty) return true;
        for (var direction : net.minecraft.core.Direction.values())
            if (first.getFaceOcclusionShape(direction) != second.getFaceOcclusionShape(direction)) return true;
        return false;
    }
}
