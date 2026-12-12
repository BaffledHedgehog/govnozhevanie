package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/** Native scaled Blaze with seven bounded rings; only the additional rods are displays. */
public final class HellTower {
    private static final MobVariant VARIANT = new MobVariant("hell_tower", "hell_tower_health_initialized", EntityTypes.BLAZE);
    private static final AttachmentType<State> STATE = AttachmentRegistry.create(Govnoshevanie2.id("hell_tower_runtime"));
    public static final ResourceKey<LootTable> LOOT = ResourceKey.create(Registries.LOOT_TABLE, Govnoshevanie2.id("entities/hell_tower"));
    private static final DustParticleOptions WARNING = new DustParticleOptions(0xFF8A18, 2.0f);
    private HellTower() {}

    public static boolean isTower(Entity entity) { return VARIANT.matches(entity); }
    public static void prepareSummon(CompoundTag data) { VARIANT.prepareSummon(data); }
    public static void markNatural(Blaze blaze) { VARIANT.mark(blaze); }

    public static void prepareTracking(Entity entity) {
        if (!(entity instanceof Blaze blaze) || !VARIANT.select(blaze, false)) return;
        blaze.getAttribute(Attributes.SCALE).setBaseValue(1.5);
        blaze.getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(64);
        NetherRoofMobs.clearGeneratedName(blaze);
        if (((AttachmentTarget)blaze).getAttached(STATE) != null) return;
        ((AttachmentTarget)blaze).setAttached(STATE, new State(blaze));
        blaze.getGoalSelector().addGoal(0, new CombatGoal(blaze));
    }

    public static void initialize() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> prepareTracking(entity));
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (isTower(entity)) {
                var state = ((AttachmentTarget)entity).getAttached(STATE);
                if (state != null) state.close();
                ((AttachmentTarget)entity).removeAttached(STATE);
            }
        });
    }

    public static void tick(Blaze blaze) {
        var state = ((AttachmentTarget)blaze).getAttached(STATE);
        if (state != null) state.tick();
    }

    static State state(Blaze blaze) { return ((AttachmentTarget)blaze).getAttached(STATE); }

    private static final class CombatGoal extends Goal {
        private final Blaze blaze;
        CombatGoal(Blaze blaze) { this.blaze = blaze; setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        @Override public boolean canUse() { return MobVariant.attackTarget(blaze) != null; }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void tick() {
            var target = MobVariant.attackTarget(blaze);
            if (target == null) return;
            if (NetherRoofMobs.isRoofMob(target)) { blaze.setTarget(null); return; }
            blaze.getLookControl().setLookAt(target, 30, 30);
            if (blaze.distanceToSqr(target) > 40 * 40)
                blaze.getMoveControl().setWantedPosition(target.getX(), target.getY() + 4, target.getZ(), 1);
            else blaze.getNavigation().stop();
        }
    }

    static final class State implements AutoCloseable {
        final Blaze owner;
        final ServerLevel level;
        final WorldEffect effect;
        final SmallFireball contactSource;
        final Ring[] rings = new Ring[7];
        int age, nextRibbon = 60, nextVolley = 80, volleyShots, shotWait;
        boolean closed;
        State(Blaze owner) {
            this.owner = owner; level = (ServerLevel)owner.level(); effect = new WorldEffect(owner);
            contactSource = new SmallFireball(level, owner, Vec3.ZERO);
            for (int i = 0; i < rings.length; i++) rings[i] = new Ring(this);
            effect.tick(0);
        }
        int rodCount() { int count = 0; for (var ring : rings) count += ring.rods.length; return count; }
        void tick() {
            if (closed) return;
            if (!owner.isAlive() || owner.isRemoved()) { close(); return; }
            age++;
            var target = MobVariant.attackTarget(owner);
            if (target != null && NetherRoofMobs.isRoofMob(target)) target = null;
            boolean mayAttack = target != null && owner.distanceToSqr(target) <= 64 * 64 && !WeakPoints.stunned(owner);
            if (mayAttack && age >= nextRibbon) {
                var available = new ArrayList<Ring>();
                for (var ring : rings) if (ring.flight == null) available.add(ring);
                if (!available.isEmpty()) {
                    int count = 1 + owner.getRandom().nextInt(available.size());
                    for (int i = 0; i < count; i++) available.remove(owner.getRandom().nextInt(available.size())).plan(target);
                    nextRibbon = age + 80 + owner.getRandom().nextInt(41);
                }
            }
            if (mayAttack && age >= nextVolley && volleyShots == 0) {
                volleyShots = 3; shotWait = 0; nextVolley = age + 200;
            }
            if (volleyShots > 0) {
                if (!mayAttack) volleyShots = 0;
                else if (--shotWait <= 0) {
                    HellTowerFireball.fire(owner, target);
                    // The previous post-decrement countdown fired every 7 ticks.
                    volleyShots--; shotWait = 21;
                }
            }
            var targets = level.getEntities(owner, owner.getBoundingBox().inflate(20),
                    entity -> CrimsonCircle.isCombatTarget(entity) && entity.isAlive() && !entity.isSpectator()
                            && !NetherRoofMobs.isRoofMob(entity));
            for (var ring : rings) ring.tick(targets, !owner.isNoAi() && !WeakPoints.stunned(owner));
            effect.tick(age);
        }
        @Override public void close() {
            if (closed) return;
            closed = true; effect.close();
        }
    }

    static final class Ring {
        final State state;
        final Rod[] rods;
        final double radius, height, phase, speed, bob;
        Flight flight;
        Ring(State state) {
            this.state = state;
            var rng = state.owner.getRandom();
            radius = 1.5 + rng.nextDouble() * 14.5;
            height = .5 + rng.nextDouble() * 5;
            phase = rng.nextDouble() * Math.PI * 2;
            speed = (.015 + rng.nextDouble() * .035) * (rng.nextBoolean() ? 1 : -1);
            bob = .3 + rng.nextDouble() * .7;
            rods = new Rod[2 + rng.nextInt(7)];
            for (int i = 0; i < rods.length; i++) {
                var display = state.effect.model("hell_tower_rod", new Vector3f(1.5f));
                display.setInterpolationDuration(1);
                display.setDisplaySize(36, 16);
                var point = clearRodPath(state.level, orbit(i, state.age), orbit(i, state.age));
                rods[i] = new Rod(display, point == null ? state.owner.position() : point);
            }
        }
        Vec3 orbit(int index, int age) {
            double angle = phase + speed * age + index * Math.PI * 2 / rods.length;
            return state.owner.position().add(Math.cos(angle) * radius,
                    height + Math.sin(age * .055 + phase + index * .4) * bob, Math.sin(angle) * radius);
        }
        void plan(LivingEntity target) {
            int launch = state.age + HellTowerPaths.TELEGRAPH_TICKS;
            var destination = target.getBoundingBox().getCenter();
            double bend = Math.max(2, state.owner.distanceTo(target) * .25) * (state.owner.getRandom().nextBoolean() ? 1 : -1);
            var paths = new Vec3[rods.length][HellTowerPaths.RIBBON_TICKS + 1];
            for (int i = 0; i < rods.length; i++) {
                var start = orbit(i, launch); var end = orbit(i, launch + HellTowerPaths.RIBBON_TICKS);
                for (int tick = 0; tick <= HellTowerPaths.RIBBON_TICKS; tick++) {
                    double t = tick / (double)HellTowerPaths.RIBBON_TICKS;
                    // Stagger the peaks to form a moving ribbon rather than one simultaneous point hit.
                    double warped = t + Math.sin(Math.PI * t) * (i / (double)rods.length - .5) * .16;
                    paths[i][tick] = HellTowerPaths.ribbon(start, end, destination, warped, bend);
                }
            }
            flight = new Flight(this, launch, paths);
            WorldAttacks.add(state.level, flight);
        }
        void tick(List<Entity> targets, boolean harmful) {
            if (flight != null && state.age >= flight.launch) return;
            if (flight != null && state.age % 5 == 0) flight.warning();
            for (int i = 0; i < rods.length; i++) {
                var point = clearRodPath(state.level, rods[i].point, orbit(i, state.age));
                if (point == null) continue;
                rods[i].move(state, point);
                if (harmful) hit(state, rods[i].previous, point, targets);
            }
        }
    }

    private static final class Rod {
        final ItemDisplayElement display;
        Vec3 point, previous;
        Rod(ItemDisplayElement display, Vec3 point) { this.display = display; this.point = point; previous = point; }
        void move(State state, Vec3 next) {
            previous = point; point = next;
            // A rising wave must lift the individual segment immediately, without
            // interpolating its visible rod through the newly occupied bedrock.
            display.setInterpolationDuration(next.y - previous.y > .5 ? 0 : 1);
            display.setTranslation(next.subtract(state.owner.position()).toVector3f());
            display.startInterpolation();
            state.level.sendParticles(ParticleTypes.FLAME, point.x, point.y, point.z, 1, 0, 0, 0, 0);
        }
    }

    /** A launched ribbon stays in the world even if its owner dies or changes target. */
    static final class Flight implements WorldAttacks.Effect {
        final Ring ring;
        final int launch;
        final Vec3[][] paths;
        final WorldEffect detached;
        final ItemDisplayElement[] displays;
        final long starts;
        final SmallFireball source;
        final Vec3 plannedOrigin;
        final Vec3[] previousPoints;
        int tick;
        boolean closed;
        Flight(Ring ring, int launch, Vec3[][] paths) {
            this.ring = ring; this.launch = launch; this.paths = paths;
            plannedOrigin = ring.state.owner.position(); previousPoints = new Vec3[paths.length];
            starts = ring.state.level.getGameTime() + HellTowerPaths.TELEGRAPH_TICKS;
            source = new SmallFireball(ring.state.level, ring.state.owner, Vec3.ZERO);
            detached = new WorldEffect(ring.state.level, paths[0][0]);
            displays = new ItemDisplayElement[paths.length];
        }
        void warning() {
            // Samples come directly from the future collision path, including the return arc.
            for (int step = 0; step <= HellTowerPaths.RIBBON_TICKS; step += 2) {
                var point = point(paths.length / 2, step);
                if (point == null) continue;
                for (var connection : ring.state.effect.holder.getWatchingPlayers())
                    ring.state.level.sendParticles(connection.player, WARNING, true, true,
                            point.x, point.y, point.z, 1, 0, 0, 0, 0);
            }
        }
        private Vec3 rawPoint(int rod, int tick) {
            double t = tick / (double)HellTowerPaths.RIBBON_TICKS;
            double anchorWeight = 1 - Math.pow(Math.sin(Math.PI * t), 2);
            var delta = ring.state.owner.level() == ring.state.level
                    ? ring.state.owner.position().subtract(plannedOrigin) : Vec3.ZERO;
            return paths[rod][tick].add(delta.scale(anchorWeight));
        }
        private Vec3 point(int rod, int tick) {
            return clearRodPath(ring.state.level, rawPoint(rod, Math.max(0, tick - 1)), rawPoint(rod, tick));
        }
        @Override public boolean tick() {
            if (closed) return true;
            if (ring.state.level.getGameTime() < starts) return false;
            if (tick >= HellTowerPaths.RIBBON_TICKS) return true;
            for (int i = 0; i < paths.length; i++) if (point(i, tick) == null || point(i, tick + 1) == null) return true;
            if (tick == 0) {
                for (int i = 0; i < displays.length; i++) {
                    displays[i] = detached.model("hell_tower_rod", new Vector3f(1.5f));
                    displays[i].setInterpolationDuration(1); displays[i].setDisplaySize(192, 96);
                    ring.rods[i].display.setInvisible(true);
                    previousPoints[i] = point(i, 0);
                }
                ring.state.level.playSound(null, paths[0][0].x, paths[0][0].y, paths[0][0].z,
                        SoundEvents.BLAZE_SHOOT, SoundSource.HOSTILE, 2, 1);
            }
            tick++;
            var bounds = new AABB(previousPoints[0], point(0, tick));
            for (int i = 1; i < paths.length; i++) bounds = bounds.minmax(new AABB(previousPoints[i], point(i, tick)));
            if (!HellTowerFireball.loaded(ring.state.level, bounds.inflate(1))) return true;
            var targets = ring.state.level.getEntities(ring.state.owner, bounds.inflate(1),
                    entity -> CrimsonCircle.isCombatTarget(entity) && entity.isAlive() && !entity.isSpectator()
                            && !NetherRoofMobs.isRoofMob(entity));
            for (int i = 0; i < displays.length; i++) {
                var point = point(i, tick); var previous = previousPoints[i];
                previousPoints[i] = point;
                displays[i].setInterpolationDuration(point.y - previous.y > .5 ? 0 : 1);
                displays[i].setTranslation(point.subtract(paths[0][0]).toVector3f());
                var delta = point.subtract(previous);
                if (delta.lengthSqr() > 1e-8)
                    displays[i].setLeftRotation(new Quaternionf().rotationTo(new Vector3f(0, 1, 0), delta.normalize().toVector3f()));
                displays[i].startInterpolation();
                hit(ring.state, source, previous, point, targets);
                ring.state.level.sendParticles(ParticleTypes.FLAME, point.x, point.y, point.z, 1, 0, 0, 0, 0);
            }
            detached.tick(tick); return false;
        }
        @Override public void close() {
            if (closed) return;
            closed = true;
            detached.close();
            for (var rod : ring.rods) rod.display.setInvisible(false);
            ring.flight = null;
            // Rejoin a moving owner continuously rather than retaining stale pre-launch coordinates.
            for (int i = 0; i < ring.rods.length; i++) {
                var point = clearRodPath(ring.state.level, ring.rods[i].point, ring.orbit(i, ring.state.age));
                if (point != null) ring.rods[i].point = point;
            }
        }
    }

    /** Loaded-column heightmaps keep each rod above terrain, including the
     * whole swept step. Never load a chunk or lift unrelated ring segments. */
    static Vec3 clearRodPath(ServerLevel level, Vec3 from, Vec3 to) {
        int steps = Math.max(1, Math.min(128, (int)Math.ceil(to.subtract(from).horizontalDistance() * 4)));
        double y = to.y;
        for (int step = 0; step <= steps; step++) {
            var sample = from.lerp(to, step / (double)steps);
            for (double dx = -.4; dx < .5; dx += .8) for (double dz = -.4; dz < .5; dz += .8) {
                int x = net.minecraft.util.Mth.floor(sample.x + dx), z = net.minecraft.util.Mth.floor(sample.z + dz);
                var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                if (chunk == null) return null;
                int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15);
                if (top >= 127) y = Math.max(y, top + 1.8);
            }
        }
        return new Vec3(to.x, y, to.z);
    }

    private static void hit(State state, Vec3 from, Vec3 to, List<Entity> targets) {
        hit(state, null, from, to, targets);
    }
    private static void hit(State state, SmallFireball projectile, Vec3 from, Vec3 to, List<Entity> targets) {
        var source = projectile == null ? state.level.damageSources().mobProjectile(state.contactSource, state.owner)
                : state.level.damageSources().mobProjectile(projectile, state.owner);
        for (var target : targets) {
            var box = target.getBoundingBox().inflate(.2, .4, .2);
            if (!box.contains(from) && box.clip(from, to).isEmpty()) continue;
            if (target.hurtServer(state.level, source, 12)) target.igniteForSeconds(20);
        }
    }
}
