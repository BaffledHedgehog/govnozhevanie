package dev.govnoshevanie2;

import java.util.Arrays;

/** Residual flow on the compressed circuit. Only grates have finite vertex capacity. */
final class CopperFlow {
    static final int UNLIMITED = Integer.MAX_VALUE / 4;
    private final int[] head, to, next, initial, residual, snapshot, querySnapshot, sourceEdges, parent, queue;
    private final int[] bridgeFirstEdge, bridgeSecondEdge;
    private final int bridgeCount;
    private int[] contactSupplied;
    private final int source;
    private int edgeCount;

    CopperFlow(int[] capacities, int[][] links, int[][] sources) {
        this(capacities, links, sources, noBridges(links.length), 0);
    }

    private static int[] noBridges(int count) { int[] result = new int[count]; Arrays.fill(result, -1); return result; }

    CopperFlow(int[] capacities, int[][] links, int[][] sources, int[] bridgeLinks, int bridgeCount) {
        int vertices = capacities.length;
        source = vertices * 2 + sources.length;
        int count = source + 1;
        head = new int[count]; Arrays.fill(head, -1);
        int edges = (vertices + links.length * 2 + sources.length
                + Arrays.stream(sources).mapToInt(a -> a.length).sum()) * 2;
        to = new int[edges]; next = new int[edges]; initial = new int[edges];
        residual = new int[edges]; snapshot = new int[edges];
        querySnapshot = new int[edges];
        bridgeFirstEdge = new int[bridgeCount]; bridgeSecondEdge = new int[bridgeCount];
        Arrays.fill(bridgeFirstEdge, -1); Arrays.fill(bridgeSecondEdge, -1); this.bridgeCount = bridgeCount;
        parent = new int[count]; queue = new int[count]; sourceEdges = new int[sources.length];
        for (int i = 0; i < vertices; i++) edge(i * 2, i * 2 + 1, capacities[i]);
        for (int i = 0; i < links.length; i++) {
            int first = edge(linkFrom(links[i]) * 2 + 1, linkTo(links[i]) * 2, UNLIMITED);
            int second = edge(linkTo(links[i]) * 2 + 1, linkFrom(links[i]) * 2, UNLIMITED);
            if (bridgeLinks[i] >= 0) {
                bridgeFirstEdge[bridgeLinks[i]] = first; bridgeSecondEdge[bridgeLinks[i]] = second;
            }
        }
        for (int i = 0; i < sources.length; i++) {
            int point = vertices * 2 + i;
            sourceEdges[i] = edge(source, point, 0);
            for (int vertex : sources[i]) edge(point, vertex * 2, UNLIMITED);
        }
    }

    private static int linkFrom(int[] link) { return link[0]; }
    private static int linkTo(int[] link) { return link[1]; }

    boolean bridgeUsed(int id) {
        if (id < 0 || id >= bridgeCount) return false;
        int first = bridgeFirstEdge[id], second = bridgeSecondEdge[id];
        return first >= 0 && (residual[first ^ 1] > 0 || residual[second ^ 1] > 0);
    }

    private int edge(int from, int target, int capacity) {
        int index = edgeCount;
        to[edgeCount] = target; initial[edgeCount] = capacity;
        next[edgeCount] = head[from]; head[from] = edgeCount++;
        to[edgeCount] = from; next[edgeCount] = head[target]; head[target] = edgeCount++;
        return index;
    }

    void reset(int[] supplied) {
        contactSupplied = supplied;
        System.arraycopy(initial, 0, residual, 0, edgeCount);
        for (int i = 0; i < sourceEdges.length; i++) residual[sourceEdges[i]] = Math.min(UNLIMITED, supplied[i]);
    }

    int available(int vertex, int limit) {
        System.arraycopy(residual, 0, querySnapshot, 0, edgeCount);
        int delivered = deliver(vertex, limit);
        System.arraycopy(querySnapshot, 0, residual, 0, edgeCount);
        return delivered;
    }

    int availableAtContact(int vertex, int limit) {
        System.arraycopy(residual, 0, querySnapshot, 0, edgeCount);
        System.arraycopy(initial, 0, residual, 0, edgeCount);
        for (int i = 0; i < sourceEdges.length; i++)
            residual[sourceEdges[i]] = Math.min(UNLIMITED, contactSupplied[i]);
        int delivered = deliver(vertex, limit);
        System.arraycopy(querySnapshot, 0, residual, 0, edgeCount);
        return delivered;
    }

    boolean reserve(int vertex, int amount) {
        save();
        if (deliver(vertex, amount) == amount) return true;
        cancel(); return false;
    }

    private void save() { System.arraycopy(residual, 0, snapshot, 0, edgeCount); }
    void cancel() { System.arraycopy(snapshot, 0, residual, 0, edgeCount); }

    private int deliver(int vertex, int limit) {
        int sink = vertex * 2 + 1, total = 0;
        while (total < limit) {
            Arrays.fill(parent, -1);
            int read = 0, write = 0; queue[write++] = source; parent[source] = -2;
            while (read < write && parent[sink] < 0) {
                int at = queue[read++];
                for (int edge = head[at]; edge >= 0; edge = next[edge]) {
                    int target = to[edge];
                    if (residual[edge] <= 0 || parent[target] != -1) continue;
                    parent[target] = edge; queue[write++] = target;
                    if (target == sink) break;
                }
            }
            if (parent[sink] < 0) break;
            int amount = limit - total;
            for (int at = sink; at != source; at = to[parent[at] ^ 1]) amount = Math.min(amount, residual[parent[at]]);
            for (int at = sink; at != source; at = to[parent[at] ^ 1]) {
                int edge = parent[at]; residual[edge] -= amount; residual[edge ^ 1] += amount;
            }
            total += amount;
        }
        return total;
    }
}
