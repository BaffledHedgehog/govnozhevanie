package dev.govnoshevanie2;

/** Six-face selection shared by moving blocks and the offline rule checks. */
public final class NeighborSelection {
    private NeighborSelection() {}

    public static int candidates(int hosts, int exposedHosts, boolean currentlyExposed) {
        int exposed = hosts & exposedHosts;
        return exposed != 0 ? exposed : currentlyExposed ? 0 : hosts;
    }

    /** Pick the ordinal set bit. Callers choose an ordinal uniformly in [0, bitCount). */
    public static int direction(int candidates, int ordinal) {
        if (ordinal < 0 || ordinal >= Integer.bitCount(candidates)) {
            throw new IllegalArgumentException("Neighbor ordinal outside candidate mask");
        }
        while (ordinal-- > 0) candidates &= candidates - 1;
        return Integer.numberOfTrailingZeros(candidates);
    }
}
