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

/** Persistent production cursors live in the loaded chunk containing each patch's canonical ore. */
public final class DrillProductionData {
    private static final long UNSELECTED = Long.MIN_VALUE;
    private static final Codec<Entry> ENTRY_CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.LONG.fieldOf("patch").forGetter(Entry::patch),
            Codec.LONG.fieldOf("cursor").forGetter(Entry::cursor),
            Codec.LONG.fieldOf("selected_cursor").forGetter(Entry::selectedCursor),
            Codec.LONG.fieldOf("selected_drill").forGetter(Entry::selectedDrill)
    ).apply(instance, Entry::new));
    private static final Codec<ChunkData> CODEC = Codec.list(ENTRY_CODEC)
            .xmap(ChunkData::new, data -> List.copyOf(data.patches.values()));
    private static final AttachmentType<ChunkData> ATTACHMENT = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("living_drill_production"), CODEC);

    private DrillProductionData() {}

    private static LevelChunk ownerChunk(ServerLevel level, long patch) {
        BlockPos canonicalOre = BlockPos.of(patch);
        return level.getChunkSource().getChunkNow(canonicalOre.getX() >> 4, canonicalOre.getZ() >> 4);
    }

    private static ChunkData data(LevelChunk chunk) {
        return ((AttachmentTarget)chunk).getAttachedOrCreate(ATTACHMENT, ChunkData::new);
    }

    static long machineRevision(LevelChunk chunk) {
        ChunkData data = ((AttachmentTarget)chunk).getAttached(ATTACHMENT);
        return data == null ? 0L : data.machineRevision;
    }

    /** Called by the LevelChunk block-state hook for drill placement/removal. */
    public static void changed(LevelChunk chunk, BlockPos pos, BlockState oldState, BlockState newState) {
        if (oldState == null || !(chunk.getLevel() instanceof ServerLevel level)
                || !level.getServer().isSameThread()) return;
        if (!oldState.is(Content.LIVING_DRILL) && (newState == null || !newState.is(Content.LIVING_DRILL))) return;
        data(chunk).machineRevision++;
        chunk.markUnsaved();
    }

    private static Entry get(ChunkData data, long patch, long now) {
        Entry entry = data.patches.get(patch);
        if (entry == null) {
            entry = new Entry(patch, now, UNSELECTED, UNSELECTED);
            data.patches.put(patch, entry);
            data.dirty = true;
        } else if (entry.cursor() > now) {
            // World time moved backwards; reset the deadline rather than scheduling an overflowing delay.
            entry = new Entry(patch, now, UNSELECTED, UNSELECTED);
            data.patches.put(patch, entry);
            data.dirty = true;
        }
        return entry;
    }

    static long cursor(ServerLevel level, long patch, long now) {
        LevelChunk chunk = ownerChunk(level, patch);
        if (chunk == null) return -1;
        ChunkData data = data(chunk);
        Entry entry = get(data, patch, now);
        persist(chunk, data);
        return entry.cursor();
    }

    /** Follow a moving canonical ore and merge clocks conservatively when components join. */
    static void adopt(ServerLevel level, long previous, long patch, long now, long legacyCursor) {
        LevelChunk destination = ownerChunk(level, patch);
        if (destination == null) return;
        ChunkData target = data(destination);
        Entry incoming = null;
        if (previous != Long.MIN_VALUE && previous != patch) {
            LevelChunk source = ownerChunk(level, previous);
            if (source != null) {
                ChunkData old = data(source);
                incoming = old.patches.remove(previous);
                if (incoming != null) { old.dirty = true; persist(source, old); }
            }
        }
        long inherited = incoming != null ? incoming.cursor() : legacyCursor;
        if (inherited < 0 || inherited > now) return;
        Entry existing = target.patches.get(patch);
        if (existing == null || inherited > existing.cursor()) {
            target.patches.put(patch, new Entry(patch, inherited, UNSELECTED, UNSELECTED));
            target.dirty = true;
            persist(destination, target);
        }
    }

    static boolean selected(ServerLevel level, long patch, long cursor, long drillPosition,
                            LongArrayList candidates, LongOpenHashSet candidateSet, RandomSource random) {
        LevelChunk chunk = ownerChunk(level, patch);
        if (chunk == null || candidates.isEmpty()) return false;
        ChunkData data = data(chunk);
        Entry entry = data.patches.get(patch);
        if (entry == null || entry.cursor() != cursor) return false;

        if (entry.selectedCursor() != cursor || !candidateSet.contains(entry.selectedDrill())
                || !isActive(level, entry.selectedDrill())) {
            // Only rebuild the active pool when a stored choice is stale. Normal checks are O(1).
            LongArrayList active = new LongArrayList();
            for (int i = 0; i < candidates.size(); i++) {
                long candidate = candidates.getLong(i);
                if (isActive(level, candidate)) active.add(candidate);
            }
            if (active.isEmpty()) { persist(chunk, data); return false; }
            long choice = active.getLong(random.nextInt(active.size()));
            entry = new Entry(patch, cursor, cursor, choice);
            data.patches.put(patch, entry);
            data.dirty = true;
        }
        persist(chunk, data);
        return entry.selectedDrill() == drillPosition && isActive(level, drillPosition);
    }

    private static boolean isActive(ServerLevel level, long packedPosition) {
        if (packedPosition == UNSELECTED) return false;
        BlockPos pos = BlockPos.of(packedPosition);
        if (!level.isPositionEntityTicking(pos)) return false;
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk != null && chunk.getBlockEntity(pos) instanceof LivingDrillBlockEntity;
    }

    static boolean advance(ServerLevel level, long patch, long cursor, long period) {
        LevelChunk chunk = ownerChunk(level, patch);
        if (chunk == null) return false;
        ChunkData data = data(chunk);
        Entry entry = data.patches.get(patch);
        if (entry == null || entry.cursor() != cursor) return false;
        data.patches.put(patch, new Entry(patch, cursor + period, UNSELECTED, UNSELECTED));
        data.dirty = true;
        persist(chunk, data);
        return true;
    }

    private static void persist(LevelChunk chunk, ChunkData data) {
        if (!data.dirty) return;
        ((AttachmentTarget)chunk).setAttached(ATTACHMENT, data);
        chunk.markUnsaved();
        data.dirty = false;
    }

    private record Entry(long patch, long cursor, long selectedCursor, long selectedDrill) {}

    private static final class ChunkData {
        private final LinkedHashMap<Long, Entry> patches = new LinkedHashMap<>();
        private long machineRevision;
        private boolean dirty;

        private ChunkData() {}
        private ChunkData(List<Entry> entries) {
            for (Entry entry : entries) patches.put(entry.patch(), entry);
        }
    }
}
