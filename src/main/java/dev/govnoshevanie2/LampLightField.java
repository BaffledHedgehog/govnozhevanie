package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.phys.shapes.Shapes;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/** Detached, worker-safe extended light propagation. */
public final class LampLightField {
    public static final int SOURCE_LEVEL = 200;
    private static final int SECTION_VOLUME = 4096;
    private static final int LEVEL_COUNT = SOURCE_LEVEL + 1;
    private static final int MAX_SECTIONS = 32768;
    private static final Direction[] DIRECTIONS = {
            Direction.DOWN, Direction.UP, Direction.NORTH,
            Direction.SOUTH, Direction.WEST, Direction.EAST
    };

    private LampLightField() {}

    /** Containers must be detached copies; entries include loaded all-air sections. */
    public record Snapshot(Map<Long, PalettedContainer<BlockState>> sections,
                           List<BlockPos> sources, List<BlockPos> sunSources,
                           List<BlockPos> moonSources, int minY, int maxY) {
        public Snapshot(Map<Long, PalettedContainer<BlockState>> sections, List<BlockPos> sources, int minY, int maxY) {
            this(sections, sources, List.of(), List.of(), minY, maxY);
        }
        public Snapshot {
            sections = Map.copyOf(sections);
            sources = List.copyOf(sources);
            sunSources = List.copyOf(sunSources);
            moonSources = List.copyOf(moonSources);
            if (minY > maxY) throw new IllegalArgumentException("minY exceeds maxY");
        }
    }

    /** Each included byte array has 4096 entries; lamp levels may reach 200. */
    public record Result(Map<Long, byte[]> levels, Map<Long, byte[]> skyLevels,
                         Map<Long, byte[]> darkness, long elapsedNanos, int visited) {
        public Result(Map<Long, byte[]> levels, long elapsedNanos, int visited) {
            this(levels, Map.of(), Map.of(), elapsedNanos, visited);
        }
    }

    /**
     * Propagates through captured sections only. Cancellation returns {@code null};
     * callers must discard partial work and leave the currently published field intact.
     */
    public static Result solve(Snapshot snapshot, BooleanSupplier cancelled) {
        long start = System.nanoTime();
        Result lamps = solveField(snapshot, snapshot.sources(), SOURCE_LEVEL, 0, cancelled);
        if (lamps == null) return null;
        Result sun = solveField(snapshot, snapshot.sunSources(), 64, 1, cancelled);
        if (sun == null) return null;
        // Unit falloff yields a 64-block radius; the visible strength scales to 80.
        Result moon = solveField(snapshot, snapshot.moonSources(), 64, 2, cancelled);
        if (moon == null) return null;
        return new Result(lamps.levels(), sun.levels(), scaleMoon(moon.levels()), System.nanoTime() - start,
                lamps.visited() + sun.visited() + moon.visited());
    }

    private static Map<Long, byte[]> scaleMoon(Map<Long, byte[]> source) {
        var result = new HashMap<Long, byte[]>(source.size());
        source.forEach((section, input) -> {
            byte[] output = new byte[input.length];
            for (int i = 0; i < input.length; i++) {
                int raw = Byte.toUnsignedInt(input[i]);
                output[i] = (byte) ((raw * 80 + 63) / 64);
            }
            result.put(section, output);
        });
        return Map.copyOf(result);
    }

    private static Result solveField(Snapshot snapshot, List<BlockPos> sources, int sourceLevel,
                                     int mode, BooleanSupplier cancelled) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(cancelled, "cancelled");
        long start = System.nanoTime();
        int sectionCount = snapshot.sections().size();
        if (sectionCount > MAX_SECTIONS) {
            throw new IllegalArgumentException("lamp light snapshot has too many sections: " + sectionCount);
        }
        if (sectionCount == 0 || sources.isEmpty()) {
            return new Result(Map.of(), System.nanoTime() - start, 0);
        }

        long[] keys = new long[sectionCount];
        PalettedContainer<BlockState>[] containers = containersArray(sectionCount);
        HashMap<Long, Integer> sectionIds = new HashMap<>(sectionCount * 2);
        int sectionIndex = 0;
        for (Map.Entry<Long, PalettedContainer<BlockState>> entry : snapshot.sections().entrySet()) {
            long key = entry.getKey();
            keys[sectionIndex] = key;
            containers[sectionIndex] = entry.getValue();
            sectionIds.put(key, sectionIndex++);
        }

        int[] adjacent = new int[sectionCount * DIRECTIONS.length];
        for (int section = 0; section < sectionCount; section++) {
            int sx = SectionPos.x(keys[section]);
            int sy = SectionPos.y(keys[section]);
            int sz = SectionPos.z(keys[section]);
            for (int d = 0; d < DIRECTIONS.length; d++) {
                Direction direction = DIRECTIONS[d];
                long neighborKey = SectionPos.asLong(sx + direction.getStepX(),
                        sy + direction.getStepY(), sz + direction.getStepZ());
                adjacent[section * DIRECTIONS.length + d] = sectionIds.getOrDefault(neighborKey, -1);
            }
        }

        byte[][] light = new byte[sectionCount][];
        IdentityHashMap<BlockState, IdentityHashMap<BlockState, byte[]>> occlusionCache = new IdentityHashMap<>();
        IntQueue[] buckets = new IntQueue[LEVEL_COUNT];
        int visited = 0;
        for (int i = 0; i < sources.size(); i++) {
            if ((i & 4095) == 0 && isCancelled(cancelled)) return null;
            BlockPos source = sources.get(i);
            if (source.getY() < snapshot.minY() || source.getY() > snapshot.maxY()) continue;
            int section = sectionIds.getOrDefault(SectionPos.asLong(source), -1);
            if (section < 0) continue;
            int local = localIndex(source.getX(), source.getY(), source.getZ());
            if (light[section] == null) light[section] = new byte[SECTION_VOLUME];
            if (Byte.toUnsignedInt(light[section][local]) < sourceLevel) {
                if (light[section][local] == 0) visited++;
                light[section][local] = (byte) sourceLevel;
                if (buckets[sourceLevel] == null) buckets[sourceLevel] = new IntQueue();
                buckets[sourceLevel].add((section << 12) | local);
            }
        }

        long pops = 0;
        for (int level = sourceLevel; level > 0; level--) {
            IntQueue queue = buckets[level];
            if (queue == null) continue;
            while (!queue.isEmpty()) {
                if (((++pops) & 4095L) == 0L && isCancelled(cancelled)) return null;
                int encoded = queue.remove();
                int section = encoded >>> 12;
                int local = encoded & 4095;
                byte[] sourceLevels = light[section];
                if (Byte.toUnsignedInt(sourceLevels[local]) != level) continue;
                if (level <= 1 && mode == 0) continue;
                BlockState sourceState = stateAt(containers[section], local);
                int x = local & 15;
                int z = (local >>> 4) & 15;
                int y = (local >>> 8) & 15;
                for (int d = 0; d < DIRECTIONS.length; d++) {
                    Direction direction = DIRECTIONS[d];
                    int cost;
                    if (mode == 0) {
                        cost = 1;
                    } else if (direction == Direction.DOWN) {
                        cost = 0;
                    } else {
                        cost = 1;
                    }
                    int nextLocal;
                    int nextSection = section;
                    switch (d) {
                        case 0 -> { if (y == 0) { nextSection = adjacent[section * 6]; nextLocal = local + 15 * 256; } else nextLocal = local - 256; }
                        case 1 -> { if (y == 15) { nextSection = adjacent[section * 6 + 1]; nextLocal = local - 15 * 256; } else nextLocal = local + 256; }
                        case 2 -> { if (z == 0) { nextSection = adjacent[section * 6 + 2]; nextLocal = local + 15 * 16; } else nextLocal = local - 16; }
                        case 3 -> { if (z == 15) { nextSection = adjacent[section * 6 + 3]; nextLocal = local - 15 * 16; } else nextLocal = local + 16; }
                        case 4 -> { if (x == 0) { nextSection = adjacent[section * 6 + 4]; nextLocal = local + 15; } else nextLocal = local - 1; }
                        default -> { if (x == 15) { nextSection = adjacent[section * 6 + 5]; nextLocal = local - 15; } else nextLocal = local + 1; }
                    }
                    if (nextSection < 0) continue;
                    int worldY = (SectionPos.y(keys[nextSection]) << 4) + (nextLocal >>> 8);
                    if (worldY < snapshot.minY() || worldY > snapshot.maxY()) continue;

                    BlockState destinationState = stateAt(containers[nextSection], nextLocal);
                    int opacity = Math.max(1, destinationState.getLightDampening());
                    // Vanilla light cannot enter a fully opaque block; high lamp values do
                    // not turn opaque stone into a merely 15-level attenuator.
                    if (opacity >= 15) continue;
                    if (isFaceOccluded(sourceState, destinationState, direction, occlusionCache)) continue;
                    if (mode == 0 || direction != Direction.DOWN) cost = opacity;
                    int nextLevel = level - cost;
                    byte[] existing = light[nextSection];
                    if (existing != null && Byte.toUnsignedInt(existing[nextLocal]) >= nextLevel) continue;
                    if (nextLevel <= 0) continue;
                    byte[] destinationLevels = light[nextSection];
                    if (destinationLevels == null) light[nextSection] = destinationLevels = new byte[SECTION_VOLUME];
                    if (Byte.toUnsignedInt(destinationLevels[nextLocal]) < nextLevel) {
                        if (destinationLevels[nextLocal] == 0) visited++;
                        destinationLevels[nextLocal] = (byte) nextLevel;
                        if (buckets[nextLevel] == null) buckets[nextLevel] = new IntQueue();
                        buckets[nextLevel].add((nextSection << 12) | nextLocal);
                    }
                }
            }
            buckets[level] = null;
        }

        HashMap<Long, byte[]> result = new HashMap<>();
        for (int section = 0; section < sectionCount; section++) {
            if (light[section] != null) result.put(keys[section], light[section]);
        }
        return new Result(Map.copyOf(result), System.nanoTime() - start, visited);
    }

    private static boolean isFaceOccluded(BlockState source, BlockState destination, Direction direction,
                                          IdentityHashMap<BlockState, IdentityHashMap<BlockState, byte[]>> cache) {
        boolean sourceEmpty = !source.canOcclude() || !source.useShapeForLightOcclusion();
        boolean destinationEmpty = !destination.canOcclude() || !destination.useShapeForLightOcclusion();
        if (sourceEmpty && destinationEmpty) return false;
        IdentityHashMap<BlockState, byte[]> byDestination = cache.computeIfAbsent(source,
                ignored -> new IdentityHashMap<>());
        byte[] faces = byDestination.get(destination);
        if (faces == null) {
            faces = new byte[6];
            byDestination.put(destination, faces);
        }
        int index = direction.ordinal();
        byte cached = faces[index];
        if (cached != 0) return cached == 2;
        boolean occluded = Shapes.mergedFaceOccludes(sourceEmpty ? Shapes.empty() : source.getFaceOcclusionShape(direction),
                destinationEmpty ? Shapes.empty() : destination.getFaceOcclusionShape(direction.getOpposite()), direction);
        faces[index] = (byte) (occluded ? 2 : 1);
        return occluded;
    }

    private static int localIndex(int x, int y, int z) {
        return ((y & 15) << 8) | ((z & 15) << 4) | (x & 15);
    }

    private static BlockState stateAt(PalettedContainer<BlockState> container, int local) {
        return container.get(local & 15, (local >>> 8) & 15, (local >>> 4) & 15);
    }

    @SuppressWarnings("unchecked")
    private static PalettedContainer<BlockState>[] containersArray(int size) {
        return (PalettedContainer<BlockState>[]) new PalettedContainer<?>[size];
    }

    private static boolean isCancelled(BooleanSupplier cancelled) {
        return Thread.currentThread().isInterrupted() || cancelled.getAsBoolean();
    }

    private static final class IntQueue {
        private int[] values = new int[64];
        private int head;
        private int size;

        boolean isEmpty() { return size == 0; }

        void add(int value) {
            if (size == values.length) grow();
            values[(head + size) & (values.length - 1)] = value;
            size++;
        }

        int remove() {
            int value = values[head];
            head = (head + 1) & (values.length - 1);
            size--;
            return value;
        }

        private void grow() {
            int[] expanded = new int[values.length << 1];
            for (int i = 0; i < size; i++) expanded[i] = values[(head + i) & (values.length - 1)];
            values = expanded;
            head = 0;
        }
    }
}
