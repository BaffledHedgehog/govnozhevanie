package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.block.PolymerBlockUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.fabricmc.fabric.api.networking.v1.context.PacketContextProvider;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** Restore native moving-block entities when the client's piston resolver rejects the server move. */
public final class PistonMotion {
    private static final ThreadLocal<Capture> CAPTURE = new ThreadLocal<>();
    private static final Map<ServerLevel, PendingRepairs> PENDING = new WeakHashMap<>();
    private static final Map<ServerLevel, LinkedHashMap<BlockPos, LinkedHashSet<ServerPlayer>>> INTERACTION_RESYNC = new WeakHashMap<>();
    private static final Map<ServerLevel, Map<BlockPos, Long>> ACTIVE_LODESTONE_MOVERS = new WeakHashMap<>();
    private static final Map<ServerLevel, LinkedHashMap<FinalCorrection, Long>> FINAL_CORRECTIONS = new WeakHashMap<>();
    private record FinalCorrection(ServerPlayer player, BlockPos pos) {}
    private static final int MAX_REPAIRED_MOVING_BLOCKS = 256;
    private static final int MAX_INTERACTION_RESYNC_POSITIONS = 128;
    private static final int ACTIVE_MOVER_TICKS = 8;

    private PistonMotion() {}

    public static void initialize() {
        ServerTickEvents.END_LEVEL_TICK.register(PistonMotion::flush);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            PENDING.clear();
            INTERACTION_RESYNC.clear();
            ACTIVE_LODESTONE_MOVERS.clear();
            FINAL_CORRECTIONS.clear();
        });
    }

    public static void begin(Level level, BlockPos pistonPos) {
        BlockState pistonState = level.getBlockState(pistonPos);
        CAPTURE.set(new Capture(level instanceof ServerLevel server ? server : null,
                pistonState, CAPTURE.get()));
    }

    /** Captures source states before vanilla mutates them, before its piston event is broadcast. */
    public static void prepare(ServerLevel level, List<BlockPos> moved) {
        Capture capture = CAPTURE.get();
        if (capture != null && capture.level == level && requiresClientRepair(level, moved)) {
            List<BlockPos> sources = moved.stream().map(BlockPos::immutable).toList();
            Map<BlockPos, BlockState> states = new HashMap<>();
            for (BlockPos source : sources) states.put(source, level.getBlockState(source));
            capture.sources = sources;
            capture.sourceStates = Map.copyOf(states);
        }

        // Lodestone's native push reaction differs from the server's pullable behavior.
        // Keep the existing small-push client alias before vanilla's ordinary block event.
        for (BlockPos pos : moved) {
            if (!level.getBlockState(pos).is(Blocks.LODESTONE)) continue;
            var packet = new ClientboundBlockUpdatePacket(pos, Content.PISTON_LODESTONE_VISUAL.defaultBlockState());
            for (var player : level.getChunkSource().chunkMap.getPlayers(
                    new ChunkPos(pos.getX() >> 4, pos.getZ() >> 4), false)) player.connection.send(packet);
        }
    }

    private static boolean requiresClientRepair(ServerLevel level, List<BlockPos> moved) {
        if (moved.size() > 12) return true;
        for (BlockPos pos : moved) {
            BlockState state = level.getBlockState(pos);
            if (state.hasBlockEntity() || state.is(Blocks.LODESTONE) || state.getBlock() instanceof TexturedBlock
                    && PolymerBlockUtils.getPolymerBlockState(state, null).hasBlockEntity()) return true;
        }
        return false;
    }

    /** Reuse one-block native motion and authoritative moved-state NBT for compact carriers too. */
    public static void finish(Level level, BlockPos pistonPos, Direction direction, boolean extending, boolean succeeded) {
        Capture capture = CAPTURE.get();
        if (capture == null) return;
        try {
            if (!succeeded || capture.level != level || capture.sources == null
                    || !(level instanceof ServerLevel server)) return;
            if (capture.sources.size() > MAX_REPAIRED_MOVING_BLOCKS) {
                trace("skipped oversized client reconstruction: " + capture.sources.size());
                return;
            }
            Capture operation = new Capture(server, capture.pistonState, null);
            operation.sources = List.copyOf(capture.sources);
            operation.sourceStates = Map.copyOf(capture.sourceStates);
            enqueue(server, new Repair(operation, direction, extending));
        } finally {
            if (capture.parent == null) CAPTURE.remove();
            else CAPTURE.set(capture.parent);
        }
    }

    private static void enqueue(ServerLevel level, Repair repair) {
        PendingRepairs pending = PENDING.computeIfAbsent(level, ignored -> new PendingRepairs());
        pending.operations.addLast(repair);
    }

    /** Repair this event before the next event can finish or replace its moving entities. */
    public static void afterBlockEvent(ServerLevel level) {
        PendingRepairs pending = PENDING.remove(level);
        if (pending != null) {
            for (Repair repair : pending.operations) {
                try {
                    reconstructClientMotion(level, repair.capture, repair.direction, repair.extending);
                } catch (RuntimeException exception) {
                    trace("failed client piston reconstruction: " + exception.getClass().getSimpleName());
                }
            }
        }
    }

    private static void flush(ServerLevel level) {
        // Fallback for moves started outside the ordinary native block-event queue.
        afterBlockEvent(level);
        LinkedHashMap<BlockPos, LinkedHashSet<ServerPlayer>> interactions = INTERACTION_RESYNC.remove(level);
        if (interactions != null) interactions.forEach((center, players) -> resyncMovingLodestones(level, center, players));
        var finalCorrections = FINAL_CORRECTIONS.get(level);
        if (finalCorrections != null) {
            long now = level.getGameTime();
            finalCorrections.entrySet().removeIf(entry -> {
                if (entry.getValue() > now) return false;
                var correction = entry.getKey();
                var viewer = correction.player;
                if (viewer.level() == level && viewer.connection.isAcceptingMessages()
                        && isLoaded(level, correction.pos)
                        && !(level.getBlockEntity(correction.pos) instanceof PistonMovingBlockEntity))
                    viewer.connection.send(blockUpdate(correction.pos, level.getBlockState(correction.pos), viewer));
                return true;
            });
            if (finalCorrections.isEmpty()) FINAL_CORRECTIONS.remove(level);
        }
    }

    /** Reassert active lodestone movers after a nearby player interaction's ordinary block updates. */
    public static void afterPlayerBlockInteraction(ServerPlayer player, BlockPos interactedPos) {
        if (!(player.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) return;
        Map<BlockPos, Long> active = ACTIVE_LODESTONE_MOVERS.get(level);
        if (active == null || active.isEmpty()) return;
        LinkedHashMap<BlockPos, LinkedHashSet<ServerPlayer>> positions = INTERACTION_RESYNC.computeIfAbsent(level, ignored -> new LinkedHashMap<>());
        BlockPos center = interactedPos.immutable();
        if (positions.containsKey(center) || positions.size() < MAX_INTERACTION_RESYNC_POSITIONS) {
            positions.computeIfAbsent(center, ignored -> new LinkedHashSet<>()).add(player);
        }
    }

    private static void resyncMovingLodestones(ServerLevel level, BlockPos center, Set<ServerPlayer> interactingPlayers) {
        Map<BlockPos, Long> active = ACTIVE_LODESTONE_MOVERS.get(level);
        if (active == null) return;
        long now = level.getGameTime();
        List<BlockPos> candidates = new ArrayList<>(7);
        candidates.add(center);
        for (Direction direction : Direction.values()) candidates.add(center.relative(direction));
        for (BlockPos pos : candidates) {
            Long expiresAt = active.get(pos);
            if (expiresAt == null || expiresAt < now) continue;
            // End the packet-only alias explicitly after both native motion and prediction
            // rollback have settled, including the vacated source position.
            var finals = FINAL_CORRECTIONS.computeIfAbsent(level, ignored -> new LinkedHashMap<>());
            for (var player : interactingPlayers) {
                var correction = new FinalCorrection(player, pos);
                if (finals.size() < MAX_REPAIRED_MOVING_BLOCKS * 2 || finals.containsKey(correction))
                    finals.putIfAbsent(correction, now + 4);
            }
            if (!isLoaded(level, pos) || !(level.getBlockEntity(pos) instanceof PistonMovingBlockEntity moving)
                    || !moving.getMovedState().is(Blocks.LODESTONE)) continue;
            for (ServerPlayer viewer : interactingPlayers) {
                if (viewer.level() != level) continue;
                BlockState wireMovedState = movingWireState(moving.getMovedState(), viewer);
                List<Packet<? super ClientGamePacketListener>> packets = new ArrayList<>(2);
                packets.add(blockUpdate(pos, level.getBlockState(pos), viewer));
                packets.add(ClientboundBlockEntityDataPacket.create(moving, (entity, registries) -> {
                    CompoundTag tag = entity.getUpdateTag(registries);
                    tag.put("blockState", NbtUtils.writeBlockState(wireMovedState));
                    return tag;
                }));
                viewer.connection.send(new ClientboundBundlePacket(packets));
            }
            trace("reasserted active lodestone mover after interaction at " + pos);
        }
    }

    private static void reconstructClientMotion(ServerLevel level, Capture capture,
            Direction pistonDirection, boolean extending) {
        Direction movement = extending ? pistonDirection : pistonDirection.getOpposite();
        Set<BlockPos> sourceSet = new HashSet<>(capture.sources);
        Set<BlockPos> destinations = new HashSet<>();
        Map<BlockPos, PistonMovingBlockEntity> movingEntities = new HashMap<>();
        Set<BlockPos> reconcile = new LinkedHashSet<>();
        for (BlockPos source : capture.sources) {
            BlockPos destination = source.relative(movement);
            BlockPos fakeBase = source.relative(movement.getOpposite());
            if (!isLoaded(level, destination) || !isLoaded(level, fakeBase)
                    || !(level.getBlockEntity(destination) instanceof PistonMovingBlockEntity movingEntity)) {
                trace("skipped reconstruction: missing loaded movement endpoint or server moving BE at " + destination);
                return;
            }
            movingEntities.put(destination, movingEntity);
            destinations.add(destination);
            reconcile.add(source);
            reconcile.add(destination);
            reconcile.add(fakeBase);
        }
        Map<BlockPos, Long> active = ACTIVE_LODESTONE_MOVERS.computeIfAbsent(level, ignored -> new HashMap<>());
        long expiresAt = level.getGameTime() + ACTIVE_MOVER_TICKS;
        active.entrySet().removeIf(entry -> entry.getValue() < level.getGameTime());
        for (BlockPos source : capture.sources) {
            if (capture.sourceStates.get(source).is(Blocks.LODESTONE)) {
                BlockPos destination = source.relative(movement).immutable();
                if (active.containsKey(destination) || active.size() < MAX_REPAIRED_MOVING_BLOCKS * 2)
                    active.put(destination, expiresAt);
                if (active.containsKey(source) || active.size() < MAX_REPAIRED_MOVING_BLOCKS * 2)
                    active.put(source, expiresAt);
            }
        }

        Set<ServerPlayer> viewers = new LinkedHashSet<>();
        for (BlockPos pos : reconcile) {
            ChunkPos chunk = new ChunkPos(pos.getX() >> 4, pos.getZ() >> 4);
            viewers.addAll(level.getChunkSource().chunkMap.getPlayers(chunk, false));
        }
        if (viewers.isEmpty()) return;

        List<BlockPos> farthestFirst = new ArrayList<>(capture.sources);
        farthestFirst.sort(Comparator.comparingLong((BlockPos pos) -> projection(pos, movement)).reversed()
                .thenComparing(Comparator.naturalOrder()));

        for (ServerPlayer viewer : viewers) {
            if (viewer.level() != level) continue;
            List<Packet<? super ClientGamePacketListener>> packets = new ArrayList<>(capture.sources.size() * 7
                    + reconcile.size() + 8);

            // Remove all originals first. Each later native event then sees one source only.
            for (BlockPos source : capture.sources) {
                packets.add(new ClientboundBlockUpdatePacket(source, Blocks.AIR.defaultBlockState()));
            }

            for (BlockPos source : farthestFirst) {
                BlockPos fakeBase = source.relative(movement.getOpposite());
                BlockPos destination = source.relative(movement);
                BlockState fakeBaseState = fakePistonState(capture, fakeBase, movement);
                Block baseBlock = fakeBaseState.getBlock();

                packets.add(blockUpdate(fakeBase, fakeBaseState, viewer));
                packets.add(blockUpdate(source, Blocks.STONE.defaultBlockState(), viewer));
                packets.add(blockUpdate(destination, Blocks.AIR.defaultBlockState(), viewer));
                packets.add(new ClientboundBlockEventPacket(fakeBase, baseBlock, 0,
                        movement.get3DDataValue()));
                PistonMovingBlockEntity movingEntity = movingEntities.get(destination);
                BlockState movedWireState = movingWireState(capture.sourceStates.get(source), viewer);
                packets.add(ClientboundBlockEntityDataPacket.create(movingEntity, (entity, registries) -> {
                    CompoundTag tag = entity.getUpdateTag(registries);
                    tag.put("blockState", NbtUtils.writeBlockState(movedWireState));
                    return tag;
                }));

                // The next, nearer source may occupy this position. It stays empty until then.
                BlockState restoredBase = sourceSet.contains(fakeBase)
                        ? Blocks.AIR.defaultBlockState() : level.getBlockState(fakeBase);
                packets.add(blockUpdate(fakeBase, restoredBase, viewer));
                BlockEntity restoredEntity = sourceSet.contains(fakeBase) ? null : level.getBlockEntity(fakeBase);
                if (restoredEntity != null) {
                    Packet<ClientGamePacketListener> update = restoredEntity.getUpdatePacket();
                    packets.add(update != null ? update : ClientboundBlockEntityDataPacket.create(restoredEntity));
                }
            }

            // Reconcile the complete native block state. Same-type property updates preserve
            // the client moving BE and update its cached block state.
            for (BlockPos pos : reconcile) {
                if (!isLoaded(level, pos)) continue;
                BlockState actualState = level.getBlockState(pos);
                packets.add(blockUpdate(pos, actualState, viewer));
            }
            viewer.connection.send(new ClientboundBundlePacket(packets));
        }

        trace("reconstructed native client piston motion: movingBlocks=" + capture.sources.size()
                + " viewers=" + viewers.size());
    }

    private static BlockState fakePistonState(Capture capture, BlockPos fakeBase, Direction movement) {
        Block block = Blocks.PISTON;
        if (capture.pistonState.getBlock() instanceof PistonBaseBlock) {
            block = capture.pistonState.getBlock();
        }
        return block.defaultBlockState().setValue(PistonBaseBlock.FACING, movement)
                .setValue(PistonBaseBlock.EXTENDED, false);
    }

    private static ClientboundBlockUpdatePacket blockUpdate(BlockPos pos, BlockState state, ServerPlayer player) {
        // Packet serialization owns the block-state mapping. Embedded moving-BE
        // NBT still uses wireState(), since it does not pass through that codec.
        return new ClientboundBlockUpdatePacket(pos, state == null ? Blocks.AIR.defaultBlockState() : state);
    }

    private static BlockState wireState(BlockState state, ServerPlayer player) {
        if (state == null) return Blocks.AIR.defaultBlockState();
        var context = ((PacketContextProvider) player.connection).getPacketContext();
        return PolymerBlockUtils.getPolymerBlockState(state, context);
    }

    private static BlockState movingWireState(BlockState state, ServerPlayer player) {
        return wireState(state.is(Blocks.LODESTONE) ? Content.PISTON_LODESTONE_VISUAL.defaultBlockState() : state, player);
    }

    private static long projection(BlockPos pos, Direction movement) {
        return (long) pos.getX() * movement.getStepX()
                + (long) pos.getY() * movement.getStepY()
                + (long) pos.getZ() * movement.getStepZ();
    }

    private static boolean isLoaded(ServerLevel level, BlockPos pos) {
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null;
    }

    private static void trace(String message) {
        if (Boolean.getBoolean("gv2.pistonTrace")) System.out.println("[piston-motion-sync] " + message);
    }

    private static final class Capture {
        private final ServerLevel level;
        private final BlockState pistonState;
        private final Capture parent;
        private List<BlockPos> sources;
        private Map<BlockPos, BlockState> sourceStates;

        private Capture(ServerLevel level, BlockState pistonState, Capture parent) {
            this.level = level;
            this.pistonState = pistonState;
            this.parent = parent;
        }
    }

    private record Repair(Capture capture, Direction direction, boolean extending) {}

    private static final class PendingRepairs {
        private final ArrayDeque<Repair> operations = new ArrayDeque<>();
    }
}
