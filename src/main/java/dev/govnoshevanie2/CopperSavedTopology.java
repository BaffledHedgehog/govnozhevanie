package dev.govnoshevanie2;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.function.LongConsumer;
import java.util.function.LongUnaryOperator;

/** Validates cached topology before it is permitted to acquire native chunk tickets. */
final class CopperSavedTopology {
    private final CopperData data;
    private final LongUnaryOperator peer;
    private final LongConsumer retained;
    private final Long2ObjectOpenHashMap<CopperData.Node> keep = new Long2ObjectOpenHashMap<>();
    private final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
    private final LongOpenHashSet queued = new LongOpenHashSet();

    CopperSavedTopology(CopperData data, LongUnaryOperator peer, LongConsumer retained) {
        this.data = data;
        this.peer = peer;
        this.retained = retained;
        if (!data.tickets.isEmpty()) { data.tickets.clear(); data.setDirty(); }
        for (long position : data.heartNodes) seed(position);
    }

    void seed(long position) {
        if (queued.add(position)) queue.enqueue(position);
    }

    void changed(long position, CopperData.Node node) {
        if (keep.containsKey(position)) {
            if (node == null) keep.remove(position);
            else keep.put(position, node);
        }
    }

    boolean step(int budget) {
        for (int work = 0; work < budget && !queue.isEmpty(); work++) {
            long packed = queue.dequeueLong();
            var node = data.nodes.get(packed);
            if (node == null) continue;
            keep.put(packed, node);
            retained.accept(packed);
            var position = BlockPos.of(packed);
            for (var direction : Direction.values()) {
                long next = position.relative(direction).asLong();
                var other = data.nodes.get(next);
                if (other == null) continue;
                // Legacy records did not retain block states. Keep their adjacent
                // topology conservatively; the ordinary native rebuild validates it.
                if (node.state() == null || other.state() == null
                        || CopperContacts.faceContact(node.state(), direction, other.state(), direction.getOpposite()))
                    seed(next);
            }
            long linked = peer.applyAsLong(packed);
            if (linked != Long.MIN_VALUE && data.nodes.containsKey(linked)) seed(linked);
        }
        if (!queue.isEmpty()) return false;
        // Swap the rebuildable cache instead of walking millions of orphan entries
        // on a tick, or allocating another index/set for each of those entries.
        boolean changed = data.nodes.size() != keep.size();
        data.nodes = keep;
        data.heartNodes.retainAll(keep.keySet());
        if (changed) data.setDirty();
        return true;
    }
}
