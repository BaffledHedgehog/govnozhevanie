package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.LinkedHashMap;
import java.util.List;

/** Persistent ore-work and roll election live in the chunk containing the canonical ore. */
public final class DrillProductionData {
    static final long WORK_PER_ROLL = 4_800;
    private static final long UNSELECTED = Long.MIN_VALUE;
    private static final Codec<Entry> ENTRY_CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.LONG.fieldOf("patch").forGetter(Entry::patch),
            Codec.LONG.fieldOf("cursor").forGetter(Entry::cursor),
            Codec.LONG.optionalFieldOf("credit", 0L).forGetter(Entry::credit),
            Codec.INT.optionalFieldOf("rate", 8).forGetter(Entry::rate),
            Codec.LONG.optionalFieldOf("sequence", 0L).forGetter(Entry::sequence),
            Codec.LONG.optionalFieldOf("selected_cursor", UNSELECTED).forGetter(Entry::selectedCursor),
            Codec.LONG.optionalFieldOf("selected_drill", UNSELECTED).forGetter(Entry::selectedDrill),
            Codec.LONG.optionalFieldOf("remainder", 0L).forGetter(Entry::remainder),
            Codec.INT.optionalFieldOf("hardness", DrillWorkRate.BASELINE_HARDNESS_MILLI).forGetter(Entry::hardnessMilli)
    ).apply(instance, Entry::new));
    private static final Codec<ChunkData> CODEC = Codec.list(ENTRY_CODEC)
            .xmap(ChunkData::new, data -> List.copyOf(data.patches.values()));
    private static final AttachmentType<ChunkData> ATTACHMENT = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("living_drill_production"), CODEC);
    private DrillProductionData() {}

    static void initialize() { /* Register the persistent chunk attachment before chunks load. */ }

    private static LevelChunk ownerChunk(ServerLevel level, long patch) {
        BlockPos pos = BlockPos.of(patch);
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
    }
    private static ChunkData data(LevelChunk chunk) {
        return ((AttachmentTarget)chunk).getAttachedOrCreate(ATTACHMENT, ChunkData::new);
    }
    static long machineRevision(LevelChunk chunk) {
        ChunkData data = ((AttachmentTarget)chunk).getAttached(ATTACHMENT);
        return data == null ? 0L : data.machineRevision;
    }
    public static void changed(LevelChunk chunk, BlockPos pos, BlockState oldState, BlockState newState) {
        if (oldState == null || !(chunk.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()) return;
        if (!oldState.is(Content.LIVING_DRILL) && (newState == null || !newState.is(Content.LIVING_DRILL))) return;
        if (oldState.is(Content.LIVING_DRILL) && (newState == null || !newState.is(Content.LIVING_DRILL)))
            LivingDrillChunks.deactivate(level, pos.asLong());
        data(chunk).machineRevision++;
        chunk.markUnsaved();
    }
    private static Entry get(ChunkData data, long patch, long now) {
        Entry e = data.patches.get(patch);
        if (e == null || e.cursor() > now || e.cursor() < 0) {
            e = new Entry(patch, Math.max(0, now), 0, 8, 0, UNSELECTED, UNSELECTED,
                    0, DrillWorkRate.BASELINE_HARDNESS_MILLI);
            data.patches.put(patch, e); data.dirty = true;
        }
        return e;
    }
    /** Apply elapsed ticks at the previous patch size/hardness, then install this complete scan's values. */
    static Production update(ServerLevel level, long patch, long now, int oreCount, int hardnessMilli) {
        LevelChunk chunk = ownerChunk(level, patch);
        if (chunk == null) return null;
        ChunkData d = data(chunk);
        Entry e = get(d, patch, now);
        long elapsed = now - e.cursor();
        DrillWorkRate.Progress progress = DrillWorkRate.accrue(
                e.credit(), e.remainder(), elapsed, e.rate(), e.hardnessMilli());
        long credit = progress.credit();
        long remainder = progress.remainder();
        long sequence = e.sequence();
        int nextRate = clampRate(oreCount);
        int nextHardness = DrillWorkRate.clampHardness(hardnessMilli);
        if (e.hardnessMilli() != nextHardness)
            remainder = DrillWorkRate.rebaseRemainder(remainder, e.hardnessMilli(), nextHardness);
        if (e.rate() != nextRate || e.hardnessMilli() != nextHardness || e.cursor() != now
                || credit != e.credit() || remainder != e.remainder()) {
            e = new Entry(patch, now, credit, nextRate, sequence,
                    e.selectedCursor(), e.selectedDrill(), remainder, nextHardness);
            d.patches.put(patch, e); d.dirty = true;
        }
        persist(chunk, d);
        return new Production(e.sequence(), e.credit(), e.rate(), e.hardnessMilli(), e.remainder());
    }
    private static int clampRate(int value) { return Math.max(1, Math.min(65_536, value)); }
    static long accruedWork(long credit, long elapsed, int oreCount) {
        return DrillWorkRate.accrue(credit, 0, elapsed, clampRate(oreCount),
                DrillWorkRate.BASELINE_HARDNESS_MILLI).credit();
    }
    static long cursor(ServerLevel level, long patch, long now) {
        LevelChunk c = ownerChunk(level, patch); if (c == null) return -1;
        ChunkData d = data(c); Entry e = get(d, patch, now); persist(c, d); return e.cursor();
    }
    /** Compatibility helper for probes and legacy cursor adoption. */
    static void adopt(ServerLevel level, long previous, long patch, long now, long legacyCursor) {
        LevelChunk dest = ownerChunk(level, patch); if (dest == null) return;
        ChunkData target = data(dest); Entry incoming = null;
        if (previous != Long.MIN_VALUE && previous != patch) {
            LevelChunk source = ownerChunk(level, previous);
            if (source != null) { ChunkData old = data(source); incoming = old.patches.remove(previous); if (incoming != null) { old.dirty = true; persist(source, old); } }
        }
        if (incoming == null && legacyCursor >= 0 && legacyCursor <= now) {
            DrillWorkRate.Progress progress = DrillWorkRate.accrue(0, 0, now - legacyCursor, 8,
                    DrillWorkRate.BASELINE_HARDNESS_MILLI);
            incoming = new Entry(patch, now, progress.credit(), 8, 0, UNSELECTED, UNSELECTED,
                    progress.remainder(), DrillWorkRate.BASELINE_HARDNESS_MILLI);
        }
        if (incoming == null) return;
        Entry existing = target.patches.get(patch);
        DrillWorkRate.Progress incomingProgress = DrillWorkRate.accrue(incoming.credit(), incoming.remainder(),
                Math.max(0, now - incoming.cursor()), incoming.rate(), incoming.hardnessMilli());
        long credit = incomingProgress.credit();
        long remainder = DrillWorkRate.rebaseRemainder(incomingProgress.remainder(), incoming.hardnessMilli(),
                DrillWorkRate.BASELINE_HARDNESS_MILLI);
        long seq = incoming.sequence();
        if (existing != null) {
            DrillWorkRate.Progress existingProgress = DrillWorkRate.accrue(existing.credit(), existing.remainder(),
                    Math.max(0, now - existing.cursor()), existing.rate(), existing.hardnessMilli());
            long existingFraction = existingProgress.remainder() * DrillWorkRate.BASELINE_HARDNESS_MILLI;
            long incomingFraction = remainder * existing.hardnessMilli();
            if (existingProgress.credit() > credit || existingProgress.credit() == credit
                    && existingFraction > incomingFraction) {
                credit = existingProgress.credit();
                remainder = DrillWorkRate.rebaseRemainder(existingProgress.remainder(), existing.hardnessMilli(),
                        DrillWorkRate.BASELINE_HARDNESS_MILLI);
            }
            seq = Math.max(seq, existing.sequence());
        }
        target.patches.put(patch, new Entry(patch, now, credit, 8, seq, UNSELECTED, UNSELECTED,
                remainder, DrillWorkRate.BASELINE_HARDNESS_MILLI));
        target.dirty = true; persist(dest, target);
    }
    static boolean selected(ServerLevel level, long patch, long sequence, long drillPosition,
                            LongArrayList candidates, LongOpenHashSet candidateSet, RandomSource random) {
        LevelChunk chunk = ownerChunk(level, patch);
        if (chunk == null || candidates.isEmpty()) return false;
        ChunkData d = data(chunk); Entry e = d.patches.get(patch);
        if (e == null || e.sequence() != sequence) return false;
        if (e.selectedCursor() != sequence || !candidateSet.contains(e.selectedDrill()) || !isActive(level, e.selectedDrill())) {
            LongArrayList active = new LongArrayList();
            for (int i = 0; i < candidates.size(); i++) { long p = candidates.getLong(i); if (isActive(level, p)) active.add(p); }
            if (active.isEmpty()) { persist(chunk, d); return false; }
            e = new Entry(patch, e.cursor(), e.credit(), e.rate(), sequence, sequence,
                    active.getLong(random.nextInt(active.size())), e.remainder(), e.hardnessMilli());
            d.patches.put(patch, e); d.dirty = true;
        }
        persist(chunk, d); return e.selectedDrill() == drillPosition && isActive(level, drillPosition);
    }
    private static boolean isActive(ServerLevel level, long packed) {
        if (packed == UNSELECTED) return false;
        BlockPos pos = BlockPos.of(packed);
        if (!level.isPositionEntityTicking(pos)) return false;
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk != null && chunk.getBlockEntity(pos) instanceof LivingDrillBlockEntity;
    }
    /** Consume one roll's work and increment its stable election identity. */
    static boolean advance(ServerLevel level, long patch, long sequence) {
        LevelChunk chunk = ownerChunk(level, patch); if (chunk == null) return false;
        ChunkData d = data(chunk); Entry e = d.patches.get(patch);
        if (e == null || e.sequence() != sequence || e.credit() < WORK_PER_ROLL) return false;
        d.patches.put(patch, new Entry(patch, e.cursor(), e.credit() - WORK_PER_ROLL, e.rate(),
                sequence + 1, UNSELECTED, UNSELECTED, e.remainder(), e.hardnessMilli()));
        d.dirty = true; persist(chunk, d); return true;
    }
    private static void persist(LevelChunk c, ChunkData d) {
        if (!d.dirty) return;
        ((AttachmentTarget)c).setAttached(ATTACHMENT, d); c.markUnsaved(); d.dirty = false;
    }
    record Production(long sequence, long credit, int rate, int hardnessMilli, long remainder) {
        long due() { return credit / WORK_PER_ROLL; }
    }
    private record Entry(long patch, long cursor, long credit, int rate, long sequence,
                         long selectedCursor, long selectedDrill, long remainder, int hardnessMilli) {}
    private static final class ChunkData {
        private final LinkedHashMap<Long, Entry> patches = new LinkedHashMap<>();
        private long machineRevision;
        private boolean dirty;
        private ChunkData() {}
        private ChunkData(List<Entry> entries) { for (Entry e : entries) patches.put(e.patch(), e); }
    }
}
