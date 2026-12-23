package dev.govnoshevanie2;

import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.hurtingprojectile.AbstractHurtingProjectile;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.component.FireworkExplosion;
import net.minecraft.world.item.component.Fireworks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** Native projectile creation. Pool settings depend only on world seed and type, never spawn coordinates. */
public final class NexusProjectileSpawns {
    public static final String PROJECTILE_TAG = "gv2_nexus_projectile";
    private static final Set<String> TYPES = Set.of("arrow", "spectral_arrow", "trident", "snowball", "egg",
            "experience_bottle", "small_fireball", "dragon_fireball", "wither_skull", "wind_charge",
            "breeze_wind_charge", "llama_spit", "ender_pearl", "splash_potion", "lingering_potion",
            "fireball", "shulker_bullet", "firework_rocket");
    private static final double TARGET_RANGE = 64;

    private NexusProjectileSpawns() {}

    public static boolean supports(Identifier type) {
        return type.getNamespace().equals("minecraft") && TYPES.contains(type.getPath());
    }

    static RandomSource settings(NexusProfile profile, Identifier type) {
        long seed = NexusSpawnPools.seed(profile.seed()) ^ 0x7fdb8142456c912dL;
        for (char c : type.toString().toCharArray()) seed = (seed ^ c) * 0x100000001b3L;
        return RandomSource.create(seed);
    }

    public static Entity create(ServerLevel level, Identifier type, Vec3 spawn, NexusProfile profile) {
        if (!supports(type)) return null;
        String path = type.getPath();
        RandomSource fixed = settings(profile, type), live = level.getRandom();
        int mode = fixed.nextInt(path.equals("firework_rocket") ? 3 : 2);
        double speed = 1 + fixed.nextDouble() * 4;
        Entity entity;
        if (path.equals("firework_rocket")) {
            // The angle flag bypasses vanilla's horizontal boost and upward acceleration.
            entity = new FireworkRocketEntity(level, fireworks(live), spawn.x, spawn.y, spawn.z, mode != 2);
        } else {
            entity = BuiltInRegistries.ENTITY_TYPE.getValue(type).create(level, EntitySpawnReason.EVENT);
        }
        if (!(entity instanceof Projectile projectile)) return null;
        if (path.equals("ender_pearl")) {
            List<Mob> owners = level.getEntitiesOfClass(Mob.class, new AABB(spawn, spawn).inflate(TARGET_RANGE),
                    mob -> valid(mob) && mob.position().distanceToSqr(spawn) <= TARGET_RANGE * TARGET_RANGE);
            if (owners.isEmpty()) { entity.discard(); return null; }
            projectile.setOwner(owners.get(live.nextInt(owners.size())));
        }
        if (path.equals("shulker_bullet")) {
            LivingEntity target = nearest(level, spawn, null, mode == 0 ? Mob.class : Player.class);
            if (target == null) { entity.discard(); return null; }
            CompoundTag tag = new CompoundTag();
            tag.store("Target", UUIDUtil.CODEC, target.getUUID());
            tag.putInt("Dir", 1);
            entity.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag));
        }
        if (path.equals("fireball")) {
            // Native explosions have cubic work; the rare large tail is deliberately bounded.
            int power = 1;
            while (power < 6 && fixed.nextDouble() < .08) power++;
            CompoundTag tag = new CompoundTag();
            tag.putInt("ExplosionPower", power);
            entity.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag));
            double tail = fixed.nextDouble();
            speed = tail < .9 ? .95 : .95 * Math.exp((fixed.nextBoolean() ? 1 : -1)
                    * Math.min(1.6, -Math.log(Math.max(1e-9, fixed.nextDouble())) * .35));
        }
        if (path.equals("splash_potion") || path.equals("lingering_potion")) {
            ItemStack item = new ItemStack(path.equals("splash_potion") ? Items.SPLASH_POTION : Items.LINGERING_POTION);
            item.set(DataComponents.POTION_CONTENTS, generatedPotionContents(level, profile, type, live));
            ((ThrowableItemProjectile) entity).setItem(item);
        }
        entity.setPos(spawn);
        entity.addTag(PROJECTILE_TAG);
        if (entity instanceof AbstractArrow arrow) arrow.pickup = AbstractArrow.Pickup.DISALLOWED;
        if (path.equals("shulker_bullet") || (path.equals("firework_rocket") && mode == 2)) return entity;
        Motion physics = motion(path, projectile);
        Entity target = mode == 1 ? nearestTarget(level, spawn, projectile.getOwner()) : null;
        Vec3 velocity = target == null ? randomDirection(live).scale(speed)
                : aim(spawn, target.getBoundingBox().getCenter(), target.getDeltaMovement(), speed, physics);
        projectile.shoot(velocity.x, velocity.y, velocity.z, (float) speed, 0);
        return entity;
    }

    /** Native hit eligibility includes boats/crystals, not just living targets. */
    private static Entity nearestTarget(ServerLevel level,Vec3 at,Entity excluded) {
        Entity[] nearest={null};double[] distance={TARGET_RANGE*TARGET_RANGE};
        level.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(Entity.class),
                new AABB(at,at).inflate(TARGET_RANGE),
                entity->{
                    double squared=entity.position().distanceToSqr(at);
                    if(entity!=excluded&&entity.isAlive()&&!entity.isSpectator()&&entity.isPickable()&&squared<=distance[0]){
                        nearest[0]=entity;distance[0]=squared;
                    }
                    return false;
                },new ArrayList<Entity>(0),1);
        return nearest[0];
    }
    private static boolean valid(LivingEntity target) {
        return target.isAlive() && !target.isRemoved() && !target.isSpectator();
    }

    private static LivingEntity nearest(ServerLevel level, Vec3 spawn, Entity excluded,
            Class<? extends LivingEntity> kind) {
        return level.getEntitiesOfClass(kind, new AABB(spawn, spawn).inflate(TARGET_RANGE),
                target -> target != excluded && valid(target) && target.position().distanceToSqr(spawn) <= TARGET_RANGE * TARGET_RANGE)
                .stream().min(Comparator.comparingDouble(target -> target.position().distanceToSqr(spawn))).orElse(null);
    }

    private static Vec3 randomDirection(RandomSource random) {
        double y = random.nextDouble() * 2 - 1, angle = random.nextDouble() * Math.PI * 2;
        double horizontal = Math.sqrt(1 - y * y);
        return new Vec3(horizontal * Math.cos(angle), y, horizontal * Math.sin(angle));
    }

    record Motion(double drag, double gravity, double acceleration, boolean beforeMove) {}

    private static Motion motion(String path, Projectile projectile) {
        if (projectile instanceof AbstractHurtingProjectile hurting) {
            return new Motion(path.contains("wind_charge") ? 1 : (double) .95f, 0, hurting.accelerationPower, true);
        }
        return switch (path) {
            case "arrow", "spectral_arrow", "trident" -> new Motion((double) .99f, .05, 0, false);
            case "llama_spit" -> new Motion((double) .99f, .06, 0, false);
            case "experience_bottle" -> new Motion((double) .99f, .07, 0, true);
            case "splash_potion", "lingering_potion" -> new Motion((double) .99f, .05, 0, true);
            case "firework_rocket" -> new Motion(1, 0, 0, false);
            default -> new Motion((double) .99f, .03, 0, true);
        };
    }

    record AimSolution(Vec3 velocity, boolean reachable, double miss, double flightTicks) {}

    static Vec3 aim(Vec3 origin, Vec3 target, Vec3 targetVelocity, double speed, Motion motion) {
        return solveAim(origin, target, targetVelocity, speed, motion).velocity();
    }

    /** Exact interception on each discrete native movement segment, with a bounded closest fallback. */
    static AimSolution solveAim(Vec3 origin, Vec3 target, Vec3 targetVelocity, double speed, Motion motion) {
        double multiplier = 0, gravityOffset = 0, velocityMultiplier = 1, verticalVelocity = 0;
        double travel = 0, currentSpeed = speed, bestError = Double.MAX_VALUE, bestTime = 0;
        Vec3 best = launchDirection(target.subtract(origin), speed);
        boolean accelerating = motion.acceleration != 0;
        for (int tick = 1; tick <= 100; tick++) {
            double previousMultiplier = multiplier, previousGravity = gravityOffset, previousTravel = travel;
            if (accelerating) {
                currentSpeed = (currentSpeed + motion.acceleration) * motion.drag;
                travel += currentSpeed;
            } else {
                if (motion.beforeMove) {
                    velocityMultiplier *= motion.drag;
                    verticalVelocity = (verticalVelocity - motion.gravity) * motion.drag;
                }
                multiplier += velocityMultiplier;
                gravityOffset += verticalVelocity;
            }
            // Relative target displacement R(f) and available travel K(f) are affine
            // within a tick. |R(f)|?=K(f)? is quadratic, including tangent/high-arc roots.
            Vec3 r0 = target.add(targetVelocity.scale(tick - 1)).subtract(origin).add(0, -previousGravity, 0);
            Vec3 r1 = targetVelocity.add(0, -(gravityOffset - previousGravity), 0);
            double k0 = accelerating ? previousTravel : speed * previousMultiplier;
            double k1 = accelerating ? travel - previousTravel : speed * (multiplier - previousMultiplier);
            double minimum = tick == 1 ? .000001 : 0;
            double root = interceptionFraction(r0, r1, k0, k1, minimum);
            if (Double.isFinite(root)) {
                Vec3 velocity = launchDirection(r0.add(r1.scale(root)), speed);
                return new AimSolution(velocity, true, 0, tick - 1 + root);
            }
            // With no root, |R|-K is convex and positive. Its derivative is monotone,
            // so this bounded minimization also handles physically unreachable targets.
            double low = minimum, high = 1;
            for (int iteration = 0; iteration < 20; iteration++) {
                double f = (low + high) * .5;
                double x = r0.x + r1.x * f, y = r0.y + r1.y * f, z = r0.z + r1.z * f;
                double length = Math.sqrt(x * x + y * y + z * z);
                double derivative = length < 1e-12 ? -k1 : (x * r1.x + y * r1.y + z * r1.z) / length - k1;
                if (derivative < 0) low = f; else high = f;
            }
            double fraction = (low + high) * .5;
            Vec3 required = r0.add(r1.scale(fraction));
            double error = Math.abs(required.length() - k0 - k1 * fraction);
            if (error < bestError) {
                bestError = error; bestTime = tick - 1 + fraction;
                best = launchDirection(required, speed);
            }
            if (!accelerating && !motion.beforeMove) {
                velocityMultiplier *= motion.drag;
                verticalVelocity = verticalVelocity * motion.drag - motion.gravity;
            }
        }
        return new AimSolution(best, false, bestError, bestTime);
    }

    private static Vec3 launchDirection(Vec3 required, double speed) {
        return required.lengthSqr() < 1e-20 ? new Vec3(0, speed, 0) : required.normalize().scale(speed);
    }

    private static double interceptionFraction(Vec3 r0, Vec3 r1, double k0, double k1, double minimum) {
        double a = r1.lengthSqr() - k1 * k1;
        double b = 2 * (r0.dot(r1) - k0 * k1);
        double c = r0.lengthSqr() - k0 * k0;
        if (Math.abs(a) < 1e-12) {
            if (Math.abs(b) < 1e-12) return Math.abs(c) < 1e-12 ? minimum : Double.NaN;
            return allowedFraction(-c / b, minimum);
        }
        double discriminant = b * b - 4 * a * c;
        if (discriminant < -1e-12 * (b * b + Math.abs(4 * a * c) + 1)) return Double.NaN;
        double squareRoot = Math.sqrt(Math.max(0, discriminant));
        double q = -.5 * (b + Math.copySign(squareRoot, b));
        double first = allowedFraction(q / a, minimum);
        double second = allowedFraction(Math.abs(q) < 1e-20 ? -b / (2 * a) : c / q, minimum);
        return Double.isNaN(first) ? second : Double.isNaN(second) ? first : Math.min(first, second);
    }

    private static double allowedFraction(double value, double minimum) {
        return value >= minimum - 1e-10 && value <= 1 + 1e-10 ? Math.clamp(value, minimum, 1) : Double.NaN;
    }

    public static PotionContents generatedPotionContents(ServerLevel level, NexusProfile profile, Identifier type, RandomSource live) {
        RandomSource fixed = settings(profile, type);
        // A separate effect substream keeps effect selections independent of trajectory settings.
        fixed.setSeed(fixed.nextLong() ^ 0x70c105ab7d4e01L);
        int mode = fixed.nextInt(4);
        RandomSource random = (mode & 1) == 0 ? fixed : live;
        if (mode < 2) {
            var potions = level.registryAccess().lookupOrThrow(Registries.POTION).listElements()
                    .filter(holder -> holder.key().identifier().getNamespace().equals("minecraft")).toList();
            return potions.isEmpty() ? PotionContents.EMPTY : new PotionContents(potions.get(random.nextInt(potions.size())));
        }
        var effects = BuiltInRegistries.MOB_EFFECT.listElements()
                .filter(holder -> holder.key().identifier().getNamespace().equals("minecraft")).toList();
        if (effects.isEmpty()) return PotionContents.EMPTY;
        return PotionContents.EMPTY.withEffectAdded(new MobEffectInstance(effects.get(random.nextInt(effects.size())),
                1 + random.nextInt(36000), random.nextInt(4)));
    }

    public static void configureCloud(AreaEffectCloud cloud, ServerLevel level, NexusProfile profile) {
        cloud.setPotionContents(generatedPotionContents(level, profile,
                Identifier.withDefaultNamespace("area_effect_cloud"), level.getRandom()));
    }

    /** Adapted from SkyWars2's victory generator: two colors, a shared fade, random native shape/twinkle. */
    private static ItemStack fireworks(RandomSource random) {
        ItemStack stack = new ItemStack(Items.FIREWORK_ROCKET);
        var shape = FireworkExplosion.Shape.values()[random.nextInt(FireworkExplosion.Shape.values().length)];
        int fade = random.nextInt(1 << 24);
        boolean twinkle = random.nextBoolean();
        List<FireworkExplosion> explosions = new ArrayList<>(2);
        for (int i = 0; i < 2; i++) explosions.add(new FireworkExplosion(shape,
                IntList.of(random.nextInt(1 << 24)), IntList.of(fade), false, twinkle));
        stack.set(DataComponents.FIREWORKS, new Fireworks(random.nextInt(3), explosions));
        return stack;
    }
}
