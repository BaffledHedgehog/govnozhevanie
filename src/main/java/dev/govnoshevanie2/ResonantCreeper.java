package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.entity.PolymerEntity;
import eu.pb4.polymer.core.api.entity.PolymerEntityUtils;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.SwellGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import dev.govnoshevanie2.mixin.MobTargetGoalsAccess;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;
import java.util.IdentityHashMap;

/** Native creeper identity and targeting; persistent selection, ranged AI and visual-only blasts. */
public final class ResonantCreeper {
    static final int WAVE_PERIOD = 50, SHOT_INTERVAL = 5, SHOTS = 5;
    private static final MobVariant VARIANT = new MobVariant("resonant_creeper", "resonant_health_initialized", EntityTypes.CREEPER);
    static final AttachmentType<State> STATE = AttachmentRegistry.create(Govnoshevanie2.id("resonant_runtime"));
    private static final net.minecraft.resources.Identifier SPEED = Govnoshevanie2.id("resonant_speed");
    public static final ResourceKey<LootTable> LOOT = ResourceKey.create(Registries.LOOT_TABLE,
            Govnoshevanie2.id("entities/resonant_creeper"));
    private ResonantCreeper() {}

    public static boolean isResonant(Entity entity) { return VARIANT.matches(entity); }
    public static void prepareSummon(CompoundTag data) { VARIANT.prepareSummon(data); }

    public static void prepareTracking(Entity entity) {
        if (!(entity instanceof Creeper creeper) || !VARIANT.select(creeper)) return;
        VARIANT.health(creeper, 75);
        creeper.getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(64);
        var speed = creeper.getAttribute(Attributes.MOVEMENT_SPEED);
        if (!speed.hasModifier(SPEED)) speed.addPermanentModifier(new AttributeModifier(SPEED, 2,
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        creeper.getGoalSelector().removeAllGoals(goal -> goal instanceof SwellGoal
                || goal instanceof MeleeAttackGoal || goal instanceof RangeGoal);
        creeper.getGoalSelector().addGoal(2, new RangeGoal(creeper));
        var targetGoals = ((MobTargetGoalsAccess) creeper).gv2$targetGoals();
        targetGoals.removeAllGoals(goal -> goal instanceof HurtByTargetGoal);
        // Resonant blasts can hit nearby creepers; do not let those friendly-fire hits
        // recursively switch their native aggro away from each player's target.
        targetGoals.addGoal(0, new HurtByTargetGoal(creeper, Creeper.class));
        var data = (AttachmentTarget)creeper;
        var old = data.getAttached(STATE);
        if (old != null) old.close();
        data.setAttached(STATE, new State(creeper));
        if (PolymerEntity.get(creeper) instanceof ResonantCreeperPresentation presentation) presentation.close();
        PolymerEntityUtils.setPolymerEntity(creeper, new ResonantCreeperPresentation(creeper));
    }

    public static void initialize() {
        PolymerEntityUtils.registerPolymerEntityConstructor(EntityTypes.CREEPER,
                creeper -> isResonant(creeper) ? new ResonantCreeperPresentation(creeper) : null);
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (!isResonant(entity)) return;
            var state = ((AttachmentTarget)entity).getAttached(STATE);
            if (state != null) state.close();
            if (PolymerEntity.get(entity) instanceof ResonantCreeperPresentation presentation) presentation.close();
        });
    }

    public static void tick(Creeper creeper) {
        var state = ((AttachmentTarget)creeper).getAttached(STATE);
        if (state != null) state.tick();
    }

    private static final class RangeGoal extends Goal {
        private final Creeper creeper;
        private int pathCooldown;
        RangeGoal(Creeper creeper) { this.creeper = creeper; setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        @Override public boolean canUse() { return MobVariant.attackTarget(creeper) != null; }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void stop() { creeper.getNavigation().stop(); }
        @Override public void tick() {
            var player = MobVariant.attackTarget(creeper);
            if (player == null) return;
            creeper.getLookControl().setLookAt(player, 30, 30);
            if (--pathCooldown > 0) return;
            pathCooldown = 10;
            double distance = creeper.position().subtract(player.position()).horizontalDistance();
            if (distance < 12) {
                creeper.getNavigation().stop();
                var away = DefaultRandomPos.getPosAway(creeper, 16, 7, player.position());
                if (away != null && away.subtract(player.position()).horizontalDistance() >= 10)
                    creeper.getNavigation().moveTo(away.x, away.y, away.z, 1);
            } else if (distance > 14) {
                var away = creeper.position().subtract(player.position()).multiply(1, 0, 1).normalize().scale(13);
                var destination = player.position().add(away);
                creeper.getNavigation().moveTo(destination.x, destination.y, destination.z, 1);
            }
            else creeper.getNavigation().stop();
        }
    }

    static final class State implements AutoCloseable {
        final Creeper creeper;
        LivingEntity victim;
        Vec3 anchor, direction;
        int waveTick;
        State(Creeper creeper) { this.creeper = creeper; }
        void tick() {
            if (!creeper.isAlive() || creeper.isRemoved()) { close(); return; }
            if (WeakPoints.stunned(creeper)) { close(); return; }
            var player = MobVariant.attackTarget(creeper);
            if (player == null || !creeper.getSensing().hasLineOfSight(player)) { close(); return; }
            if (victim != player) { close(); victim = player; }
            var level = (ServerLevel)creeper.level();
            if (waveTick == 0) {
                anchor = player.position();
                double angle = creeper.getRandom().nextDouble() * Math.PI * 2;
                direction = new Vec3(Math.cos(angle), 0, Math.sin(angle));
            }
            if (waveTick < SHOT_INTERVAL * SHOTS && waveTick % SHOT_INTERVAL == 0) {
                var at = anchor.add(direction.scale(10 - waveTick / SHOT_INTERVAL * 5));
                Vec3 center = surfaceCenter(level, at);
                if (center != null) {
                    WorldAttacks.add(level, new SphereAttack(creeper, center));
                    WorldAttacks.add(level, new CastRay(creeper, center));
                }
            }
            waveTick = (waveTick + 1) % WAVE_PERIOD;
        }
        @Override public void close() {
            victim = null; waveTick = 0; anchor = null; direction = null;
        }
    }

    static final class SphereAttack implements WorldAttacks.Effect {
        final Creeper owner;
        final WarningSphere sphere;
        private final ServerLevel level;
        SphereAttack(Creeper owner, Vec3 center) {
            this.owner = owner; level = (ServerLevel) owner.level(); sphere = new WarningSphere(level, center);
        }
        @Override public boolean tick() {
            if (!sphere.tick()) return false;
            blast(level, sphere.center(), owner);
            return true;
        }
        @Override public void close() { sphere.close(); }
    }

    private static final class CastRay implements WorldAttacks.Effect {
        private final Creeper caster;
        private final ServerLevel level;
        private final Vec3 end;
        private Vec3 start;
        private final long started;
        private final IdentityHashMap<ServerPlayer, WorldBeam> views = new IdentityHashMap<>();
        CastRay(Creeper caster, Vec3 end) {
            this.caster = caster; this.level = (ServerLevel) caster.level(); this.end = end;
            this.start = caster.getEyePosition(); this.started = level.getGameTime();
            tick();
        }
        @Override public boolean tick() {
            if (level.getGameTime() - started >= 5) return true;
            if (caster.isAlive() && !caster.isRemoved() && caster.level() == level) start = caster.getEyePosition();
            var iterator = views.entrySet().iterator();
            while (iterator.hasNext()) {
                var entry = iterator.next();
                if (entry.getKey().isRemoved() || entry.getKey().level() != level
                        || !WorldBeam.inRange(entry.getKey(), start, end)) { entry.getValue().close();iterator.remove(); }
            }
            for (var player : level.players()) if (WorldBeam.inRange(player, start, end)) {
                var beam = views.computeIfAbsent(player, viewer -> {
                    var created = new WorldBeam(viewer, Govnoshevanie2.id("creeper_attack_laser"));
                    created.style(.24f, 0xff8e32);created.startFade(started);return created;
                });
                beam.update(start, end);
            }
            return false;
        }
        @Override public void close() { views.values().forEach(WorldBeam::close); views.clear(); }
    }

    /** Search the seven-block vertical interval in already loaded chunks, including partial top faces. */
    static Vec3 surfaceCenter(ServerLevel level, Vec3 playerPlane) {
        double start = playerPlane.y + 6, bottom = start - 6;
        int x = (int)Math.floor(playerPlane.x), z = (int)Math.floor(playerPlane.z);
        var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null) return null;
        for (int y = Math.min((int)Math.floor(start), level.getMaxY()-1);
                y >= Math.max((int)Math.floor(bottom)-1, level.getMinY()); y--) {
            var pos = new BlockPos(x, y, z);
            if (!level.getWorldBorder().isWithinBounds(pos)) return null;
            var state = chunk.getBlockState(pos);
            double surface = Double.NEGATIVE_INFINITY;
            for (var box : state.getCollisionShape(level, pos).toAabbs()) {
                double px = playerPlane.x - x, pz = playerPlane.z - z, top = y + box.maxY;
                if (px >= box.minX && px <= box.maxX && pz >= box.minZ && pz <= box.maxZ
                        && top <= start + 1e-6 && top >= bottom - 1e-6)
                    surface = Math.max(surface, top);
            }
            if (surface != Double.NEGATIVE_INFINITY) return new Vec3(playerPlane.x, surface + 1, playerPlane.z);
        }
        return playerPlane.add(0, 1, 0);
    }

    static float damage(double distance) { return (float)(16 - 14 * Math.clamp(distance / 2, 0, 1)); }

    static void blast(ServerLevel level, Vec3 center, Creeper owner) {
        ExplosionAbsorption.capture(level, center, 2);
        var source = new CenteredExplosion(level.damageSources().explosion(owner, owner), owner, center);
        // Geometry query only: walls never attenuate this explicitly telegraphed blast.
        for (var entity : level.getEntities((Entity)null, new AABB(center, center).inflate(2),
                entity -> CrimsonCircle.isCombatTarget(entity) && !entity.isRemoved() && !entity.isSpectator())) {
            var box = entity.getBoundingBox();
            double dx = Math.max(box.minX-center.x, Math.max(0, center.x-box.maxX));
            double dy = Math.max(box.minY-center.y, Math.max(0, center.y-box.maxY));
            double dz = Math.max(box.minZ-center.z, Math.max(0, center.z-box.maxZ));
            double distance = Math.sqrt(dx*dx + dy*dy + dz*dz);
            if (distance > 2) continue;
            var motion = entity.getDeltaMovement();
            entity.hurtServer(level, source, damage(distance));
            if (entity.isRemoved()) continue;
            var direction = box.getCenter().subtract(center);
            direction = direction.lengthSqr() < 1e-8 ? new Vec3(0, 1, 0) : direction.normalize();
            entity.setDeltaMovement(motion.add(direction.scale(1 - distance / 2)).add(0, 1, 0));
            entity.syncVelocity = true;
            if (entity instanceof ServerPlayer player) player.connection.send(new ClientboundSetEntityMotionPacket(entity));
        }
        level.sendParticles(ParticleTypes.EXPLOSION, center.x, center.y, center.z, 8, .7, .7, .7, .05);
        level.playSound(null, BlockPos.containing(center), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE,
                1, .9f + level.getRandom().nextFloat() * .2f);
        level.gameEvent(owner,net.minecraft.world.level.gameevent.GameEvent.EXPLODE,center);
    }

    private static final class CenteredExplosion extends DamageSource {
        private final Vec3 center;
        CenteredExplosion(DamageSource original, Entity owner, Vec3 center) {
            super(original.typeHolder(), owner, owner); this.center = center;
        }
        @Override public Vec3 getSourcePosition() { return center; }
    }
}
