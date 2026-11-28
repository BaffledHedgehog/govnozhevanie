package dev.govnoshevanie2;

final class CrimsonPatternsRulesTest {
    static void run() {
        require(CrimsonPatterns.STAR.size() == 11, "star vertices plus center");
        var origin = new CrimsonPatterns.Point(0, 0);
        require(CrimsonPatterns.STAR.getLast().equals(origin), "star center");
        for (int i = 0; i < 10; i += 2)
            require(Math.abs(CrimsonPatterns.STAR.get(i).distance(origin) - 10) < 1e-8, "outer star radius");
        for (int hit = 2; hit <= 7; hit++) for (boolean clockwise : new boolean[]{true, false}) {
            var target = new CrimsonPatterns.Point(hit * 2, 1);
            var chain = CrimsonPatterns.curvedChain(origin, target, hit, clockwise);
            require(chain.size() == 8, "eight chain vertices");
            require(chain.get(hit).distance(target) < 1e-7, "curved chain must hit its predicted target");
            for (int i = 1; i < chain.size(); i++)
                require(Math.abs(chain.get(i).distance(chain.get(i - 1)) - 3) < 1e-7, "fixed three-block step");
        }
        for (int offset : CrimsonPatterns.ARC_OFFSETS) for (double distance : new double[]{1, 5, 10, 30}) {
            var arc = CrimsonPatterns.arc(origin, new CrimsonPatterns.Point(distance, 0), offset);
            require(arc.size() == 7, "seven circles per arc");
            for (int i = 1; i < arc.size(); i++) {
                double gap = arc.get(i).distance(arc.get(i - 1));
                require(gap > 0 && gap <= 2.5000001, "arc shrinks spacing without duplicate points");
            }
        }
        for (int i = 0; i < 20; i++)
            require(CrimsonPatterns.triangleRadius(i) >= 1 && CrimsonPatterns.triangleRadius(i) <= 10, "nonzero contraction/expansion radius");
        require(CrimsonPatterns.intersects(0, 1, 0, 2, 1.9, 6.9, -.1, 2.5, 8, .1), "hitbox edge and upper cylinder edge");
        require(!CrimsonPatterns.intersects(0, 1, 0, 2, 1.8, 2, 1.8, 2.4, 3, 2.4), "exclude square corners outside circle");
        require(!CrimsonPatterns.intersects(0, 1, 0, 2, -.3, 7.1, -.3, .3, 8, .3), "exclude above cylinder");
        System.out.println("CrimsonPatternsRulesTest PASS: star, exact curved target, fixed steps, compressed arcs, triangle radii and cylinder hitboxes.");
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
