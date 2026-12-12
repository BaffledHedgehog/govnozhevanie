package dev.govnoshevanie2;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Arrays;

/** Collapse unrestricted copper once at rebuild; solve only the remaining grate bottlenecks. */
final class CopperPower {
    final Long2IntOpenHashMap vertices = new Long2IntOpenHashMap();
    private final CopperFlow flow;
    private final long[] rods;
    private final long[] bridgeEndpoints;
    private final int[] bridgeLinks;
    private final boolean[] bridgeUsage;
    private final int[] supplied, consumed, oldSupply, oldConsumption, cachedVoltage, cachedContactVoltage;
    private final long[] cachedEpoch, cachedContactEpoch;
    private long epoch = 1, contactEpoch = 1;
    private boolean first = true;

    CopperPower(CopperNetworks.Network network, CopperNetworks.Component component) {
        vertices.defaultReturnValue(-1);
        var capacities = new IntArrayList();
        var queue = new LongArrayFIFOQueue();
        for (long seed : component.nodes) {
            if (vertices.containsKey(seed) || limited(network.stateAt(BlockPos.of(seed)))) continue;
            int region = capacities.size(); capacities.add(CopperFlow.UNLIMITED);
            vertices.put(seed, region); queue.enqueue(seed);
            while (!queue.isEmpty()) {
                long at = queue.dequeueLong(); var neighbors = component.links.get(at);
                if (neighbors == null) continue;
                for (long next : neighbors) {
                    if (LaserExchangers.peer(network.level, at) == next) continue;
                    if (vertices.containsKey(next) || limited(network.stateAt(BlockPos.of(next)))) continue;
                    vertices.put(next, region); queue.enqueue(next);
                }
            }
        }
        for (long pos : component.nodes) if (!vertices.containsKey(pos)) {
            vertices.put(pos, capacities.size()); capacities.add(1);
        }
        var unique = new LongOpenHashSet(); var bridgePairs = new LongOpenHashSet();
        var links = new ArrayList<int[]>(); var linkBridges = new IntArrayList(); var bridgePositions = new LongArrayList();
        for (var entry : component.links.long2ObjectEntrySet()) {
            long packed = entry.getLongKey(); int from = vertices.get(packed);
            for (long next : entry.getValue()) {
                int to = vertices.get(next);
                if (from == to) continue;
                if (LaserExchangers.peer(network.level, packed) == next) {
                    long low = Math.min(packed, next);
                    if (bridgePairs.add(low)) {
                        int id = bridgePositions.size() / 2;
                        bridgePositions.add(packed); bridgePositions.add(next);
                        links.add(new int[]{from, to}); linkBridges.add(id);
                    }
                    continue;
                }
                long edge = ((long)Math.min(from, to) << 32) | Math.max(from, to);
                if (unique.add(edge)) { links.add(new int[]{from, to}); linkBridges.add(-1); }
            }
        }
        bridgeEndpoints = bridgePositions.toLongArray(); bridgeLinks = new int[bridgeEndpoints.length / 2];
        for (int i = 0; i < bridgeLinks.length; i++) bridgeLinks[i] = i;
        bridgeUsage = new boolean[bridgeLinks.length];
        int count = capacities.size();
        var sourceTargets = new ArrayList<int[]>();
        // Every conductor region can receive a persisted piston pulse.
        for (int i = 0; i < count; i++) sourceTargets.add(new int[]{i});
        var rodPositions = new LongArrayList();
        for (var port : component.endpoints.long2IntEntrySet()) {
            if ((port.getIntValue() & CopperNetworks.ROD) == 0) continue;
            var targets = new IntArrayList(); var pos = BlockPos.of(port.getLongKey());
            if (vertices.containsKey(port.getLongKey())) targets.add(vertices.get(port.getLongKey()));
            for (var direction : Direction.values()) {
                long neighbor = pos.relative(direction).asLong();
                if (vertices.containsKey(neighbor) && network.contact(neighbor, pos.asLong(), direction.getOpposite())) {
                    int vertex = vertices.get(neighbor);
                    if (!targets.contains(vertex)) targets.add(vertex);
                }
            }
            if (!targets.isEmpty()) { sourceTargets.add(targets.toIntArray()); rodPositions.add(port.getLongKey()); }
        }
        rods = rodPositions.toLongArray();
        supplied = new int[sourceTargets.size()]; consumed = new int[count];
        oldSupply = new int[supplied.length]; oldConsumption = new int[count];
        cachedVoltage = new int[count]; cachedEpoch = new long[count];
        cachedContactVoltage = new int[count]; cachedContactEpoch = new long[count];
        flow = new CopperFlow(capacities.toIntArray(), links.toArray(int[][]::new), sourceTargets.toArray(int[][]::new),
                linkBridges.toIntArray(), bridgeLinks.length);
        flow.reset(supplied);
    }

    private static boolean limited(BlockState state) { return state != null && CopperContacts.capacity(state) == 1; }

    void begin(CopperNetworks.Component component) {
        Arrays.fill(supplied, 0); Arrays.fill(consumed, 0);
        for (var pulse : component.pulses) {
            int vertex = vertices.get(pulse.anchor());
            if (vertex >= 0) supplied[vertex] = (int)Math.min(CopperFlow.UNLIMITED, (long)supplied[vertex] + pulse.power());
        }
        for (int i = 0; i < rods.length; i++) {
            if ((component.endpoints.get(rods[i]) & CopperNetworks.POWERED) != 0)
                supplied[consumed.length + i] = 1000;
        }
        flow.reset(supplied);
        contactEpoch++;
    }

    boolean reserve(long core) { return reserve(core, 50); }
    int available(long conductor) { return flow.available(vertices.get(conductor), CopperFlow.UNLIMITED); }
    int bridgeCount() { return bridgeLinks.length; }
    long bridgeFirst(int id) { return bridgeEndpoints[id * 2]; }
    long bridgeSecond(int id) { return bridgeEndpoints[id * 2 + 1]; }
    boolean[] snapshotBridgeUsage() {
        for (int i = 0; i < bridgeUsage.length; i++) bridgeUsage[i] = flow.bridgeUsed(i);
        return bridgeUsage;
    }
    boolean reserve(long consumer, int amount) { return flow.reserve(vertices.get(consumer), amount); }
    void cancel() { flow.cancel(); }
    void consumed(long core) { consumed(core, 50); }
    void consumed(long consumer, int amount) { consumed[vertices.get(consumer)] += amount; }

    boolean finish() {
        if (!first && Arrays.equals(supplied, oldSupply) && Arrays.equals(consumed, oldConsumption)) return false;
        first = false; epoch++;
        System.arraycopy(supplied, 0, oldSupply, 0, supplied.length);
        System.arraycopy(consumed, 0, oldConsumption, 0, consumed.length);
        return true;
    }

    int voltage(long pos) {
        int vertex = vertices.get(pos);
        if (vertex < 0) return 0;
        if (cachedEpoch[vertex] != epoch) {
            cachedVoltage[vertex] = flow.available(vertex, CopperFlow.UNLIMITED);
            cachedEpoch[vertex] = epoch;
        }
        return cachedVoltage[vertex];
    }

    int contactVoltage(long pos) {
        int vertex = vertices.get(pos);
        if (vertex < 0) return 0;
        if (cachedContactEpoch[vertex] != contactEpoch) {
            cachedContactVoltage[vertex] = flow.availableAtContact(vertex, CopperFlow.UNLIMITED);
            cachedContactEpoch[vertex] = contactEpoch;
        }
        return cachedContactVoltage[vertex];
    }
}
