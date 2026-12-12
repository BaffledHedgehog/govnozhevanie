package dev.govnoshevanie2;

import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityReference;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Persistent, roof-bound Enderman variant with a long-range, mobile melee attack. */
public final class Inverman {
    private static final MobVariant VARIANT = new MobVariant("inverman", "inverman_health_initialized", EntityTypes.ENDERMAN);
    private static final AttachmentType<State> STATE = AttachmentRegistry.create(Govnoshevanie2.id("inverman_runtime"));
    private static final int ATTACK_COOLDOWN = 20;
    private static final double MIN_ATTACK_RANGE = 5.0;
    private static final double MAX_ATTACK_RANGE = 64.0;
    private static final double RETREAT_BELOW = 45.0;
    private static final double PURSUE_ABOVE = 55.0;
    private static final float ATTACK_FACING_LIMIT = 45.0F;

    private Inverman() {}

    public static boolean isInverman(Entity entity) { return VARIANT.matches(entity); }

    public static void markNatural(Enderman enderman) { VARIANT.mark(enderman); }

    public static boolean isEligiblePlayer(ServerPlayer player) {
        return player != null && player.isAlive() && !player.isRemoved() && !player.isSpectator() && !player.isCreative()
                && player.level().dimension() == Level.NETHER
                && Math.max(player.getY(), player.getRootVehicle().getY()) >= 128.0;
    }

    public static void prepareSummon(CompoundTag data) { VARIANT.prepareSummon(data); }

    /** Called before the entity is paired with clients. Ordinary Endermen are never replaced. */
    public static void prepareTracking(Entity entity) {
        if (!(entity instanceof Enderman enderman) || !VARIANT.select(enderman, false)) return;
        VARIANT.health(enderman, 80);
        NetherRoofMobs.clearGeneratedName(enderman);
        if (!(eu.pb4.polymer.core.api.entity.PolymerEntity.get(enderman) instanceof InvermanPresentation))
            eu.pb4.polymer.core.api.entity.PolymerEntityUtils.setPolymerEntity(enderman, new InvermanPresentation(enderman));
        enderman.getGoalSelector().removeAllGoals(goal -> goal instanceof MeleeAttackGoal);
        var target = enderman.getTarget();
        var old = ((AttachmentTarget) enderman).getAttached(STATE);
        if (old == null) {
            old = new State();
            ((AttachmentTarget) enderman).setAttached(STATE, old);
        }
        if (target instanceof ServerPlayer player && eligible(enderman, player)) old.target = player;
    }

    public static void initialize() {
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(Inverman::evadeMelee);
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (entity instanceof Enderman enderman && isInverman(enderman)) {
                if (eu.pb4.polymer.core.api.entity.PolymerEntity.get(enderman) instanceof InvermanPresentation presentation)
                    presentation.close();
                var state = ((AttachmentTarget) enderman).getAttached(STATE);
                if (state != null) state.target = null;
                enderman.setTarget(null);
                enderman.setPersistentAngerTarget(null);
                enderman.setPersistentAngerEndTime(0L);
            }
        });
    }

    /** Called from the Enderman server tick mixin. */
    public static void tick(Enderman enderman) {
        if (!isInverman(enderman) || !(enderman.level() instanceof ServerLevel level)) return;
        if (enderman.isAlive() && !level.players().isEmpty()) {
            var random = enderman.getRandom();
            for (int i = 0; i < 2; i++) level.sendParticles(ParticleTypes.PORTAL,
                    enderman.getX() + (random.nextDouble() - .5) * enderman.getBbWidth(),
                    enderman.getY() + random.nextDouble() * enderman.getBbHeight(),
                    enderman.getZ() + (random.nextDouble() - .5) * enderman.getBbWidth(), 0,
                    (random.nextDouble() - .5) * 2, -random.nextDouble(),
                    (random.nextDouble() - .5) * 2, 1);
        }
        var data = (AttachmentTarget) enderman;
        State state = data.getAttached(STATE);
        if (state == null) {
            state = new State();
            data.setAttached(STATE, state);
        }
        if (!enderman.isAlive() || enderman.isNoAi() || level.dimension() != Level.NETHER) {
            clear(enderman, state);
            return;
        }
        if (WeakPoints.stunned(enderman)) {
            enderman.getNavigation().stop();
            return;
        }

        if (!eligible(enderman, state.target)) state.target = null;
        if (state.target == null && eligible(enderman, enderman.getTarget())) state.target = (ServerPlayer) enderman.getTarget();
        ServerPlayer target = state.target;
        if (target == null) {
            if (enderman.getTarget() != null) enderman.setTarget(null);
            state.blockedTicks = 0;
            return;
        }

        if (enderman.getTarget() != target) enderman.setTarget(target);
        enderman.getLookControl().setLookAt(target, 90.0F, 90.0F);
        boolean seesTarget = enderman.getSensing().hasLineOfSight(target);
        if (seesTarget) state.blockedTicks = 0;
        else if (++state.blockedTicks >= 60) {
            state.blockedTicks = 40;
            teleportPlayerAroundMob(level, target, enderman, 32.0);
        }

        double distanceSqr = enderman.distanceToSqr(target);
        double distance = Math.sqrt(distanceSqr);
        if (--state.moveCooldown <= 0) {
            state.moveCooldown = 8;
            if (distance > PURSUE_ABOVE) {
                enderman.getNavigation().moveTo(target, 1.0);
            } else if (distance < RETREAT_BELOW) {
                Vec3 away = enderman.position().subtract(target.position()).multiply(1.0, 0.0, 1.0);
                if (away.lengthSqr() < 1.0E-6) {
                    double angle = enderman.getRandom().nextDouble() * Math.PI * 2.0;
                    away = new Vec3(Math.cos(angle), 0.0, Math.sin(angle));
                } else away = away.normalize();
                double retreat = Math.min(24.0, Math.max(8.0, PURSUE_ABOVE - distance));
                Vec3 destination = enderman.position().add(away.scale(retreat));
                enderman.getNavigation().moveTo(destination.x, destination.y, destination.z, 1.0);
            } else enderman.getNavigation().stop();
        }

        if (state.attackCooldown > 0) state.attackCooldown--;
        if (seesTarget && canAttackTarget(enderman, target) && state.attackCooldown == 0
                && enderman.doHurtTarget(level, target)) {
            state.attackCooldown = ATTACK_COOLDOWN;
            enderman.swing(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT);
            playTeleportEffect(level, enderman.position().add(0.0, enderman.getBbHeight() * 0.5, 0.0));
            playTeleportEffect(level, target.position().add(0.0, target.getBbHeight() * 0.5, 0.0));
        }
    }

    /** Attack only outside the retreat phase and while both head and body face the target. */
    public static boolean canAttackTarget(Enderman enderman, LivingEntity target) {
        if (target == null) return false;
        double distanceSqr = enderman.distanceToSqr(target);
        if (distanceSqr < RETREAT_BELOW * RETREAT_BELOW
                || distanceSqr < MIN_ATTACK_RANGE * MIN_ATTACK_RANGE
                || distanceSqr > MAX_ATTACK_RANGE * MAX_ATTACK_RANGE) return false;
        double dx = target.getX() - enderman.getX();
        double dz = target.getZ() - enderman.getZ();
        if (dx * dx + dz * dz < 1.0E-6) return false;
        float targetYaw = (float)(Math.atan2(-dx, dz) * Mth.RAD_TO_DEG);
        return Math.abs(Mth.wrapDegrees(targetYaw - enderman.yHeadRot)) <= ATTACK_FACING_LIMIT
                && Math.abs(Mth.wrapDegrees(targetYaw - enderman.yBodyRot)) <= ATTACK_FACING_LIMIT;
    }

    public static LivingEntity filterTarget(Enderman enderman, LivingEntity requested) {
        if (!isInverman(enderman)) return requested;
        State state = ((AttachmentTarget) enderman).getAttached(STATE);
        if (state != null && eligible(enderman, state.target)) return state.target;
        return eligible(enderman, requested) ? requested : null;
    }

    public static EntityReference<LivingEntity> retainAnger(Enderman enderman,
                                                              EntityReference<LivingEntity> requested) {
        if (!isInverman(enderman)) return requested;
        State state = ((AttachmentTarget) enderman).getAttached(STATE);
        if (state != null && eligible(enderman, state.target)) return EntityReference.of(state.target);
        LivingEntity target = EntityReference.getLivingEntity(requested, enderman.level());
        return eligible(enderman, target) ? requested : null;
    }

    private static void clear(Enderman enderman, State state) {
        state.target = null;
        state.blockedTicks = 0;
        state.attackCooldown = 0;
        state.moveCooldown = 0;
        if (enderman.getTarget() != null) enderman.setTarget(null);
        enderman.getNavigation().stop();
    }

    private static boolean eligible(Enderman enderman, LivingEntity target) {
        return target instanceof ServerPlayer player && eligible(enderman, player);
    }

    private static boolean eligible(Enderman enderman, ServerPlayer player) {
        return isEligiblePlayer(player) && player.level() == enderman.level();
    }

    private static boolean evadeMelee(LivingEntity victim, DamageSource source, float amount) {
        if (!(victim instanceof Enderman enderman) || !isInverman(enderman)
                || source.is(DamageTypeTags.IS_PROJECTILE)
                || !(source.getDirectEntity() instanceof ServerPlayer attacker)
                || !eligible(enderman, attacker) || enderman.getRandom().nextFloat() >= 0.25F
                || !(enderman.level() instanceof ServerLevel level)) return true;
        teleportPlayerAroundMob(level, attacker, enderman, 32.0);
        return true;
    }

    private static boolean teleportPlayerAroundMob(ServerLevel level, ServerPlayer player, Enderman mob, double radius) {
        Vec3 destination = SafeTeleport.find(level, mob, radius, 1.0, player, 7.0);
        if (destination == null || destination.distanceToSqr(mob.position()) > radius * radius
                || !SafeTeleport.isSafe(level, player, destination)) return false;
        Vec3 from = player.position().add(0.0, player.getBbHeight() * 0.5, 0.0);
        if (!player.teleportTo(level, destination.x, destination.y, destination.z,
                java.util.Set.of(), player.getYRot(), player.getXRot(), true)) return false;
        player.fallDistance = 0.0F;
        playTeleportEffect(level, from);
        playTeleportEffect(level, player.position().add(0.0, player.getBbHeight() * 0.5, 0.0));
        return true;
    }

    private static void playTeleportEffect(ServerLevel level, Vec3 position) {
        InvermanSounds.teleportAt(level,position);
        level.sendParticles(ParticleTypes.PORTAL, position.x, position.y, position.z, 24, 0.45, 0.75, 0.45, 0.1);
    }

    private static final class State {
        ServerPlayer target;
        int attackCooldown;
        int moveCooldown;
        int blockedTicks;
    }
}
