package dev.govnoshevanie2;

import com.google.gson.JsonObject;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.entity.projectile.hurtingprojectile.AbstractHurtingProjectile;
import net.minecraft.world.phys.Vec3;

/** Console-only fixture helper; caller supplies a cleared, loaded patch of air. */
public final class NexusProjectileProbeChecks {
    public static JsonObject run(ServerLevel level, Vec3 origin, NexusProfile profile) {
        JsonObject report = new JsonObject();
        int checked = 0;
        for (String path : new String[]{"arrow", "spectral_arrow", "trident", "snowball", "egg",
                "experience_bottle", "splash_potion", "lingering_potion", "llama_spit",
                "small_fireball", "dragon_fireball", "wither_skull", "wind_charge", "breeze_wind_charge", "fireball"}) {
            Entity projectile = NexusProjectileSpawns.create(level, Identifier.withDefaultNamespace(path), origin, profile);
            require(projectile != null, path + " creation");
            Vec3 initial = new Vec3(1.2, .5, -.8);
            projectile.setDeltaMovement(initial);
            double gravity = switch (path) {
                case "arrow", "spectral_arrow", "trident", "splash_potion", "lingering_potion" -> .05;
                case "experience_bottle" -> .07;
                case "llama_spit" -> .06;
                default -> .03;
            };
            Vec3 expected = initial;
            if (projectile instanceof AbstractHurtingProjectile hurting) {
                double drag = path.contains("wind_charge") ? 1 : (double) .95f;
                expected = initial.add(initial.normalize().scale(hurting.accelerationPower)).scale(drag);
            } else if (!path.equals("arrow") && !path.equals("spectral_arrow") && !path.equals("trident") && !path.equals("llama_spit")) {
                expected = initial.add(0, -gravity, 0).scale((double) .99f);
            }
            try {
                projectile.tick();
                require(projectile.position().distanceTo(origin.add(expected)) < .00001,
                        path + " native first-tick displacement expected=" + expected + " actual=" + projectile.position().subtract(origin));
                checked++;
            } finally { projectile.discard(); }
        }
        // Explicit angle flag is essential: otherwise native rockets change their velocity.
        var rocket = new FireworkRocketEntity(level, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.FIREWORK_ROCKET),
                origin.x, origin.y, origin.z, true);
        try {
            Vec3 velocity = new Vec3(1.2, -.3, .7);
            rocket.setDeltaMovement(velocity);
            rocket.tick();
            require(rocket.position().distanceTo(origin.add(velocity)) < .00001, "angled rocket native velocity");
        } finally { rocket.discard(); }
        int solves = 0, unreachable = 0;
        for (var motion : new NexusProjectileSpawns.Motion[]{
                new NexusProjectileSpawns.Motion((double) .99f, .05, 0, false),
                new NexusProjectileSpawns.Motion((double) .99f, .03, 0, true),
                new NexusProjectileSpawns.Motion((double) .99f, .05, 0, true),
                new NexusProjectileSpawns.Motion((double) .99f, .07, 0, true),
                new NexusProjectileSpawns.Motion((double) .99f, .06, 0, false),
                new NexusProjectileSpawns.Motion((double) .95f, 0, .1, true),
                new NexusProjectileSpawns.Motion(1, 0, 0, true),
                new NexusProjectileSpawns.Motion(1, 0, 0, false)}) {
            for (double speed : new double[]{1, 2.5, 5}) {
                Vec3 target = new Vec3(6, 1, 2), moving = new Vec3(.06, 0, -.03);
                var solution = NexusProjectileSpawns.solveAim(Vec3.ZERO, target, moving, speed, motion);
                require(solution.reachable(), "known reachable ballistic target " + motion + " speed=" + speed);
                Vec3 velocity = solution.velocity();
                require(Math.abs(velocity.length() - speed) < .00001, "fixed launch speed");
                double miss = minimumMiss(velocity, target, moving, motion);
                require(miss < .005, "moving ballistic target miss=" + miss + " physics=" + motion + " speed=" + speed);
                // Even the maximum 100-tick travel cannot cover this target displacement.
                var fallback = NexusProjectileSpawns.solveAim(Vec3.ZERO, new Vec3(10000, 10000, 0), Vec3.ZERO, speed, motion);
                require(!fallback.reachable(), "distant unreachable target classification");
                require(Double.isFinite(fallback.miss()) && fallback.miss() > 1000, "finite unreachable fallback miss");
                require(Math.abs(fallback.velocity().length() - speed) < .00001, "unreachable fallback keeps fixed launch speed");
                unreachable++;
                solves++;
            }
        }
        // The original 12-block bottle case is beyond its speed-1 ballistic envelope.
        var bottle = new NexusProjectileSpawns.Motion((double) .99f, .07, 0, true);
        var bottleTarget = new Vec3(12, 1, 2);
        var bottleMoving = new Vec3(.06, 0, -.03);
        var bottleFallback = NexusProjectileSpawns.solveAim(Vec3.ZERO, bottleTarget, bottleMoving, 1, bottle);
        require(!bottleFallback.reachable(), "speed-1 bottle cannot reach original 12-block target");
        double bottleMiss = minimumMiss(bottleFallback.velocity(), bottleTarget, bottleMoving, bottle);
        require(bottleMiss > .5 && Math.abs(bottleMiss - bottleFallback.miss()) < .005,
                "unreachable bottle fallback reports actual closest miss=" + bottleMiss);
        report.addProperty("unreachable_ballistic_fallbacks", unreachable + 1);
        report.addProperty("unreachable_bottle_closest_miss", bottleMiss);
        report.addProperty("native_projectile_motion_checks", checked);
        report.addProperty("angled_rocket_velocity", true);
        report.addProperty("moving_ballistic_interceptions", solves);
        // A vanilla projectile cannot inherit a surrounding managed impact's context.
        Entity managed = NexusProjectileSpawns.create(level, Identifier.withDefaultNamespace("egg"), origin, profile);
        var vanilla = new FireworkRocketEntity(level, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.FIREWORK_ROCKET),
                origin.x, origin.y, origin.z, true);
        try {
            var managedProjectile = (net.minecraft.world.entity.projectile.Projectile) managed;
            managed.addTag("gv2_nexus_entity_minecraft:egg");
            var previous = NexusProjectileChildren.begin(managedProjectile);
            try {
                require(NexusProjectileChildren.parent() == managed, "managed impact context");
                var nestedPrevious = NexusProjectileChildren.begin(vanilla);
                try { require(NexusProjectileChildren.parent() == null, "vanilla nested projectile exclusion"); }
                finally { NexusProjectileChildren.end(nestedPrevious); }
                require(NexusProjectileChildren.parent() == managed, "nested impact restoration");
            } finally { NexusProjectileChildren.end(previous); }
            require(NexusProjectileChildren.parent() == null, "impact context release");
        } finally { managed.discard(); vanilla.discard(); }
        report.addProperty("projectile_child_context_isolation", true);
        return report;
    }

    private static double minimumMiss(Vec3 velocity, Vec3 target, Vec3 moving, NexusProjectileSpawns.Motion motion) {
        Vec3 position = Vec3.ZERO;
        double miss = Double.MAX_VALUE;
        for (int tick = 0; tick < 100; tick++) {
            if (motion.beforeMove()) velocity = advance(velocity, motion);
            Vec3 relative = position.subtract(target.add(moving.scale(tick)));
            Vec3 segment = velocity.subtract(moving);
            double fraction = Math.clamp(-relative.dot(segment) / segment.lengthSqr(), 0, 1);
            miss = Math.min(miss, relative.add(segment.scale(fraction)).length());
            position = position.add(velocity);
            if (!motion.beforeMove()) velocity = advance(velocity, motion);
        }
        return miss;
    }

    private static Vec3 advance(Vec3 velocity, NexusProjectileSpawns.Motion motion) {
        if (motion.acceleration() != 0) return velocity.add(velocity.normalize().scale(motion.acceleration())).scale(motion.drag());
        return motion.beforeMove() ? velocity.add(0, -motion.gravity(), 0).scale(motion.drag())
                : velocity.scale(motion.drag()).add(0, -motion.gravity(), 0);
    }

    private static void require(boolean passed, String message) {
        if (!passed) throw new AssertionError("Nexus projectile probe: " + message);
    }
}
