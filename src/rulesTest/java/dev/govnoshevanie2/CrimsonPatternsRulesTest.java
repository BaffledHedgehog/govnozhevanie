package dev.govnoshevanie2;

import java.util.List;

final class CrimsonPatternsRulesTest {
    static void run() {
        require(CrimsonPatterns.STAR.size() == 11, "star vertices plus center");
        var origin = new CrimsonPatterns.Point(0, 0);
        require(CrimsonPatterns.STAR.getLast().equals(origin), "star center");
        for (int i = 0; i < 10; i += 2)
            require(Math.abs(CrimsonPatterns.STAR.get(i).distance(origin) - 10) < 1e-8, "outer star radius");
        for (int offset : CrimsonPatterns.ARC_OFFSETS) for (double distance : new double[]{1, 5, 10, 30}) {
            var arc = CrimsonPatterns.arc(origin, new CrimsonPatterns.Point(distance, 0), offset);
            require(arc.size() == 7, "seven circles per arc");
            for (int i = 1; i < arc.size(); i++) {
                double gap = arc.get(i).distance(arc.get(i - 1));
                require(gap > 0 && gap <= 2.5000001, "arc shrinks spacing without duplicate points");
            }
        }
        require(CrimsonPatterns.TENTACLE_COUNT == 5, "pattern two launches exactly five tentacles");
        for(double distance:new double[]{0,1,5,10,15,30,100})
            for(double bend:new double[]{-.3,0,.3}){
                var target=new CrimsonPatterns.Point(distance,0);
                var middle=new CrimsonPatterns.Point(distance*.5,distance*bend);
                var chain=CrimsonPatterns.tentacle(origin,middle,target);
                require(chain.size() == CrimsonPatterns.TENTACLE_CIRCLES, "eight spline circles per tentacle");
                require(chain.getFirst().distance(origin)<1e-8,"first circle stays at chosen start");
                if(distance<=15)require(chain.stream().anyMatch(p->p.distance(target)<2),"reachable player intersects at least one attack circle");
                for (int i = 1; i < chain.size(); i++)
                    require(chain.get(i).distance(chain.get(i-1))<=3.0001&&chain.get(i).distance(chain.get(i-1))>=2.5,
                            "arc-length sampling never jumps, loops or overlaps centers");
                if(bend==0)for(int i=0;i<chain.size();i++)require(Math.abs(chain.get(i).x()-i*3)<1e-7&&Math.abs(chain.get(i).z())<1e-7,
                        "straight spline has exact three-block spacing including continuation past target");
            }
        for (int arc = 0; arc < CrimsonPatterns.TENTACLE_COUNT; arc++) {
            int launchAge = 1 + arc * CrimsonPatterns.TENTACLE_LAUNCH_INTERVAL;
            int lastCircleAge = launchAge + (CrimsonPatterns.TENTACLE_CIRCLES - 1) * 2;
            require(lastCircleAge < launchAge + CrimsonPatterns.TENTACLE_LAUNCH_INTERVAL,
                    "each tentacle finishes before next launch");
        }
        for (int i = 0; i < 20; i++)
            require(CrimsonPatterns.triangleRadius(i) >= 1 && CrimsonPatterns.triangleRadius(i) <= 10, "nonzero contraction/expansion radius");
        var tentacle = CrimsonPatterns.tentacle(origin, new CrimsonPatterns.Point(5, 2), new CrimsonPatterns.Point(10, 0));
        require(CrimsonPatterns.consecutive(tentacle).size() == 7, "tentacle connects each adjacent circle once");
        var arcA = CrimsonPatterns.arc(origin, new CrimsonPatterns.Point(12, 0), 1);
        var arcB = CrimsonPatterns.arc(origin, new CrimsonPatterns.Point(12, 0), 4);
        require(CrimsonPatterns.consecutive(arcA).size() == 6, "each seven-circle arc has six adjacent lines");
        require(CrimsonPatterns.between(arcA, arcB).size() == 49, "neighboring arcs use full seven-by-seven cross grid");
        var pentagram = CrimsonPatterns.pentagram(origin, 6);
        require(pentagram.size() == 5, "radius-six pentagram has five edges");
        for (var edge : pentagram)
            require(Math.abs(edge.from().distance(origin) - 6) < 1e-8 && Math.abs(edge.to().distance(origin) - 6) < 1e-8,
                    "pentagram vertices lie on radius-six circle");
        require(CrimsonPatterns.complete(CrimsonPatterns.triangle(origin, .4, 0)).size() == 3,
                "each triangle completes all three edges");
        require(CrimsonPatterns.complete(List.of(new CrimsonPatterns.Point(-1.5, -1.5), new CrimsonPatterns.Point(1.5, -1.5),
                new CrimsonPatterns.Point(-1.5, 1.5), new CrimsonPatterns.Point(1.5, 1.5))).size() == 6,
                "four-point pattern completes all six edges");
        require(CrimsonPatterns.intersects(0, 1, 0, 2, 1.9, 6.9, -.1, 2.5, 8, .1), "hitbox edge and upper cylinder edge");
        require(!CrimsonPatterns.intersects(0, 1, 0, 2, 1.8, 2, 1.8, 2.4, 3, 2.4), "exclude square corners outside circle");
        require(!CrimsonPatterns.intersects(0, 1, 0, 2, -.3, 7.1, -.3, .3, 8, .3), "exclude above cylinder");
        System.out.println("CrimsonPatternsRulesTest PASS: star, spline/arc line geometry, complete cross grids, pentagram, triangle/square edges, and cylinder hitboxes.");
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
