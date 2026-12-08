package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.TemplateStructurePiece;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.block.Rotation;
import dev.govnoshevanie2.mixin.TemplateStructurePieceAccessor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/** Replaces old End Elytra displays and migrates empty native ship reward frames once. */
final class EndElytra {
    private static final SavedDataType<RewardClaims> CLAIMS_TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(Govnoshevanie2.ID, "end_ship_reward_claims"),
            RewardClaims::new,
            RewardClaims.CODEC,
            DataFixTypes.LEVEL);
    private static final int MAX_PENDING_FRAMES = 512;

    /** Frames waiting for a referenced End City start chunk; only loaded frames are retained. */
    private static final Map<UUID, PendingFrame> PENDING_FRAMES = new HashMap<>();
    private static final Map<Long, Set<UUID>> PENDING_BY_START_CHUNK = new HashMap<>();

    private EndElytra() { }

    static void initialize() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (!level.dimension().equals(Level.END)) return;
            if (entity instanceof ItemFrame frame) onFrameLoad(level, frame);
            else if (entity instanceof ArmorStand stand
                    && stand.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
                stand.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Content.DRAGON_CHESTPLATE));
            }
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (level.dimension().equals(Level.END) && entity instanceof ItemFrame frame) {
                removePending(frame.getUUID());
            }
        });
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, generated) -> {
            if (PhantomTerrainSampler.isIsolated(level)) return;
            if (level.dimension().equals(Level.END)) onChunkLoad(level, chunk);
        });
        ServerLevelEvents.UNLOAD.register((server, level) -> {
            if (level.dimension().equals(Level.END)) {
                PENDING_FRAMES.clear();
                PENDING_BY_START_CHUNK.clear();
            }
        });
        DragonChestplate.initialize();
    }

    private static void onFrameLoad(ServerLevel level, ItemFrame frame) {
        ItemStack item = frame.getItem();
        boolean rewardWasPresent = item.is(Items.ELYTRA) || item.is(Content.DRAGON_CHESTPLATE);
        if (item.is(Items.ELYTRA)) frame.setItem(new ItemStack(Content.DRAGON_CHESTPLATE), false);
        else if (!item.isEmpty() && !item.is(Content.DRAGON_CHESTPLATE)) return;

        MarkerSearch search = findRewardMarker(level, frame);
        if (search.marker() != null) {
            completeAtMarker(level, frame, search.marker(), rewardWasPresent);
        } else if (!search.unloadedStartChunks().isEmpty()) {
            queuePending(level, frame, search.unloadedStartChunks(), rewardWasPresent);
        }
    }

    private static MarkerSearch findRewardMarker(ServerLevel level, ItemFrame frame) {
        LevelChunk frameChunk = level.getChunkSource().getChunkNow(frame.chunkPosition().x(), frame.chunkPosition().z());
        if (frameChunk == null) return MarkerSearch.EMPTY;

        Set<Long> startChunks = new HashSet<>();
        var city = level.registryAccess().lookupOrThrow(Registries.STRUCTURE).getOrThrow(BuiltinStructures.END_CITY).value();
        StructureStart directStart = frameChunk.getStartForStructure(city);
        if (directStart != null && directStart.isValid()) startChunks.add(frameChunk.getPos().pack());
        for (long key : frameChunk.getReferencesForStructure(city)) startChunks.add(key);

        Set<Long> unloaded = new HashSet<>();
        for (long key : startChunks) {
            net.minecraft.world.level.ChunkPos startPos = net.minecraft.world.level.ChunkPos.unpack(key);
            LevelChunk startChunk = level.getChunkSource().getChunkNow(startPos.x(), startPos.z());
            if (startChunk == null) {
                unloaded.add(key);
                continue;
            }
            Marker marker = findRewardMarker(startChunk.getStartForStructure(city), frame);
            if (marker != null) return new MarkerSearch(marker, Set.of());
        }
        return new MarkerSearch(null, unloaded);
    }

    private static Marker findRewardMarker(StructureStart start, ItemFrame frame) {
        if (start == null || !start.isValid()) return null;
        for (var piece : start.getPieces()) {
            if (!(piece instanceof TemplateStructurePiece templatePiece)) continue;
            if (!"ship".equals(((TemplateStructurePieceAccessor) (Object) templatePiece)
                    .govnoshevanie2$getTemplateName())) continue;

            Rotation rotation = templatePiece.placeSettings().getRotation();
            Direction rewardFacing = rotation.rotate(Direction.SOUTH);
            for (StructureTemplate.StructureBlockInfo info : templatePiece.template().filterBlocks(
                    templatePiece.templatePosition(), templatePiece.placeSettings(), Blocks.STRUCTURE_BLOCK)) {
                CompoundTag data = info.nbt();
                if (data == null || !"Elytra".equals(data.getStringOr("metadata", ""))) continue;
                if (info.pos().equals(frame.blockPosition()) && frame.getDirection() == rewardFacing) {
                    return new Marker(info.pos().immutable());
                }
            }
        }
        return null;
    }

    private static void completeAtMarker(ServerLevel level, ItemFrame frame, Marker marker, boolean rewardWasPresent) {
        RewardClaims claims = level.getDataStorage().computeIfAbsent(CLAIMS_TYPE);
        long position = marker.position().asLong();
        if (rewardWasPresent || frame.getItem().is(Content.DRAGON_CHESTPLATE)) {
            claims.claim(position);
        } else if (frame.getItem().isEmpty() && !claims.contains(position)) {
            frame.setItem(new ItemStack(Content.DRAGON_CHESTPLATE), false);
            claims.claim(position);
        }
    }

    private static void queuePending(ServerLevel level, ItemFrame frame, Set<Long> startChunks,
                                     boolean rewardWasPresent) {
        UUID id = frame.getUUID();
        PendingFrame pending = PENDING_FRAMES.get(id);
        if (pending == null) {
            if (PENDING_FRAMES.size() >= MAX_PENDING_FRAMES) {
                // Preserve an already displayed reward if its structure start is delayed.
                if (rewardWasPresent) level.getDataStorage().computeIfAbsent(CLAIMS_TYPE)
                        .claim(frame.blockPosition().asLong());
                return;
            }
            pending = new PendingFrame(frame);
            PENDING_FRAMES.put(id, pending);
        }
        pending.rewardWasPresent |= rewardWasPresent;
        for (long key : startChunks) {
            if (!pending.waitingFor.add(key)) continue;
            PENDING_BY_START_CHUNK.computeIfAbsent(key, ignored -> new HashSet<>()).add(id);
        }
    }

    private static void onChunkLoad(ServerLevel level, LevelChunk chunk) {
        long key = chunk.getPos().pack();
        Set<UUID> waiting = PENDING_BY_START_CHUNK.remove(key);
        if (waiting == null || waiting.isEmpty()) return;
        var city = level.registryAccess().lookupOrThrow(Registries.STRUCTURE).getOrThrow(BuiltinStructures.END_CITY).value();
        StructureStart start = chunk.getStartForStructure(city);
        for (UUID id : new ArrayList<>(waiting)) {
            PendingFrame pending = PENDING_FRAMES.get(id);
            if (pending == null) continue;
            pending.waitingFor.remove(key);
            ItemFrame frame = pending.frame;
            if (frame.isRemoved() || frame.level() != level) {
                removePending(id);
                continue;
            }
            Marker marker = findRewardMarker(start, frame);
            if (marker != null) {
                completeAtMarker(level, frame, marker, pending.rewardWasPresent);
                removePending(id);
            } else if (pending.waitingFor.isEmpty()) {
                removePending(id);
            }
        }
    }

    private static void removePending(UUID id) {
        PendingFrame pending = PENDING_FRAMES.remove(id);
        if (pending == null) return;
        for (long key : pending.waitingFor) {
            Set<UUID> waiting = PENDING_BY_START_CHUNK.get(key);
            if (waiting == null) continue;
            waiting.remove(id);
            if (waiting.isEmpty()) PENDING_BY_START_CHUNK.remove(key);
        }
    }

    private record Marker(BlockPos position) { }
    private record MarkerSearch(Marker marker, Set<Long> unloadedStartChunks) {
        private static final MarkerSearch EMPTY = new MarkerSearch(null, Set.of());
    }

    private static final class PendingFrame {
        private final ItemFrame frame;
        private final Set<Long> waitingFor = new HashSet<>();
        private boolean rewardWasPresent;

        private PendingFrame(ItemFrame frame) { this.frame = frame; }
    }

    private static final class RewardClaims extends SavedData {
        private static final Codec<RewardClaims> CODEC = Codec.LONG.listOf()
                .xmap(RewardClaims::new, data -> new ArrayList<>(data.positions));
        private final Set<Long> positions = new TreeSet<>();

        private RewardClaims() { }
        private RewardClaims(java.util.List<Long> positions) { this.positions.addAll(positions); }
        private boolean contains(long position) { return positions.contains(position); }
        private void claim(long position) {
            if (positions.add(position)) setDirty();
        }
    }
}
