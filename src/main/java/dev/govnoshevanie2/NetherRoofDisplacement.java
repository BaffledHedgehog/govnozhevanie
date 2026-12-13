package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.AbstractBedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.ticks.ScheduledTick;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.Relative;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Bounded, preflighted upward displacement for Nether roof growth. */
public final class NetherRoofDisplacement {
    private static final int MAX_MOVED_BLOCKS = 256;
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static final AttachmentType<DisplacedPositions> DISPLACED = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("nether_roof_displaced_blocks"), Codec.list(Codec.LONG)
                    .xmap(DisplacedPositions::new, DisplacedPositions::toList));

    private record BlockMove(BlockPos source, BlockPos destination, BlockState state,
                             net.minecraft.world.level.block.entity.BlockEntity sourceEntity,
                             net.minecraft.world.level.block.entity.BlockEntity blockEntity) {}

    private NetherRoofDisplacement() {}

    /** Register persisted ownership before any chunk NBT is decoded. */
    static void initialize() {}

    /** Moves the occupied vertical column one block up before the caller grows bedrock. */
    public static boolean raise(ServerLevel level, LevelChunk chunk, int x, int z, int oldTop, int newTop) {
        return raise(level, chunk, x, z, oldTop, newTop, false);
    }

    static boolean raiseHouseRoof(ServerLevel level, LevelChunk chunk, int x, int z) {
        return raise(level, chunk, x, z, 127, 128, true);
    }

    private static boolean raise(ServerLevel level, LevelChunk chunk, int x, int z, int oldTop, int newTop,
                                 boolean allowHouseRoof) {
        if (level == null || chunk == null || newTop != oldTop + 1
                || newTop < level.getMinY() || newTop + 1 >= level.getMaxY()) return false;
        BlockPos roofTop = new BlockPos(x, oldTop, z);
        BlockPos first = roofTop.above();
        if (!sameLoadedChunk(level, chunk, roofTop) || !loaded(level, first)
                || !level.getWorldBorder().isWithinBounds(roofTop) || !level.getWorldBorder().isWithinBounds(first)
                || !chunk.getBlockState(roofTop).is(Blocks.BEDROCK)
                    && !(allowHouseRoof && oldTop == 127)) return false;

        List<BlockMove> moves = plan(level, chunk, first);
        if (moves == null) return false;
        Set<BlockPos> sources = new HashSet<>();
        Map<BlockPos, BlockState> futureBlocks = new HashMap<>();
        for (BlockMove move : moves) {
            sources.add(move.source());
            futureBlocks.put(move.destination(), move.state());
        }
        // The helper installs this during commit. Include it in the future collision view.
        futureBlocks.put(first, Blocks.BEDROCK.defaultBlockState());
        List<Entity> entities = entitiesToLift(level, moves, first);
        if (entities == null || !safeEntityDestinations(level, entities, sources, futureBlocks, moves)) return false;

        closeMenus(level, moves);
        moves = refreshSnapshots(level, moves, null);
        if (moves == null) return false;

        // Commit starts here. Unpack scheduled ticks only after every block, BE,
        // mount and collision check has succeeded.
        List<ScheduledTick<Block>> carriedTicks = new ArrayList<>();
        List<BlockPos> tickSources = new ArrayList<>();
        for (BlockMove move : moves) {
            List<ScheduledTick<Block>> atSource = pendingTicks(level, move.source());
            for (ScheduledTick<Block> tick : atSource) if (tick.type() == move.state().getBlock()) {
                carriedTicks.add(new ScheduledTick<>(tick.type(), move.destination(), tick.triggerTick(),
                        tick.priority(), tick.subTickOrder()));
            }
            tickSources.add(move.source());
        }

        // Position the whole riding tree exactly once after future-collision
        // validation, but before bedrock or lifted blocks enter those spaces.
        List<net.minecraft.server.level.ServerPlayer> movedPlayers = new ArrayList<>();
        for (Entity entity : entities) {
            double y = entity.getY() + 1.0;
            if (entity instanceof net.minecraft.server.level.ServerPlayer player) {
                player.setPos(entity.getX(), y, entity.getZ());
                player.applyPostImpulseGraceTime(2);
                PistonMovementGrace.grant(player);
                movedPlayers.add(player);
            } else entity.setPos(entity.getX(), y, entity.getZ());
        }

        // Detach every BE before changing any block state so container onRemove
        // callbacks cannot emit drops while the serialized copies are restored.
        for (BlockMove move : moves) if (move.sourceEntity() != null) level.removeBlockEntity(move.source());
        closeInvalidMenus(level);
        moves = reloadDetachedSnapshots(level, moves);
        if (moves == null) throw new IllegalStateException("A preflighted roof block entity could not be restored");
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_MOVE_BY_PISTON;
        for (BlockMove move : moves) level.setBlock(move.source(), Blocks.AIR.defaultBlockState(), flags);
        level.setBlock(first, Blocks.BEDROCK.defaultBlockState(), flags);
        for (BlockMove move : moves) {
            if (move.blockEntity() == null) level.setBlock(move.destination(), move.state(), flags);
            else PistonBlockEntities.withRestore(level, move.destination(), move.blockEntity(),
                    () -> level.setBlock(move.destination(), move.state(), flags));
        }
        for (BlockPos source : tickSources) PistonBlockEntities.clearTicks(level, source);
        scheduleTicks(level, carriedTicks);

        for (BlockMove move : moves) {
            updateMovedBlockNeighbors(level, move.source(), move.state().getBlock());
            updateMovedBlockNeighbors(level, move.destination(), move.state().getBlock());
        }
        recordMoves(level, moves);
        for (var player : movedPlayers)
            player.connection.teleport(PositionMoveRotation.of(player), Set.<Relative>of());
        return true;
    }

    /** Reverses one roof step, returning an ordinary displaced stack to its former height. */
    public static boolean lower(ServerLevel level, LevelChunk chunk, int x, int z, int oldTop, int newTop) {
        if (level == null || chunk == null || newTop != oldTop - 1
                || newTop < level.getMinY() || oldTop + 1 >= level.getMaxY()) return false;
        BlockPos roof = new BlockPos(x, oldTop, z);
        BlockPos lowerRoof = roof.below();
        if (!sameLoadedChunk(level, chunk, roof) || !loaded(level, lowerRoof)
                || !level.getWorldBorder().isWithinBounds(roof)
                || !chunk.getBlockState(roof).is(Blocks.BEDROCK)
                || !chunk.getBlockState(lowerRoof).is(Blocks.BEDROCK)) return false;

        // Most of the sea has never carried a block. Retain the original
        // allocation-free lowering path there; removing a cap cannot crush an
        // entity and needs no inventory transaction or entity search.
        DisplacedPositions carried = ((AttachmentTarget)chunk).getAttached(DISPLACED);
        if (carried == null || carried.positions.isEmpty())
            return level.setBlock(roof, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL | Block.UPDATE_KNOWN_SHAPE);

        // Remove the current roof block and translate only positions previously
        // recorded by an upward move. Chunk attachments survive unloads/restarts.
        BlockPos first = roof.above();
        List<BlockMove> moves = planDown(level, first, roof);
        if (moves == null) return false;
        if (!safeDownEntities(level, moves, roof)) return false;
        closeMenus(level, moves);
        moves = refreshSnapshots(level, moves, roof);
        if (moves == null) return false;
        if (!level.getBlockState(roof).is(Blocks.BEDROCK)) return false;
        List<ScheduledTick<Block>> carriedTicks = new ArrayList<>();
        List<BlockPos> sources = new ArrayList<>(moves.size());
        for (BlockMove move : moves) {
            for (ScheduledTick<Block> tick : pendingTicks(level, move.source()))
                if (tick.type() == move.state().getBlock()) carriedTicks.add(new ScheduledTick<>(tick.type(),
                        move.destination(), tick.triggerTick(), tick.priority(), tick.subTickOrder()));
            sources.add(move.source());
        }
        // Preserve serialized BE contents across detach and state replacement.
        for (BlockMove move : moves) if (move.sourceEntity() != null) level.removeBlockEntity(move.source());
        closeInvalidMenus(level);
        moves = reloadDetachedSnapshots(level, moves);
        if (moves == null) throw new IllegalStateException("A preflighted roof block entity could not be restored");
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_MOVE_BY_PISTON;
        for (BlockMove move : moves) level.setBlock(move.source(), Blocks.AIR.defaultBlockState(), flags);
        level.setBlock(roof, Blocks.AIR.defaultBlockState(), flags);
        for (BlockMove move : moves) {
            if (move.blockEntity() == null) level.setBlock(move.destination(), move.state(), flags);
            else PistonBlockEntities.withRestore(level, move.destination(), move.blockEntity(),
                    () -> level.setBlock(move.destination(), move.state(), flags));
        }
        for (BlockPos source : sources) PistonBlockEntities.clearTicks(level, source);
        scheduleTicks(level, carriedTicks);
        for (BlockMove move : moves) {
            updateMovedBlockNeighbors(level, move.source(), move.state().getBlock());
            updateMovedBlockNeighbors(level, move.destination(), move.state().getBlock());
        }
        recordMoves(level, moves);
        return true;
    }

    private static List<BlockMove> planDown(ServerLevel level, BlockPos first, BlockPos removedRoof) {
        ArrayDeque<BlockPos> columns = new ArrayDeque<>();
        Set<Long> visited = new HashSet<>();
        Map<BlockPos, BlockMove> planned = new LinkedHashMap<>();
        columns.add(first);
        while (!columns.isEmpty()) {
            BlockPos column = columns.removeFirst();
            if (!visited.add(column.asLong())) continue;
            LevelChunk columnChunk = level.getChunkSource().getChunkNow(column.getX() >> 4, column.getZ() >> 4);
            if (columnChunk == null) return null;
            int top = columnChunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE,
                    column.getX() & 15, column.getZ() & 15);
            for (int y = column.getY(); y <= top; y++) {
                BlockPos source = new BlockPos(column.getX(), y, column.getZ());
                if (!loaded(level, source) || !level.getWorldBorder().isWithinBounds(source)) return null;
                BlockState state = level.getBlockState(source);
                if (!isDisplaced(level, source)) continue;
                if (state.isAir()) continue;
                if (state.is(Content.LASER_EXCHANGER) || state.is(Content.CIRCULAR_SAW)
                        || state.is(Content.MINER_CORE) || state.is(Content.PHANTOM_MINER_CORE)
                        || state.is(Content.CARTOGRAPHIC_SCANNER)
                        || state.getBlock() instanceof WirelessRedstoneBlock || planned.size() >= MAX_MOVED_BLOCKS)
                    return null;
                BlockPos destination = source.below();
                if (!loaded(level, destination) || !level.getWorldBorder().isWithinBounds(destination)) return null;
                var existing = level.getBlockEntity(source);
                net.minecraft.world.level.block.entity.BlockEntity restored = null;
                if (state.hasBlockEntity()) {
                    if (existing == null || !PistonBlockEntities.single(state)
                            && !(state.getBlock() instanceof ChestBlock)
                            && !(state.getBlock() instanceof net.minecraft.world.level.block.BedBlock)) return null;
                    CompoundTag data = existing.saveWithFullMetadata(level.registryAccess()).copy();
                    data.putInt("x", destination.getX()); data.putInt("y", destination.getY()); data.putInt("z", destination.getZ());
                    restored = net.minecraft.world.level.block.entity.BlockEntity.loadStatic(
                            destination, state, data, level.registryAccess());
                    if (restored == null || !restored.getType().isValid(state)) return null;
                    restored.setLevel(level);
                }
                planned.put(source.immutable(), new BlockMove(source.immutable(), destination.immutable(), state, existing, restored));
                BlockPos pair = pairedBlock(level, source, state);
                if (pair != null && !isDisplaced(level, pair)) return null;
                if (pair != null && !visited.contains(pair.asLong())) columns.add(pair);
            }
        }
        Set<BlockPos> sources = planned.keySet();
        for (BlockMove move : planned.values()) {
            BlockPos destination = move.destination();
            BlockState atDestination = level.getBlockState(destination);
            if (!destination.equals(removedRoof) && !atDestination.isAir() && !sources.contains(destination)) return null;
            if (!move.state().canSurvive(level, move.source())) return null;
        }
        if (!safeNeighborsAtSources(level, sources)) return null;
        return planned.values().stream().sorted(Comparator
                .comparingInt((BlockMove m) -> m.source().getY()).reversed()
                .thenComparingInt(m -> m.source().getX()).thenComparingInt(m -> m.source().getZ())).toList();
    }

    private static boolean safeDownEntities(ServerLevel level, List<BlockMove> moves, BlockPos removedRoof) {
        List<AABB> swept = new ArrayList<>(moves.size() * 2 + 1);
        swept.add(new AABB(removedRoof));
        for (BlockMove move : moves) {
            swept.add(new AABB(move.source()));
            swept.add(new AABB(move.destination()));
        }
        int minX = removedRoof.getX(), maxX = removedRoof.getX(), minZ = removedRoof.getZ(), maxZ = removedRoof.getZ();
        int minY = removedRoof.getY(), maxY = removedRoof.getY() + 1;
        for (BlockMove move : moves) {
            minX = Math.min(minX, move.destination().getX()); maxX = Math.max(maxX, move.destination().getX());
            minZ = Math.min(minZ, move.destination().getZ()); maxZ = Math.max(maxZ, move.destination().getZ());
            minY = Math.min(minY, move.destination().getY()); maxY = Math.max(maxY, move.source().getY() + 1);
        }
        AABB area = new AABB(minX, minY, minZ, maxX + 1.0, maxY, maxZ + 1.0);
        for (Entity entity : level.getEntities(null, area))
            for (AABB box : swept) if (intersects(entity.getBoundingBox(), box)) return false;
        return true;
    }

    private static List<BlockMove> plan(ServerLevel level, LevelChunk chunk, BlockPos first) {
        ArrayDeque<BlockPos> pendingColumns = new ArrayDeque<>();
        Set<Long> columns = new HashSet<>();
        Map<BlockPos, BlockMove> planned = new LinkedHashMap<>();
        pendingColumns.add(first);
        while (!pendingColumns.isEmpty()) {
            BlockPos column = pendingColumns.removeFirst();
            long columnKey = column.asLong();
            if (!columns.add(columnKey)) continue;
            LevelChunk columnChunk = level.getChunkSource().getChunkNow(column.getX() >> 4, column.getZ() >> 4);
            if (columnChunk == null) return null;
            int top = columnChunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE,
                    column.getX() & 15, column.getZ() & 15);
            for (int y = column.getY(); y <= top; y++) {
                BlockPos source = new BlockPos(column.getX(), y, column.getZ());
                if (planned.containsKey(source)) break;
                if (!loaded(level, source) || !level.getWorldBorder().isWithinBounds(source)) return null;
                BlockState state = level.getBlockState(source);
                if (state.isAir()) break;
                // These machines keep persistent operation/link data by world
                // position rather than in a movable block entity. Hold this
                // column instead of resetting that data during replacement.
                if (state.is(Content.LASER_EXCHANGER) || state.is(Content.CIRCULAR_SAW)
                        || state.is(Content.MINER_CORE) || state.is(Content.PHANTOM_MINER_CORE)
                        || state.is(Content.CARTOGRAPHIC_SCANNER)
                        || state.getBlock() instanceof WirelessRedstoneBlock) return null;
                BlockPos destination = source.above();
                if (destination.getY() >= level.getMaxY() || !loaded(level, destination)
                        || !level.getWorldBorder().isWithinBounds(destination)) return null;
                if (planned.size() >= MAX_MOVED_BLOCKS) return null;
                var existing = level.getBlockEntity(source);
                net.minecraft.world.level.block.entity.BlockEntity restored = null;
                if (state.hasBlockEntity()) {
                    if (existing == null || !PistonBlockEntities.single(state)
                            && !(state.getBlock() instanceof ChestBlock)
                            && !(state.getBlock() instanceof net.minecraft.world.level.block.BedBlock)) return null;
                    CompoundTag data = existing.saveWithFullMetadata(level.registryAccess()).copy();
                    CompoundTag atDestination = data.copy();
                    atDestination.putInt("x", destination.getX());
                    atDestination.putInt("y", destination.getY());
                    atDestination.putInt("z", destination.getZ());
                    restored = net.minecraft.world.level.block.entity.BlockEntity.loadStatic(
                            destination, state, atDestination, level.registryAccess());
                    if (restored == null || !restored.getType().isValid(state)) return null;
                    restored.setLevel(level);
                }
                planned.put(source.immutable(), new BlockMove(source.immutable(), destination.immutable(), state, existing, restored));
                BlockPos pair = pairedBlock(level, source, state);
                if (pair != null && !columns.contains(pair.asLong()))
                    pendingColumns.add(pair);
            }
        }
        if (planned.isEmpty()) return List.of();
        Set<BlockPos> sourcePositions = planned.keySet();
        for (BlockMove move : planned.values()) {
            BlockState destinationState = level.getBlockState(move.destination());
            if (!destinationState.isAir() && !sourcePositions.contains(move.destination())) return null;
        }
        List<BlockMove> result = planned.values().stream().sorted(Comparator
                .comparingInt((BlockMove m) -> m.source().getY())
                .thenComparingInt(m -> m.source().getX()).thenComparingInt(m -> m.source().getZ())).toList();
        for (BlockMove move : result) if (!safeBlockAtDestination(level, move)) return null;
        if (!safeNeighborsAtSources(level, planned.keySet())) return null;
        return result;
    }

    private static void closeMenus(ServerLevel level, List<BlockMove> moves) {
        for (var player : level.getServer().getPlayerList().getPlayers()) {
            if (player.level() != level || player.containerMenu == player.inventoryMenu) continue;
            boolean ownsMovingContainer = false;
            for (BlockMove move : moves) {
                var entity = move.sourceEntity();
                if (entity != null && player.containerMenu.slots.stream().anyMatch(slot -> slot.container == entity)) {
                    ownsMovingContainer = true;
                    break;
                }
            }
            if (ownsMovingContainer) player.closeContainer();
        }
        for (var player : level.getServer().getPlayerList().getPlayers())
            if (player.level() == level && player.containerMenu != player.inventoryMenu
                    && !player.containerMenu.stillValid(player)) player.closeContainer();
    }

    private static List<BlockMove> refreshSnapshots(ServerLevel level, List<BlockMove> moves, BlockPos removedCap) {
        Set<BlockPos> sources = new HashSet<>();
        Map<BlockPos, BlockState> states = new HashMap<>();
        for (BlockMove move : moves) {
            sources.add(move.source());
            states.put(move.source(), move.state());
        }
        List<BlockMove> refreshed = new ArrayList<>(moves.size());
        for (BlockMove move : moves) {
            if (!level.getBlockState(move.source()).equals(move.state())) return null;
            BlockState expected = sources.contains(move.destination()) ? states.get(move.destination())
                    : removedCap != null && removedCap.equals(move.destination())
                    ? Blocks.BEDROCK.defaultBlockState() : Blocks.AIR.defaultBlockState();
            if (!level.getBlockState(move.destination()).equals(expected)) return null;
            if (move.blockEntity() == null) {
                if (level.getBlockEntity(move.source()) != null) return null;
                refreshed.add(move);
                continue;
            }
            var sourceEntity = level.getBlockEntity(move.source());
            if (sourceEntity == null || sourceEntity.getType() != move.sourceEntity().getType()) return null;
            CompoundTag data = sourceEntity.saveWithFullMetadata(level.registryAccess()).copy();
            data.putInt("x", move.destination().getX());
            data.putInt("y", move.destination().getY());
            data.putInt("z", move.destination().getZ());
            var decoded = net.minecraft.world.level.block.entity.BlockEntity.loadStatic(
                    move.destination(), move.state(), data, level.registryAccess());
            if (decoded == null || !decoded.getType().isValid(move.state())) return null;
            decoded.setLevel(level);
            refreshed.add(new BlockMove(move.source(), move.destination(), move.state(), sourceEntity, decoded));
        }
        return refreshed;
    }

    private static void closeInvalidMenus(ServerLevel level) {
        for (var player : level.getServer().getPlayerList().getPlayers())
            if (player.level() == level && player.containerMenu != player.inventoryMenu
                    && !player.containerMenu.stillValid(player)) player.closeContainer();
    }

    private static List<BlockMove> reloadDetachedSnapshots(ServerLevel level, List<BlockMove> moves) {
        List<BlockMove> refreshed = new ArrayList<>(moves.size());
        for (BlockMove move : moves) {
            var sourceEntity = move.sourceEntity();
            if (sourceEntity == null) {
                refreshed.add(move);
                continue;
            }
            CompoundTag data = sourceEntity.saveWithFullMetadata(level.registryAccess()).copy();
            data.putInt("x", move.destination().getX());
            data.putInt("y", move.destination().getY());
            data.putInt("z", move.destination().getZ());
            var decoded = net.minecraft.world.level.block.entity.BlockEntity.loadStatic(
                    move.destination(), move.state(), data, level.registryAccess());
            if (decoded == null || !decoded.getType().isValid(move.state())) return null;
            decoded.setLevel(level);
            refreshed.add(new BlockMove(move.source(), move.destination(), move.state(), sourceEntity, decoded));
        }
        return refreshed;
    }

    private static BlockPos pairedBlock(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            BlockPos other = pos.relative(ChestBlock.getConnectedDirection(state));
            if (!loaded(level, other)) return null;
            BlockState partner = level.getBlockState(other);
            if (partner.getBlock() == state.getBlock() && partner.getValue(ChestBlock.TYPE) != ChestType.SINGLE
                    && partner.getValue(ChestBlock.TYPE) != state.getValue(ChestBlock.TYPE)) return other;
            return null;
        }
        if (state.getBlock() instanceof net.minecraft.world.level.block.BedBlock) {
            BlockPos other = pos.relative(AbstractBedBlock.getConnectedDirection(state));
            if (!loaded(level, other)) return null;
            BlockState partner = level.getBlockState(other);
            if (partner.getBlock() == state.getBlock()
                    && partner.getValue(AbstractBedBlock.PART) != state.getValue(AbstractBedBlock.PART)) return other;
        }
        return null;
    }

    private static boolean safeBlockAtDestination(ServerLevel level, BlockMove move) {
        // Below source S becomes below destination S+1 after the uniform lift.
        return move.state().canSurvive(level, move.source());
    }

    private static boolean safeNeighborsAtSources(ServerLevel level, Set<BlockPos> plannedSources) {
        for (BlockPos source : plannedSources) {
            BlockState sourceState = level.getBlockState(source);
            boolean mushroomSource = sourceState.is(Blocks.RED_MUSHROOM) || sourceState.is(Blocks.BROWN_MUSHROOM);
            for (Direction direction : Direction.values()) {
                BlockPos neighborPos = source.relative(direction);
                if (plannedSources.contains(neighborPos)) continue;
                if (!loaded(level, neighborPos)) {
                    // Mushrooms have no horizontal support or attachment. An
                    // absent neighboring chunk cannot invalidate moving one.
                    if (mushroomSource) continue;
                    return false;
                }
                BlockState neighbor = level.getBlockState(neighborPos);
                if (!neighbor.isAir() && !neighbor.isCollisionShapeFullBlock(level, neighborPos)) {
                    // Chests stand independently and do not depend on a side
                    // support. Their partial collision shape must not pin nearby
                    // terrain or objects in place.
                    if (neighbor.getBlock() instanceof ChestBlock) continue;
                    // A neighboring plant cannot veto the whole terrain column
                    // when its support remains untouched. Hold the transaction
                    // only when it would remove that support or invalidate a
                    // block entity / already unsupported state.
                    if (neighbor.hasBlockEntity() || plannedSources.contains(neighborPos.below())
                            || !neighbor.canSurvive(level, neighborPos)) return false;
                }
            }
        }
        return true;
    }

    private static void updateMovedBlockNeighbors(ServerLevel level, BlockPos pos, Block sourceBlock) {
        if (sourceBlock != Blocks.RED_MUSHROOM && sourceBlock != Blocks.BROWN_MUSHROOM) {
            level.updateNeighborsAt(pos, sourceBlock);
            return;
        }

        // ServerLevel's vanilla updateNeighborsAt schedules callbacks that read
        // every adjacent position with Level.getBlockState, which can load an
        // absent chunk. Mushroom movement needs no generated neighbors, so
        // notify observers and other blocks only in already loaded chunks.
        for (Direction direction : net.minecraft.world.level.redstone.NeighborUpdater.UPDATE_ORDER) {
            BlockPos neighborPos = pos.relative(direction);
            LevelChunk neighborChunk = level.getChunkSource().getChunkNow(
                    neighborPos.getX() >> 4, neighborPos.getZ() >> 4);
            if (neighborChunk == null) continue;
            BlockState neighbor = neighborChunk.getBlockState(neighborPos);
            level.neighborChanged(neighbor, neighborPos, sourceBlock, null, false);
        }
    }

    private static List<Entity> entitiesToLift(ServerLevel level, List<BlockMove> moves, BlockPos first) {
        int minX = Math.min(first.getX(), moves.stream().mapToInt(m -> m.destination().getX()).min().orElse(first.getX()));
        int maxX = Math.max(first.getX(), moves.stream().mapToInt(m -> m.destination().getX()).max().orElse(first.getX()));
        int minZ = Math.min(first.getZ(), moves.stream().mapToInt(m -> m.destination().getZ()).min().orElse(first.getZ()));
        int maxZ = Math.max(first.getZ(), moves.stream().mapToInt(m -> m.destination().getZ()).max().orElse(first.getZ()));
        int minY = first.getY();
        int maxY = Math.max(first.getY() + 1, moves.stream().mapToInt(m -> m.destination().getY()).max().orElse(first.getY() + 1));
        AABB search = new AABB(minX, minY, minZ, maxX + 1.0, maxY + 2.0, maxZ + 1.0);
        List<Entity> candidates = level.getEntities(null, search);
        Set<Entity> affected = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        List<AABB> crushes = new ArrayList<>(moves.size() + 1);
        crushes.add(new AABB(first));
        for (BlockMove move : moves) crushes.add(new AABB(move.destination()));
        for (Entity entity : candidates) {
            AABB target = entity.getBoundingBox().move(UP);
            boolean touched = intersects(entity.getBoundingBox(), new AABB(first))
                    || crushes.stream().skip(1).anyMatch(box -> intersects(entity.getBoundingBox(), box));
            if (!touched) continue;
            Entity root = entity.getRootVehicle();
            root.getPassengersAndSelf().forEach(affected::add);
        }
        if (affected.size() > 256) return null;
        return new ArrayList<>(affected);
    }

    private static boolean safeEntityDestinations(ServerLevel level, List<Entity> entities, Set<BlockPos> sources,
                                                   Map<BlockPos, BlockState> futureBlocks, List<BlockMove> moves) {
        for (Entity entity : entities) {
            if (!entity.isAlive() || entity.isRemoved()) continue;
            AABB target = entity.getBoundingBox().move(UP);
            if (target.minY < level.getMinY() || target.maxY > level.getMaxY() + 1.0
                    || !level.getWorldBorder().isWithinBounds(target)) return false;
            int minX = net.minecraft.core.BlockPos.containing(target.minX, target.minY, target.minZ).getX();
            int maxX = net.minecraft.core.BlockPos.containing(target.maxX - 1.0e-7, target.maxY - 1.0e-7, target.maxZ - 1.0e-7).getX();
            int minY = net.minecraft.core.BlockPos.containing(target.minX, target.minY, target.minZ).getY();
            int maxY = net.minecraft.core.BlockPos.containing(target.maxX - 1.0e-7, target.maxY - 1.0e-7, target.maxZ - 1.0e-7).getY();
            int minZ = net.minecraft.core.BlockPos.containing(target.minX, target.minY, target.minZ).getZ();
            int maxZ = net.minecraft.core.BlockPos.containing(target.maxX - 1.0e-7, target.maxY - 1.0e-7, target.maxZ - 1.0e-7).getZ();
            long volume = (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
            if (volume > 4096) return false;
            CollisionContext context = CollisionContext.of(entity);
            for (int bx = minX; bx <= maxX; bx++) for (int by = minY; by <= maxY; by++) for (int bz = minZ; bz <= maxZ; bz++) {
                BlockPos pos = new BlockPos(bx, by, bz);
                if (!PistonChunkGuard.isLoaded(level, pos)) return false;
                BlockState future = futureState(level, pos, sources, futureBlocks);
                for (AABB shape : future.getCollisionShape(level, pos, context).toAabbs()) {
                    if (!intersects(shape.move(bx, by, bz), target)) continue;
                    // A boat seats its passenger's feet below its own hull. Keep
                    // that existing overlap with the uniformly lifted support,
                    // while still rejecting any new ceiling or side obstruction.
                    BlockPos previous = pos.below();
                    boolean existingSeatOverlap = entity.isPassenger()
                            && future.equals(level.getBlockState(previous))
                            && intersects(shape.move(bx, by - 1, bz), entity.getBoundingBox());
                    if (!existingSeatOverlap) return false;
                }
            }
        }
        return true;
    }

    private static BlockState futureState(ServerLevel level, BlockPos pos, Set<BlockPos> sources,
                                          Map<BlockPos, BlockState> futureBlocks) {
        BlockState replacement = futureBlocks.get(pos);
        if (replacement != null) return replacement;
        if (sources.contains(pos)) return Blocks.AIR.defaultBlockState();
        return level.getBlockState(pos);
    }

    private static boolean intersects(AABB left, AABB right) {
        return left.maxX > right.minX && left.minX < right.maxX
                && left.maxY > right.minY && left.minY < right.maxY
                && left.maxZ > right.minZ && left.minZ < right.maxZ;
    }

    private static boolean sameLoadedChunk(ServerLevel level, LevelChunk chunk, BlockPos pos) {
        return (pos.getX() >> 4) == chunk.getPos().x() && (pos.getZ() >> 4) == chunk.getPos().z()
                && level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == chunk;
    }

    private static boolean loaded(ServerLevel level, BlockPos pos) {
        return PistonChunkGuard.isLoaded(level, pos);
    }

    @SuppressWarnings("unchecked")
    private static List<ScheduledTick<Block>> pendingTicks(ServerLevel level, BlockPos pos) {
        return PistonBlockEntities.pendingTicks(level, pos);
    }

    private static void scheduleTicks(ServerLevel level, List<ScheduledTick<Block>> ticks) {
        for (ScheduledTick<Block> tick : ticks) {
            level.getBlockTicks().schedule(new ScheduledTick<>(tick.type(), tick.pos(),
                    Math.max(level.getGameTime() + 1, tick.triggerTick()), tick.priority(), tick.subTickOrder()));
        }
    }

    private static boolean isDisplaced(ServerLevel level, BlockPos pos) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return false;
        DisplacedPositions positions = ((AttachmentTarget)chunk).getAttached(DISPLACED);
        return positions != null && positions.positions.contains(pos.asLong());
    }

    static void clearDisplacedColumn(ServerLevel level, int x, int z) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null) return;
        DisplacedPositions positions = ((AttachmentTarget)chunk).getAttached(DISPLACED);
        if (positions != null && positions.positions.removeIf(encoded -> {
            BlockPos pos = BlockPos.of(encoded);
            return pos.getX() == x && pos.getZ() == z;
        })) chunk.markUnsaved();
    }

    /** Persists the actual moved positions with their chunks for safe later reversal. */
    private static void recordMoves(ServerLevel level, List<BlockMove> moves) {
        for (BlockMove move : moves) {
            LevelChunk sourceChunk = level.getChunkSource().getChunkNow(move.source().getX() >> 4, move.source().getZ() >> 4);
            if (sourceChunk != null) {
                DisplacedPositions positions = ((AttachmentTarget)sourceChunk)
                        .getAttachedOrCreate(DISPLACED, DisplacedPositions::new);
                if (positions.positions.remove(move.source().asLong())) sourceChunk.markUnsaved();
            }
        }
        // Remove the complete source set before inserting destinations: stacked
        // blocks have destinations that are also another move's source.
        for (BlockMove move : moves) {
            LevelChunk destinationChunk = level.getChunkSource().getChunkNow(
                    move.destination().getX() >> 4, move.destination().getZ() >> 4);
            if (destinationChunk != null) {
                DisplacedPositions positions = ((AttachmentTarget)destinationChunk)
                        .getAttachedOrCreate(DISPLACED, DisplacedPositions::new);
                if (positions.positions.add(move.destination().asLong())) destinationChunk.markUnsaved();
            }
        }
    }

    private static final class DisplacedPositions {
        final Set<Long> positions = new HashSet<>();
        DisplacedPositions() {}
        DisplacedPositions(List<Long> values) { positions.addAll(values); }
        List<Long> toList() { return positions.stream().sorted().toList(); }
    }
}
