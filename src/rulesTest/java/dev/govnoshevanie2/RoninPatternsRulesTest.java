package dev.govnoshevanie2;

final class RoninPatternsRulesTest {
    static void run() {
        require(RoninPatterns.SEGMENT_COUNT == 100 && RoninPatterns.ATTACK_TICKS == 100,
                "storm emits one hundred segments over one hundred ticks");
        int previous = -1;
        for (int i = 0; i < RoninPatterns.SEGMENT_COUNT; i++) {
            int age = RoninPatterns.emissionAge(i);
            require(age > previous && age < 100, "unique emission ages fit attack window");
            if (i > 0) require(age - previous == 1, "emission cadence is exactly one tick");
            previous = age;
            require(RoninPatterns.sweepStartAge(i) == age + 17, "sixteen warning ticks and one spawn tick precede the flight");
            require(RoninPatterns.sweepProgress(age + 16, i) == -1, "no sweep during warning");
            require(Math.abs(RoninPatterns.sweepProgress(age + 17, i) - 1.0 / 3) < 1e-12,
                    "three tick sweep begins at one third progress");
            require(Math.abs(RoninPatterns.sweepProgress(age + 19, i) - 1) < 1e-12, "sweep completes on third tick");
            require(RoninPatterns.sweepProgress(age + 20, i) == -1, "sweep ends after third tick");
        }
        require(RoninPatterns.SEGMENT_LENGTH == 15 && RoninPatterns.SEGMENT_DAMAGE == 10,
                "katana segment dimensions and damage");

        for (var pattern : RoninPatterns.Pattern.values())
            require(RoninPatterns.angularStep(pattern) > 0 && RoninPatterns.angularStep(pattern) <= Math.PI,
                    "every shape has a positive turn step");
        require(Math.abs(RoninPatterns.angularStep(RoninPatterns.Pattern.TRIANGLE) - Math.PI * 2 / 3) < 1e-12,
                "triangle uses a 120 degree step");
        require(Math.abs(RoninPatterns.angularStep(RoninPatterns.Pattern.SQUARE) - Math.PI / 2) < 1e-12,
                "square uses a 90 degree step");
        require(Math.abs(RoninPatterns.angularStep(RoninPatterns.Pattern.STAR) - Math.PI * 4 / 5) < 1e-12,
                "five-point star uses a 144 degree step");

        var variation = RoninPatterns.variation(7351);
        require(variation.radialOffset() >= 0 && variation.radialOffset() < 2, "radial attack offset stays in [0,2)");
        require(variation.angularBonusRadians() >= Math.toRadians(1)
                        && variation.angularBonusRadians() < Math.toRadians(30), "angular bonus stays in [1,30) degrees");
        require(variation.equals(RoninPatterns.variation(7351)), "attack variation is reproducible from its seed");

        var x = new RoninPatterns.Vec3(1, 0, 0);
        var rotated = RoninPatterns.rotateAroundAxis(x, new RoninPatterns.Vec3(0, 0, 0),
                new RoninPatterns.Vec3(0, 1, 0), Math.PI / 2);
        require(Math.abs(rotated.x()) < 1e-12 && Math.abs(rotated.z() + 1) < 1e-12,
                "rotation follows the right-handed Ronin-to-player axis");
        require(Math.abs(rotated.length() - 1) < 1e-12, "rotation preserves segment direction length");
        require(RoninPatterns.rotateAroundAxis(x, new RoninPatterns.Vec3(1, 2, 3),
                new RoninPatterns.Vec3(1, 2, 3), 1).equals(x), "zero axis leaves geometry unchanged");

        var origin = new RoninPatterns.Vec3(1, 2, 3);
        var direction = new RoninPatterns.Vec3(0, 0, 2);
        var step = RoninPatterns.approachPoint(origin, direction, 10);
        require(step.distance(origin) == 5 && step.x() == 1 && step.y() == 2 && step.z() == 8,
                "approach advances half a block per emitted segment");

        var box = new RoninPatterns.Box(1, 1, 1, 2, 2, 2);
        require(RoninPatterns.intersects(new RoninPatterns.Segment(new RoninPatterns.Vec3(0, 1.5, 1.5),
                new RoninPatterns.Vec3(3, 1.5, 1.5)), box), "segment crossing player AABB hits");
        require(RoninPatterns.intersects(new RoninPatterns.Segment(new RoninPatterns.Vec3(1, 1, 1),
                new RoninPatterns.Vec3(1, 1, 1)), box), "segment endpoint on AABB corner hits");
        require(!RoninPatterns.intersects(new RoninPatterns.Segment(new RoninPatterns.Vec3(0, 0, 0),
                new RoninPatterns.Vec3(.9, .9, .9)), box), "nearby diagonal outside AABB misses");
        require(!RoninPatterns.intersects(new RoninPatterns.Segment(new RoninPatterns.Vec3(Double.NaN, 0, 0),
                new RoninPatterns.Vec3(3, 3, 3)), box), "non-finite segment cannot hit");
        require(!RoninPatterns.intersects(new RoninPatterns.Segment(new RoninPatterns.Vec3(0, 0, 0),
                new RoninPatterns.Vec3(3, 3, 3)), new RoninPatterns.Box(2, 2, 2, 1, 1, 1)),
                "inverted AABB cannot hit");
        System.out.println("RoninPatternsRulesTest PASS: one-tick / 100-segment cadence, warnings/sweeps, constant variation, axis rotation and finite AABB hits.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
