package dev.govnoshevanie2;

/** Exhaustive six-face cases; no server, world writes or Minecraft bootstrap required. */
public final class MovementRulesTest {
    private MovementRulesTest() {}

    public static void run() {
        int cases = 0;
        for (int hosts = 0; hosts < 64; hosts++) {
            for (int air = 0; air < 64; air++) {
                for (boolean exposed : new boolean[]{false, true}) {
                    int candidates = NeighborSelection.candidates(hosts, air, exposed);
                    require((candidates & ~hosts) == 0, "Selected a non-host neighbour");
                    int openHosts = hosts & air;
                    if (openHosts != 0) {
                        require(candidates == openHosts, "Ignored an exposed host");
                    } else if (exposed) {
                        require(candidates == 0, "An exposed ore buried itself");
                    } else {
                        require(candidates == hosts, "An underground ore cannot roam");
                    }
                    int seen = 0;
                    for (int ordinal = 0; ordinal < Integer.bitCount(candidates); ordinal++) {
                        int direction = NeighborSelection.direction(candidates, ordinal);
                        require(direction >= 0 && direction < 6, "Not a face neighbour");
                        int bit = 1 << direction;
                        require((bit & candidates) != 0 && (bit & seen) == 0,
                                "Uniform choices duplicated or skipped a neighbour");
                        seen |= bit;
                    }
                    require(seen == candidates, "Unreachable candidate");
                    cases++;
                }
            }
        }
        System.out.println("MovementRulesTest PASS: " + cases
                + " neighbourhoods; host-only movement, air preference, no burial, uniform choice.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
