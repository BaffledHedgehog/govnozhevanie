package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.*;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.boss.enderdragon.*;
import net.minecraft.world.entity.boss.enderdragon.phases.*;
import net.minecraft.world.entity.monster.Endermite;
import net.minecraft.world.entity.projectile.hurtingprojectile.DragonFireball;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Native dragon phases and projectiles, with per-entity state and no world-wide entity scan. */
public final class EndDragonMechanics {
    private static final MobVariant PHANTOM = new MobVariant("phantom_dragon", "phantom_dragon_health", EntityTypes.ENDER_DRAGON);
    private static final MobVariant MITE = new MobVariant("dragon_endermite", "dragon_endermite_health", EntityTypes.ENDERMITE);
    private static final AttachmentType<UUID> OWNER = AttachmentRegistry.createPersistent(Govnoshevanie2.id("phantom_dragon_owner"), UUIDUtil.CODEC);
    private static final AttachmentType<Long> CYCLE = AttachmentRegistry.createPersistent(Govnoshevanie2.id("phantom_dragon_cycle"), Codec.LONG);
    private static final AttachmentType<State> STATE = AttachmentRegistry.create(Govnoshevanie2.id("dragon_attack_state"));
    private static final double COS_SPREAD = Math.cos(Math.toRadians(22.5));

    private static final class State {
        long nextCharge, nextLanding, nextMite;
        int missingOwnerTicks;
        final List<EnderDragon> copies = new ArrayList<>(5);
    }
    private EndDragonMechanics() {}
    public static boolean isPhantom(EnderDragon dragon) { return PHANTOM.matches(dragon); }
    public static boolean isDragonMite(Entity entity) { return MITE.matches(entity); }
    public static void preparePhantomSummon(CompoundTag data) { PHANTOM.prepareSummon(data); }
    public static void prepareMiteSummon(CompoundTag data) { MITE.prepareSummon(data); }
    private static State state(EnderDragon dragon) {
        return ((AttachmentTarget)dragon).getAttachedOrCreate(STATE, State::new);
    }
    private static long cycle(EnderDragon dragon) {
        return ((AttachmentTarget)dragon).getAttachedOrElse(CYCLE, 0L);
    }
    public static void initialize() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            // Registration only: never change block/chunk state from a load callback.
            if (entity instanceof EnderDragon dragon && isPhantom(dragon)) configurePhantom(dragon);
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (entity instanceof EnderDragon dragon) {
                UUID owner = ((AttachmentTarget)dragon).getAttached(OWNER);
                if (owner != null && level.getEntity(owner) instanceof EnderDragon parent)
                    state(parent).copies.remove(dragon);
            }
        });
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((victim, source, amount) ->
                !isDragonMite(victim) || !isDragonDamage(source));
    }
    private static void configurePhantom(EnderDragon dragon) {
        PHANTOM.health(dragon, 1, 1);
        dragon.setDragonFight(null);
        dragon.nearestCrystal = null;
        if (!dragon.hasCustomName()) dragon.setCustomName(Component.translatable("entity.govnoshevanie2.phantom_dragon"));
    }
    public static boolean isDragonBody(Entity entity) {
        return entity instanceof EnderDragon || entity instanceof EnderDragonPart;
    }
    private static boolean isDragonDamage(DamageSource source) {
        return isDragonBody(source.getEntity()) || isDragonBody(source.getDirectEntity())
                || source.getDirectEntity() instanceof DragonFireball ball && isDragonBody(ball.getOwner());
    }
    public static List<Entity> dragonContacts(List<Entity> original) {
        boolean found = false;
        for (var entity : original) if (isDragonMite(entity)) { found = true; break; }
        if (!found) return original;
        var result = new ArrayList<Entity>(original.size());
        for (var entity : original) if (!isDragonMite(entity)) result.add(entity);
        return result;
    }
    public static EnderDragonPhase<?> allowedPhase(EnderDragon dragon, EnderDragonPhase<?> requested) {
        if (!isPhantom(dragon) || requested == EnderDragonPhase.CHARGING_PLAYER) return requested;
        return EnderDragonPhase.HOLDING_PATTERN;
    }
    private static boolean portalApproach(EnderDragonPhase<?> phase) {
        return phase == EnderDragonPhase.LANDING_APPROACH || phase == EnderDragonPhase.LANDING;
    }
    public static void phaseChanged(EnderDragon dragon, DragonPhaseInstance previous, DragonPhaseInstance current) {
        if (isPhantom(dragon) || !(dragon.level() instanceof ServerLevel level) || !level.dimension().equals(Level.END)
                || level.getEntity(dragon.getUUID()) != dragon) return;
        var phase = current.getPhase();
        if (portalApproach(phase) || phase == EnderDragonPhase.DYING) clearCopies(dragon);
        if (!dragon.isNoAi() && phase == EnderDragonPhase.TAKEOFF && previous != null && previous.isSitting()) {
            spawnCopies(dragon, level, dragon.getRandom().nextInt(6));
            state(dragon).nextLanding = level.getGameTime() + landingDelay(dragon);
        }
    }
    private static void clearCopies(EnderDragon dragon) {
        ((AttachmentTarget)dragon).setAttached(CYCLE, cycle(dragon) + 1);
        var copies = state(dragon).copies;
        while (!copies.isEmpty()) copies.removeLast().discard();
    }
    static void spawnCopies(EnderDragon dragon, ServerLevel level, int count) {
        clearCopies(dragon);
        long cycle = cycle(dragon);
        for (int i = 0; i < Math.min(5, Math.max(0, count)); i++) {
            var copy = EntityTypes.ENDER_DRAGON.create(level, EntitySpawnReason.TRIGGERED);
            if (copy == null) continue;
            PHANTOM.mark(copy);
            ((AttachmentTarget)copy).setAttached(OWNER, dragon.getUUID());
            ((AttachmentTarget)copy).setAttached(CYCLE, cycle);
            configurePhantom(copy);
            double angle = 2 * Math.PI * i / Math.max(1, count);
            Vec3 position = dragon.position().add(Math.cos(angle) * 10, 5 + i, Math.sin(angle) * 10);
            if (!level.hasChunkAt(net.minecraft.core.BlockPos.containing(position))) continue;
            copy.snapTo(position.x, position.y, position.z, dragon.getYRot(), dragon.getXRot());
            copy.setFightOrigin(dragon.getFightOrigin());
            copy.getPhaseManager().setPhase(EnderDragonPhase.HOLDING_PATTERN);
            if (level.addFreshEntity(copy)) state(dragon).copies.add(copy);
        }
    }
    /** Called before the native phase tick, so copies never execute a firing or landing phase. */
    public static void beforeTick(EnderDragon dragon) {
        if (!(dragon.level() instanceof ServerLevel level)) return;
        var state = state(dragon);
        boolean phantom = isPhantom(dragon);
        if (phantom) {
            dragon.setDragonFight(null);
            dragon.nearestCrystal = null;
            UUID ownerId = ((AttachmentTarget)dragon).getAttached(OWNER);
            if (ownerId != null) {
                Entity owner = level.getEntity(ownerId);
                if (!(owner instanceof EnderDragon parent)) {
                    if (++state.missingOwnerTicks >= 100) dragon.discard();
                    return;
                }
                state.missingOwnerTicks = 0;
                var phase = parent.getPhaseManager().getCurrentPhase();
                if (!parent.isAlive() || cycle(parent) != cycle(dragon) || portalApproach(phase.getPhase())
                        || phase.isSitting() || phase.getPhase() == EnderDragonPhase.DYING) {
                    dragon.discard(); return;
                }
                var copies = state(parent).copies;
                if (!copies.contains(dragon)) {
                    if (copies.size() >= 5) { dragon.discard(); return; }
                    copies.add(dragon);
                }
            }
            var phase = dragon.getPhaseManager().getCurrentPhase().getPhase();
            if (phase != EnderDragonPhase.HOLDING_PATTERN && phase != EnderDragonPhase.CHARGING_PLAYER)
                dragon.getPhaseManager().setPhase(EnderDragonPhase.HOLDING_PATTERN);
        }
        if (!level.dimension().equals(Level.END) || !dragon.isAlive() || dragon.isRemoved() || dragon.isNoAi()) return;
        long now = level.getGameTime();
        var phase = dragon.getPhaseManager().getCurrentPhase();
        if (!phantom && phase.isSitting()) {
            if (state.nextMite == 0) state.nextMite = now + 5;
            if (now >= state.nextMite) {
                state.nextMite = now + 5;
                var target = nearestPlayer(level, dragon);
                if (target != null) launchMite(level, dragon, target);
            }
        } else state.nextMite = 0;
        if (state.nextCharge == 0) state.nextCharge = now + (phantom
                ? 60 + dragon.getRandom().nextInt(61) : 200 + dragon.getRandom().nextInt(201));
        if (!phantom && state.nextLanding == 0) state.nextLanding = now + landingDelay(dragon);
        var phaseType = phase.getPhase();
        // Keep a ready charge queued through phases that need to finish their native actions.
        boolean chargeEligible = phaseType == EnderDragonPhase.HOLDING_PATTERN
                || phantom && (phaseType == EnderDragonPhase.STRAFE_PLAYER || phaseType == EnderDragonPhase.TAKEOFF);
        if (chargeEligible && now >= state.nextCharge) {
            var target = phantom ? nearestPlayer(level, dragon) : nearestCombatPlayer(level, dragon);
            if (target != null) {
                state.nextCharge = now + chargeDelay(dragon, phantom);
                dragon.getPhaseManager().setPhase(EnderDragonPhase.CHARGING_PLAYER);
                dragon.getPhaseManager().getPhase(EnderDragonPhase.CHARGING_PLAYER).setTarget(target.getBoundingBox().getCenter());
                return;
            }
        }
        if (!phantom && phaseType == EnderDragonPhase.HOLDING_PATTERN && now >= state.nextLanding) {
            // Enter the native landing approach so its pathing and portal checks still run.
            state.nextLanding = now + landingDelay(dragon);
            dragon.getPhaseManager().setPhase(EnderDragonPhase.LANDING_APPROACH);
        }
    }
    private static int chargeDelay(EnderDragon dragon, boolean phantom) {
        return phantom ? 60 + dragon.getRandom().nextInt(61) : 400 + dragon.getRandom().nextInt(401);
    }
    private static int landingDelay(EnderDragon dragon) {
        return 1_200 + dragon.getRandom().nextInt(601);
    }
    private static ServerPlayer nearestPlayer(ServerLevel level, EnderDragon dragon) {
        return nearestPlayer(level, dragon, 128);
    }
    private static ServerPlayer nearestCombatPlayer(ServerLevel level, EnderDragon dragon) {
        return nearestPlayer(level, dragon, 145);
    }
    private static ServerPlayer nearestPlayer(ServerLevel level, EnderDragon dragon, double range) {
        ServerPlayer closest = null; double best = range * range;
        for (var player : level.players()) {
            if (!player.isAlive() || player.isSpectator() || player.isCreative()) continue;
            double distance = player.distanceToSqr(dragon);
            if (distance < best) { best = distance; closest = player; }
        }
        return closest;
    }
    public static Vec3 phantomFlightTarget(EnderDragon dragon, ServerLevel level) {
        var target = nearestPlayer(level, dragon);
        Vec3 center = target == null ? dragon.position() : target.position();
        double angle = dragon.getRandom().nextDouble() * Math.PI * 2;
        double radius = 30 + dragon.getRandom().nextDouble() * 30;
        double y = Math.clamp(Math.max(70, center.y + 15) + dragon.getRandom().nextDouble() * 20,
                level.getMinY() + 16, level.getMaxY() - 16);
        return new Vec3(center.x + Math.cos(angle) * radius, y, center.z + Math.sin(angle) * radius);
    }
    static Endermite launchMite(ServerLevel level, EnderDragon dragon, ServerPlayer target) {
        var mite = EntityTypes.ENDERMITE.create(level, EntitySpawnReason.TRIGGERED);
        if (mite == null) return null;
        MITE.mark(mite);
        Vec3 origin = dragon.position().add(0, 1.5, 0);
        mite.snapTo(origin.x, origin.y, origin.z, dragon.getYRot(), 0);
        mite.setTarget(target);
        mite.setDeltaMovement(target.getEyePosition().subtract(origin).normalize());
        mite.syncVelocity = true;
        return level.addFreshEntity(mite) ? mite : null;
    }
    public static void addFireballs(ServerLevel level, DragonFireball primary) {
        if (!(primary.getOwner() instanceof EnderDragon dragon) || isPhantom(dragon)) return;
        Vec3 axis = primary.getDeltaMovement().normalize();
        if (axis.lengthSqr() < .5) return;
        Vec3 u = (Math.abs(axis.y) < .9 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0)).cross(axis).normalize();
        Vec3 v = axis.cross(u);
        for (int i = 0; i < 7; i++) {
            double cosine = 1 - dragon.getRandom().nextDouble() * (1 - COS_SPREAD);
            double sine = Math.sqrt(Math.max(0, 1 - cosine * cosine));
            double angle = dragon.getRandom().nextDouble() * Math.PI * 2;
            Vec3 direction = axis.scale(cosine).add(u.scale(Math.cos(angle) * sine)).add(v.scale(Math.sin(angle) * sine));
            var ball = new DragonFireball(level, dragon, direction);
            ball.setPos(primary.position());
            level.addFreshEntity(ball);
        }
    }
}
