package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Persistent per-chunk provenance for ore positions; it never loads chunks. */
public final class OreOrigins {
    private static final TagKey<Block> COMMON_ORES = TagKey.create(Registries.BLOCK,
            Identifier.fromNamespaceAndPath("c", "ores"));
    private static final Set<Block> VANILLA_ORE_BLOCKS = Set.of(
            Blocks.COAL_ORE, Blocks.DEEPSLATE_COAL_ORE,
            Blocks.COPPER_ORE, Blocks.DEEPSLATE_COPPER_ORE,
            Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_DIAMOND_ORE,
            Blocks.EMERALD_ORE, Blocks.DEEPSLATE_EMERALD_ORE,
            Blocks.GOLD_ORE, Blocks.DEEPSLATE_GOLD_ORE,
            Blocks.IRON_ORE, Blocks.DEEPSLATE_IRON_ORE,
            Blocks.LAPIS_ORE, Blocks.DEEPSLATE_LAPIS_ORE,
            Blocks.REDSTONE_ORE, Blocks.DEEPSLATE_REDSTONE_ORE,
            Blocks.NETHER_GOLD_ORE, Blocks.NETHER_QUARTZ_ORE, Blocks.ANCIENT_DEBRIS);

    private static final Codec<LongOpenHashSet> POSITION_SET_CODEC = Codec.LONG.listOf().xmap(values -> {
        LongOpenHashSet positions = new LongOpenHashSet(values.size());
        for (long value : values) positions.add(value);
        return positions;
    }, ArrayList::new);
    private static final Codec<Data> DATA_CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.BOOL.fieldOf("generation_tracked").forGetter(Data::generationTracked),
            POSITION_SET_CODEC.optionalFieldOf("placed", new LongOpenHashSet()).forGetter(Data::placedPositions),
            POSITION_SET_CODEC.optionalFieldOf("natural", new LongOpenHashSet()).forGetter(Data::naturalPositions)
    ).apply(instance, Data::new));
    private static final AttachmentType<Data> ATTACHMENT = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("ore_origins"), DATA_CODEC);
    private static final AttachmentType<Boolean> PISTON_NATURAL = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("piston_ore_natural"), Codec.BOOL);
    private static final ThreadLocal<PistonCapture> PISTON_CAPTURE = new ThreadLocal<>();

    private OreOrigins() {}

    /** Marks a chunk eligible only after the server reports completed generation. */
    public static void initialize() {
        ServerChunkEvents.CHUNK_GENERATE.register((level, chunk) -> {
            if (!PhantomTerrainSampler.isIsolated(level)) markGenerationTracked(chunk);
        });
    }

    public static boolean isOre(BlockState state) {
        if (state == null) return false;
        return state.is(Content.ORE) || state.is(COMMON_ORES) || state.is(BlockTags.ORES)
                || VANILLA_ORE_BLOCKS.contains(state.getBlock());
    }

    /** Returns true only for ore whose chunk has confirmed-generation metadata and is not marked placed. */
    public static boolean isNatural(ServerLevel level, BlockPos pos, BlockState state) {
        if (!isOre(state) || level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos)) {
            return false;
        }
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return false;
        return naturalAt(chunk, pos);
    }

    /** The caller already has this loaded chunk; avoid a second chunk-map lookup during flood fill. */
    static boolean isNatural(LevelChunk chunk, BlockPos pos, BlockState state) {
        return isOre(state) && naturalAt(chunk, pos);
    }

    /** Runtime-only chunk mutation revision; missing attachments are read without creating data. */
    static long revision(LevelChunk chunk) {
        Data data = ((AttachmentTarget) chunk).getAttached(ATTACHMENT);
        return data == null ? 0L : data.revision();
    }

    private static boolean naturalAt(LevelChunk chunk, BlockPos pos) {
        Data data = ((AttachmentTarget) chunk).getAttached(ATTACHMENT);
        if (data == null) return false;
        long key = localKey(pos);
        return data.naturalPositions().contains(key)
                || (data.generationTracked() && !data.placedPositions().contains(key));
    }

    /** Explicitly records an ore position as player/server placed. */
    public static void markPlaced(ServerLevel level, BlockPos pos) {
        LevelChunk chunk = loadedChunk(level, pos);
        if (chunk == null) return;
        Data current = attachedData(chunk);
        long key = localKey(pos);
        current.placedPositions().add(key);
        current.naturalPositions().remove(key);
        setData(chunk, current);
    }

    /** Explicitly preserves natural provenance when a known-natural ore is moved. */
    public static void markNatural(ServerLevel level, BlockPos pos) {
        LevelChunk chunk = loadedChunk(level, pos);
        if (chunk == null) return;
        Data current = attachedData(chunk);
        long key = localKey(pos);
        current.placedPositions().remove(key);
        if (!current.generationTracked()) current.naturalPositions().add(key);
        setData(chunk, current);
    }

    /** Restores the natural/placed bit carried by an optional Ledger block-action payload. */
    public static void restoreLedgerProvenance(ServerLevel level, BlockPos pos, boolean natural) {
        if (!level.getServer().isSameThread()) {
            level.getServer().execute(() -> restoreLedgerProvenance(level, pos, natural));
            return;
        }
        LevelChunk chunk = loadedChunk(level, pos);
        if (chunk == null || !isOre(chunk.getBlockState(pos))) return;
        Data current = attachedData(chunk);
        long key = localKey(pos);
        current.placedPositions().remove(key);
        current.naturalPositions().remove(key);
        if (natural) {
            if (!current.generationTracked()) current.naturalPositions().add(key);
        } else {
            current.placedPositions().add(key);
        }
        setData(chunk, current);
    }

    /** Opens a runtime-only context around vanilla piston movement; nested moves restore their parent context. */
    public static void beginPistonMove(Level level) {
        PistonCapture current = PISTON_CAPTURE.get();
        PISTON_CAPTURE.set(new PistonCapture(level instanceof ServerLevel serverLevel ? serverLevel : null, current));
    }

    public static void endPistonMove() {
        PistonCapture current = PISTON_CAPTURE.get();
        if (current == null || current.parent == null) PISTON_CAPTURE.remove();
        else PISTON_CAPTURE.set(current.parent);
    }

    /** Captures each moved ore before vanilla removes the source blocks. */
    public static List<BlockPos> capturePistonSources(List<BlockPos> sources) {
        PistonCapture capture = PISTON_CAPTURE.get();
        if (capture == null || capture.level == null || capture.sourcesCaptured) return sources;
        capture.sourcesCaptured = true;
        for (BlockPos source : sources) {
            LevelChunk chunk = loadedChunk(capture.level, source);
            if (chunk == null) continue;
            BlockState state = chunk.getBlockState(source);
            if (isOre(state)) capture.naturalBySource.put(source.asLong(), isNatural(capture.level, source, state));
        }
        return sources;
    }

    /** Called after a piston moving block entity enters its level, while the source snapshot is still in scope. */
    public static void capturePistonOrigin(PistonMovingBlockEntity moving) {
        if (!isOre(moving.getMovedState())) return;
        AttachmentTarget target = (AttachmentTarget) moving;
        if (target.hasAttached(PISTON_NATURAL)) return;
        BlockPos source = moving.getBlockPos().relative(moving.getPushDirection().getOpposite());
        PistonCapture capture = PISTON_CAPTURE.get();
        Boolean natural = capture == null ? null : capture.naturalBySource.get(source.asLong());
        target.setAttached(PISTON_NATURAL, Boolean.TRUE.equals(natural));
    }

    /** Restores natural status after either normal piston completion or an immediate forced finish. */
    public static void finishPistonMove(Level level, BlockPos destination, BlockState movedState,
                                        BlockEntity movingEntity) {
        if (!(level instanceof ServerLevel serverLevel) || !Boolean.TRUE.equals(
                ((AttachmentTarget) movingEntity).getAttached(PISTON_NATURAL))) return;
        LevelChunk destinationChunk = loadedChunk(serverLevel, destination);
        if (destinationChunk == null) return;
        BlockState placedState = destinationChunk.getBlockState(destination);
        if (isOre(movedState) && placedState.getBlock() == movedState.getBlock()) {
            markNatural(serverLevel, destination);
        }
    }

    /** Called by the LevelChunk mutation hook; all runtime ore insertions default to non-natural. */
    public static void changed(LevelChunk chunk, BlockPos pos, BlockState oldState, BlockState newState) {
        if (oldState == null || !(chunk.getLevel() instanceof ServerLevel level)
                || !level.getServer().isSameThread()) return;
        boolean wasOre = isOre(oldState);
        boolean isOre = isOre(newState);
        boolean sameOreBlock = wasOre && isOre && oldState.getBlock() == newState.getBlock();
        if (!wasOre && !isOre || sameOreBlock) return;

        Data current = attachedData(chunk);
        long key = localKey(pos);
        current.placedPositions().remove(key);
        current.naturalPositions().remove(key);
        if (isOre) current.placedPositions().add(key);
        setData(chunk, current);
    }

    private static void markGenerationTracked(LevelChunk chunk) {
        Data current = attachedData(chunk);
        if (current.generationTracked()) return;
        setData(chunk, new Data(true, current.placedPositions(), current.naturalPositions(), current.revision()));
    }

    private static LevelChunk loadedChunk(ServerLevel level, BlockPos pos) {
        if (level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos)) return null;
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static Data attachedData(LevelChunk chunk) {
        return ((AttachmentTarget) chunk).getAttachedOrCreate(ATTACHMENT, Data::empty);
    }

    private static void setData(LevelChunk chunk, Data data) {
        data.incrementRevision();
        ((AttachmentTarget) chunk).setAttached(ATTACHMENT, data);
        chunk.markUnsaved();
    }

    private static long localKey(BlockPos pos) {
        return ((long) pos.getY() << 8) | ((long) (pos.getZ() & 15) << 4) | (pos.getX() & 15);
    }

    private static final class Data {
        private final boolean generationTracked;
        private final LongOpenHashSet placedPositions;
        private final LongOpenHashSet naturalPositions;
        private long revision;

        private Data(boolean generationTracked, LongOpenHashSet placedPositions,
                     LongOpenHashSet naturalPositions) {
            this(generationTracked, placedPositions, naturalPositions, 0L);
        }

        private Data(boolean generationTracked, LongOpenHashSet placedPositions,
                     LongOpenHashSet naturalPositions, long revision) {
            this.generationTracked = generationTracked;
            this.placedPositions = new LongOpenHashSet(placedPositions);
            this.naturalPositions = new LongOpenHashSet(naturalPositions);
            this.revision = revision;
        }

        private boolean generationTracked() { return generationTracked; }
        private LongOpenHashSet placedPositions() { return placedPositions; }
        private LongOpenHashSet naturalPositions() { return naturalPositions; }
        private long revision() { return revision; }
        private void incrementRevision() { revision++; }

        private static Data empty() {
            return new Data(false, new LongOpenHashSet(), new LongOpenHashSet());
        }
    }

    private static final class PistonCapture {
        private final ServerLevel level;
        private final PistonCapture parent;
        private final Map<Long, Boolean> naturalBySource = new HashMap<>();
        private boolean sourcesCaptured;

        private PistonCapture(ServerLevel level, PistonCapture parent) {
            this.level = level;
            this.parent = parent;
        }
    }
}
