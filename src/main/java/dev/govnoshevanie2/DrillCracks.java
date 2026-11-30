package dev.govnoshevanie2;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;

/** Bounded native crack visuals managed by one active drill per natural ore patch. */
final class DrillCracks {
    private static final Map<ServerLevel, ArrayDeque<ClearTask>> CLEARS = new IdentityHashMap<>();
    private static int nextBreakerId = -2;

    static {
        ServerTickEvents.END_LEVEL_TICK.register(DrillCracks::flushClears);
        ServerLevelEvents.UNLOAD.register((server, level) -> CLEARS.remove(level));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> CLEARS.clear());
    }

    private final Map<Long, ChunkVisual> chunks = new HashMap<>();
    private long patch = Long.MIN_VALUE;
    private long ownerPosition;
    private int stage = -2;
    private boolean paused, removed;

    void bind(BlockPos owner) { ownerPosition = owner.asLong(); }
    boolean hasVisual() { return !chunks.isEmpty(); }

    /** Return ticks until a stage change, or one while a bounded packet batch remains. */
    int update(ServerLevel level, long patchKey, LongArrayList positions, long credit, long remainder,
               int rate, int hardnessMilli) {
        if (removed) return Integer.MAX_VALUE;
        if (patch != patchKey) {
            if (!chunks.isEmpty()) {
                enqueueClear(level, true);
                patch = patchKey;
                chunks.clear();
                buildGroups(positions);
                paused = true;
            } else {
                patch = patchKey;
                buildGroups(positions);
            }
            stage = -2;
        }
        if (paused) return 1;

        int nextStage = stageFor(credit);
        if (nextStage != stage) {
            stage = nextStage;
            for (ChunkVisual chunk : chunks.values()) {
                chunk.stageIndex = 0;
                chunk.stageViewerIndex = 0;
            }
        }

        int allowance = 256;
        boolean pending = false;
        for (ChunkVisual chunk : chunks.values()) {
            refreshViewers(level, chunk);
            if (chunk.currentViewers.isEmpty()) chunk.stageIndex = chunk.positions.size();
            while (allowance > 0 && chunk.stageIndex < chunk.positions.size()) {
                long block = chunk.positions.getLong(chunk.stageIndex);
                int id = chunk.breakerIds.getInt(chunk.stageIndex);
                BlockPos pos = BlockPos.of(block);
                while (allowance > 0 && chunk.stageViewerIndex < chunk.currentViewers.size()) {
                    ServerPlayer player = chunk.currentViewers.get(chunk.stageViewerIndex);
                    if (near(player, pos)) {
                        if (!send(level, player, id, pos, stage)) { allowance = 0; break; }
                        allowance--;
                    }
                    chunk.stageViewerIndex++;
                }
                if (chunk.stageViewerIndex >= chunk.currentViewers.size()) {
                    chunk.stageIndex++;
                    chunk.stageViewerIndex = 0;
                }
            }
            if (chunk.stageIndex < chunk.positions.size()) pending = true;

            if (allowance > 0) {
                var iterator = chunk.joins.entrySet().iterator();
                while (allowance > 0 && iterator.hasNext()) {
                    var entry = iterator.next();
                    ServerPlayer player = find(chunk.currentViewers, entry.getKey());
                    if (player == null) { iterator.remove(); continue; }
                    int index = entry.getValue();
                    while (allowance > 0 && index < chunk.positions.size()) {
                        long block = chunk.positions.getLong(index);
                        BlockPos pos = BlockPos.of(block);
                        if (near(player, pos)) {
                            if (!send(level, player, chunk.breakerIds.getInt(index), pos, stage)) { allowance = 0; break; }
                            allowance--;
                        }
                        index++;
                    }
                    if (index >= chunk.positions.size()) iterator.remove();
                    else { entry.setValue(index); pending = true; }
                }
            } else if (!chunk.joins.isEmpty()) pending = true;
        }
        return pending ? 1 : delayToNextStage(credit, remainder, rate, hardnessMilli);
    }

    void cycleComplete(ServerLevel level) {
        if (!chunks.isEmpty() && !paused) enqueueClear(level, true);
        stage = -2;
        paused = !chunks.isEmpty();
    }

    void reset(ServerLevel level) {
        if (!chunks.isEmpty()) enqueueClear(level, false);
        chunks.clear();
        patch = Long.MIN_VALUE;
        stage = -2;
        paused = false;
    }

    void remove(ServerLevel level) {
        removed = true;
        reset(level);
    }

    private void enqueueClear(ServerLevel level, boolean resume) {
        CLEARS.computeIfAbsent(level, ignored -> new ArrayDeque<>())
                .addLast(new ClearTask(this, patch, new ArrayList<>(chunks.values()), resume));
    }

    private void buildGroups(LongArrayList positions) {
        for (int i = 0; i < positions.size(); i++) {
            long block = positions.getLong(i);
            BlockPos pos = BlockPos.of(block);
            long key = ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4);
            chunks.computeIfAbsent(key, ChunkVisual::new).add(block);
        }
    }

    private static int stageFor(long credit) {
        if (credit >= DrillProductionData.WORK_PER_ROLL) return 9;
        return (int)(Math.max(0, credit) * 10 / DrillProductionData.WORK_PER_ROLL);
    }

    private static int delayToNextStage(long credit, long remainder, int rate, int hardnessMilli) {
        long work = Math.max(0, credit);
        long boundary = work >= DrillProductionData.WORK_PER_ROLL
                ? DrillProductionData.WORK_PER_ROLL
                : ((work / DrillProductionData.WORK_PER_ROLL) * DrillProductionData.WORK_PER_ROLL)
                    + ((work % DrillProductionData.WORK_PER_ROLL) * 10 / DrillProductionData.WORK_PER_ROLL + 1)
                    * DrillProductionData.WORK_PER_ROLL / 10;
        long delay = DrillWorkRate.ticksUntilWork(boundary, work, remainder, rate, hardnessMilli);
        return (int)Math.max(1, Math.min(Integer.MAX_VALUE, delay));
    }

    private static void refreshViewers(ServerLevel level, ChunkVisual chunk) {
        loadViewers(level, chunk);
        chunk.currentIds.clear();
        for (ServerPlayer player : chunk.currentViewers) {
            UUID id = player.getUUID();
            chunk.currentIds.add(id);
            if (chunk.previousViewers.add(id) && chunk.stageIndex != 0)
                chunk.joins.put(id, 0);
        }
        chunk.previousViewers.retainAll(chunk.currentIds);
        chunk.joins.keySet().retainAll(chunk.currentIds);
    }

    private static void loadViewers(ServerLevel level, ChunkVisual chunk) {
        chunk.currentViewers.clear();
        for (ServerPlayer player : level.getChunkSource().chunkMap.getPlayers(
                chunk.chunkPos, false)) {
            double dx = Math.max(chunk.minX - player.getX(), Math.max(0, player.getX() - chunk.maxX));
            double dy = Math.max(chunk.minY - player.getY(), Math.max(0, player.getY() - chunk.maxY));
            double dz = Math.max(chunk.minZ - player.getZ(), Math.max(0, player.getZ() - chunk.maxZ));
            if (dx * dx + dy * dy + dz * dz <= 1024) chunk.currentViewers.add(player);
        }
    }

    private static ServerPlayer find(ArrayList<ServerPlayer> players, UUID id) {
        for (ServerPlayer player : players) if (player.getUUID().equals(id)) return player;
        return null;
    }

    private static boolean near(ServerPlayer player, BlockPos pos) {
        return player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 1024.0;
    }

    private static boolean send(ServerLevel level, ServerPlayer player, int id, BlockPos pos, int stage) {
        if (!MachineWorkBudget.claimVisual(level)) return false;
        player.connection.send(new ClientboundBlockDestructionPacket(id, pos, stage));
        return true;
    }

    static int allocateBreakerId() {
        int result = nextBreakerId--;
        if (nextBreakerId == -1 || nextBreakerId >= 0) nextBreakerId = -2;
        return result;
    }

    private static void flushClears(ServerLevel level) {
        ArrayDeque<ClearTask> queue = CLEARS.get(level);
        if (queue == null || queue.isEmpty()) return;
        int allowance = 256;
        while (allowance > 0 && !queue.isEmpty()) {
            ClearTask task = queue.peekFirst();
            int sent = task.sendBatch(level, allowance);
            allowance -= sent;
            if (task.complete()) {
                queue.removeFirst();
                task.finished(level);
            } else if (sent == 0) break;
        }
        if (queue.isEmpty()) CLEARS.remove(level);
    }

    private static final class ChunkVisual {
        private final ChunkPos chunkPos;
        private double minX=Double.POSITIVE_INFINITY, minY=Double.POSITIVE_INFINITY, minZ=Double.POSITIVE_INFINITY;
        private double maxX=Double.NEGATIVE_INFINITY, maxY=Double.NEGATIVE_INFINITY, maxZ=Double.NEGATIVE_INFINITY;
        private final LongArrayList positions = new LongArrayList();
        private final IntArrayList breakerIds = new IntArrayList();
        private final ArrayList<ServerPlayer> currentViewers = new ArrayList<>();
        private final HashSet<UUID> currentIds = new HashSet<>();
        private final HashSet<UUID> previousViewers = new HashSet<>();
        private final Map<UUID, Integer> joins = new HashMap<>();
        private int stageIndex, stageViewerIndex;
        private ChunkVisual(long key) { chunkPos = ChunkPos.unpack(key); }
        private void add(long block) {
            positions.add(block); breakerIds.add(allocateBreakerId());
            var pos = BlockPos.of(block);
            minX=Math.min(minX,pos.getX()+.5); maxX=Math.max(maxX,pos.getX()+.5);
            minY=Math.min(minY,pos.getY()+.5); maxY=Math.max(maxY,pos.getY()+.5);
            minZ=Math.min(minZ,pos.getZ()+.5); maxZ=Math.max(maxZ,pos.getZ()+.5);
        }
    }

    private static final class ClearTask {
        private final DrillCracks owner;
        private final long patch;
        private final ArrayList<ChunkVisual> chunks;
        private final boolean resume;
        private int chunkIndex, posIndex, viewerIndex;

        private ClearTask(DrillCracks owner, long patch, ArrayList<ChunkVisual> chunks, boolean resume) {
            this.owner = owner; this.patch = patch; this.chunks = chunks; this.resume = resume;
        }

        private int sendBatch(ServerLevel level, int allowance) {
            int sent = 0;
            ChunkVisual loadedChunk = null;
            while (sent < allowance && chunkIndex < chunks.size()) {
                ChunkVisual chunk = chunks.get(chunkIndex);
                if (loadedChunk != chunk) { loadViewers(level, chunk); loadedChunk = chunk; }
                if (chunk.currentViewers.isEmpty()) { chunkIndex++; posIndex = viewerIndex = 0; continue; }
                if (posIndex >= chunk.positions.size()) { chunkIndex++; posIndex = viewerIndex = 0; continue; }
                long block = chunk.positions.getLong(posIndex);
                BlockPos pos = BlockPos.of(block);
                while (sent < allowance && viewerIndex < chunk.currentViewers.size()) {
                    ServerPlayer player = chunk.currentViewers.get(viewerIndex);
                    if (near(player, pos)) {
                        if (!send(level, player, chunk.breakerIds.getInt(posIndex), pos, -1)) return sent;
                        sent++;
                    }
                    viewerIndex++;
                }
                if (viewerIndex >= chunk.currentViewers.size()) { viewerIndex = 0; posIndex++; }
            }
            return sent;
        }

        private boolean complete() { return chunkIndex >= chunks.size(); }

        private void finished(ServerLevel level) {
            if (resume && !owner.removed) {
                owner.paused = false;
                owner.stage = -2;
                level.scheduleTick(BlockPos.of(owner.ownerPosition), Content.LIVING_DRILL, 1);
            }
        }
    }
}
