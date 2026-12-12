package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.entity.PolymerEntity;
import eu.pb4.polymer.core.api.entity.PolymerEntityUtils;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EntityReference;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** One native enderman, one persisted roll; combat only ticks on this loaded mob. */
public final class Ronin {
    public static final ResourceKey<LootTable> LOOT = ResourceKey.create(Registries.LOOT_TABLE,
            Govnoshevanie2.id("entities/ronin"));
    private static final MobVariant VARIANT = new MobVariant("ronin", "ronin_health_initialized", EntityTypes.ENDERMAN);
    private static final AttachmentType<UUID> CLONE_OWNER = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("ronin_clone_owner"), UUIDUtil.CODEC);
    private static final AttachmentType<State> RUNTIME = AttachmentRegistry.create(Govnoshevanie2.id("ronin_runtime"));
    private static final Identifier CHASE_SPEED = Govnoshevanie2.id("ronin_chase");
    private static final Identifier MELEE_SPEED = Govnoshevanie2.id("ronin_melee");
    private static final Identifier MELEE_DAMAGE = Govnoshevanie2.id("ronin_melee_damage");
    private static final Identifier CLONE_SPEED = Govnoshevanie2.id("ronin_clone_speed");
    private static final UUID STANDALONE_CLONE = new UUID(0, 0);
    public enum Phase { IDLE, DRAW, STANCE, SLASH, DASH_CHARGE, DASH, STORM, CHASE, MELEE, ORBIT, RECOVERY_MELEE }
    private Ronin() {}
    public static boolean isRonin(Entity entity) { return VARIANT.matches(entity); }
    public static boolean isClone(Entity entity) {
        return entity.getType() == EntityTypes.ENDERMAN && ((AttachmentTarget) entity).hasAttached(CLONE_OWNER);
    }
    public static State state(Enderman entity) { return ((AttachmentTarget) entity).getAttached(RUNTIME); }
    public static void prepareSummon(CompoundTag data) { VARIANT.prepareSummon(data); }
    public static void prepareCloneSummon(CompoundTag data) {
        VARIANT.prepareSummon(data);
        data.getCompoundOrEmpty(AttachmentTarget.NBT_ATTACHMENT_KEY).put(CLONE_OWNER.identifier().toString(),
                UUIDUtil.CODEC.encodeStart(NbtOps.INSTANCE, STANDALONE_CLONE).getOrThrow());
    }
    public static void prepareTracking(Entity entity) {
        if (!(entity instanceof Enderman enderman)) return;
        if (Inverman.isInverman(entity)) return;
        if (isClone(enderman)) VARIANT.mark(enderman);
        if (!VARIANT.select(enderman)) return;
        var previous = state(enderman);
        if (previous != null) previous.close();
        double maximum = isClone(enderman) ? 1 : 240;
        float previousMaximum = enderman.getMaxHealth();
        float healthRatio = enderman.getHealth() / previousMaximum;
        VARIANT.health(enderman, maximum);
        if (previousMaximum != maximum) enderman.setHealth((float) maximum * Math.min(1, healthRatio));
        var attack=enderman.getAttribute(Attributes.ATTACK_DAMAGE);
        if(isClone(enderman))attack.removeModifier(MELEE_DAMAGE);
        else if(!attack.hasModifier(MELEE_DAMAGE))attack.addPermanentModifier(new AttributeModifier(
                MELEE_DAMAGE,.3,AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        if (isClone(enderman)) {
            var speed = enderman.getAttribute(Attributes.MOVEMENT_SPEED);
            if (!speed.hasModifier(CLONE_SPEED)) speed.addPermanentModifier(new AttributeModifier(
                    CLONE_SPEED, .25, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
        enderman.getGoalSelector().removeAllGoals(goal -> goal instanceof CombatGoal || goal instanceof CombatMeleeGoal);
        if (!isClone(enderman)) {
            enderman.getGoalSelector().addGoal(0, new CombatGoal(enderman));
            enderman.getGoalSelector().addGoal(0, new CombatMeleeGoal(enderman));
        }
        ((AttachmentTarget) enderman).setAttached(RUNTIME, new State(enderman));
        if (PolymerEntity.get(enderman) instanceof RoninPresentation presentation) presentation.close();
        PolymerEntityUtils.setPolymerEntity(enderman, new RoninPresentation(enderman));
    }
    public static void initialize() {
        PolymerEntityUtils.registerPolymerEntityConstructor(EntityTypes.ENDERMAN,
                entity -> Inverman.isInverman(entity) ? new InvermanPresentation(entity)
                        : isRonin(entity) ? new RoninPresentation(entity) : null);
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((victim,source,amount)-> {
            if (source.is(DamageTypes.FELL_OUT_OF_WORLD) && victim instanceof Enderman owner
                    && isRonin(owner) && !isClone(owner)) {
                recoverFallDamage(owner, Math.max(11, owner.fallDistance)); return false;
            }
            return !(source.getEntity() instanceof Enderman owner) || !isRonin(owner) || canDamage(victim);
        });
        ServerLivingEntityEvents.AFTER_DAMAGE.register((victim, source, base, damage, blocked) -> {
            if (damage > 0 && !blocked && victim instanceof Enderman enderman && !isClone(enderman)) {
                var state = state(enderman);
                if (state != null && !WeakPoints.stunned(enderman) && source.getEntity() instanceof LivingEntity attacker && validTarget(attacker, enderman)) {
                    state.acquire(attacker);
                    if (state.phase == Phase.IDLE) state.enter(Phase.DRAW);
                }
            }
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((victim, source) -> {
            if (!(victim instanceof Enderman enderman) || !isRonin(enderman)) return;
            var level = (ServerLevel) enderman.level();
            if (isClone(enderman)) {
                RoninClones.get(level).removed(((AttachmentTarget) enderman).getAttached(CLONE_OWNER),
                        enderman.getUUID(), source.getEntity() instanceof Player);
                smoke(enderman);
            } else RoninClones.get(level).retire(level, enderman.getUUID());
            var state = state(enderman);
            if (state != null) state.close();
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (!(entity instanceof Enderman enderman) || !isRonin(entity)) return;
            var state = state(enderman);
            if (state != null) state.close();
            if (PolymerEntity.get(entity) instanceof RoninPresentation presentation) presentation.close();
            if (!isClone(entity) && entity.getRemovalReason() != null && entity.getRemovalReason().shouldDestroy())
                RoninClones.get(level).retire(level, entity.getUUID());
        });
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (!isClone(entity) || !(entity instanceof Enderman clone)) return;
            UUID parent = ((AttachmentTarget) entity).getAttached(CLONE_OWNER);
            if (STANDALONE_CLONE.equals(parent)) return;
            var group = RoninClones.get(level).group(parent);
            if (group == null || !group.clones.contains(entity.getUUID())) dissolve(clone);
        });
    }
    private static boolean validTarget(LivingEntity target, Enderman owner) {
        return target != null && target.isAlive() && !target.isRemoved() && target.level() == owner.level()
                && canDamage(target) && !target.isSpectator() && !(target instanceof Player player && player.isCreative());
    }
    static boolean canDamage(LivingEntity target){return (target instanceof Mob || target instanceof Player) && !(target instanceof Enemy);}

    public static LivingEntity filterTarget(Enderman owner,LivingEntity requested){
        if(WeakPoints.stunned(owner))return null;
        if(!isRonin(owner) || requested==null || canDamage(requested))return requested;
        var state=state(owner);return state!=null && validTarget(state.target,owner)?state.target:null;
    }
    /** Keep native persistent anger through vanilla goal resets and temporary unloaded targets. */
    public static EntityReference<LivingEntity> retainAnger(Enderman owner,EntityReference<LivingEntity> requested){
        if(WeakPoints.stunned(owner))return null;
        if(!isRonin(owner) || isClone(owner))return requested;
        var old=owner.getPersistentAngerTarget();
        var target=EntityReference.getLivingEntity(requested!=null?requested:old,owner.level());
        var state=state(owner);
        if(requested!=null && target!=null && !canDamage(target))return old;
        if(target==null && state!=null && state.target!=null && old!=null && old.matches(state.target))target=state.target;
        if(target!=null && (!target.isAlive() || target.isSpectator() || !canDamage(target)
                || target instanceof Player player && player.isCreative())){
            if(requested!=null && state!=null && validTarget(state.target,owner))return EntityReference.of(state.target);
            return null;
        }
        return requested==null?old:requested;
    }
    public static void provoked(Enderman owner,DamageSource source){
        if(WeakPoints.stunned(owner))return;
        if(!isRonin(owner) || isClone(owner) || !(source.getEntity() instanceof LivingEntity attacker) || !validTarget(attacker,owner))return;
        var state=state(owner);if(state==null){prepareTracking(owner);state=state(owner);}
        state.acquire(attacker);if(state.phase==Phase.IDLE)state.enter(Phase.DRAW);
    }
    /** Projectile immunity is native; the special counter is only armed in combat. */
    public static boolean projectile(Enderman owner, DamageSource source) {
        if(WeakPoints.stunned(owner))return false;
        var state = state(owner);
        if (state == null || isClone(owner)) return false;
        LivingEntity attacker = source.getEntity() instanceof LivingEntity living ? living : state.target;
        if (validTarget(attacker, owner)) {
            state.acquire(attacker);
            if (state.phase != Phase.IDLE && state.phase != Phase.DRAW && state.phase != Phase.DASH
                    && state.phase != Phase.DASH_CHARGE && state.phase != Phase.ORBIT) {
                state.beginDash(state.phase == Phase.RECOVERY_MELEE);
                return true;
            }
        }
        if (state.phase != Phase.IDLE) {
            var destination = SafeTeleport.find((ServerLevel) owner.level(), owner, 10, 1, null, 0);
            if (destination != null) state.teleport(destination);
            return true;
        }
        // An idle Ronin still performs the ordinary projectile dodge.
        return false;
    }
    public static boolean suppressTeleport(Enderman owner) {
        if(WeakPoints.stunned(owner))return true;
        var state = state(owner);
        return isClone(owner) || state != null && !state.intentionalTeleport && state.phase != Phase.IDLE;
    }
    public static void tick(Enderman entity) {
        var state = state(entity);
        if (state != null) state.tick();
    }
    public static boolean recoverFallDamage(LivingEntity entity, double distance) {
        if (!(entity instanceof Enderman owner) || !isRonin(owner) || isClone(owner) || distance <= 10) return false;
        var state = state(owner);
        if (state == null) { prepareTracking(owner); state = state(owner); }
        if (state != null) state.recoverFall(distance);
        return true;
    }
    public static void escapeTransport(Enderman owner) {
        var state = state(owner);
        if (state == null) { prepareTracking(owner); state = state(owner); }
        owner.stopRiding();
        if (state == null) return;
        LivingEntity target = validTarget(state.target, owner) ? state.target : owner.getTarget();
        if (validTarget(target, owner)) { state.acquire(target); state.beginDash(false); }
        else {
            var destination = SafeTeleport.find((ServerLevel) owner.level(), owner, 10, 2, null, 0);
            if (destination != null) state.teleport(destination);
        }
    }
    static void smoke(Enderman clone) {
        var level = (ServerLevel) clone.level();
        var random = clone.getRandom();
        for (int i = 0; i < 10; i++) level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE,
                clone.getX() + (random.nextDouble() - .5) * clone.getBbWidth(),
                clone.getY() + random.nextDouble() * clone.getBbHeight(),
                clone.getZ() + (random.nextDouble() - .5) * clone.getBbWidth(), 0,
                (random.nextDouble() - .5) * .08, .04 + random.nextDouble() * .08,
                (random.nextDouble() - .5) * .08, 1);
    }
    static void dissolve(Enderman clone) { smoke(clone); clone.discard(); }

    private static final class CombatGoal extends Goal {
        final Enderman owner;
        CombatGoal(Enderman owner) { this.owner = owner; setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        @Override public boolean canUse() {
            var state = state(owner);
            return state != null && state.stationary() && validTarget(state.target, owner);
        }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void tick() {
            var state = state(owner);
            if (state != null && state.stationary()) owner.getNavigation().stop();
        }
        @Override public void stop() { owner.getNavigation().stop(); }
    }

    /** Native path following, repathing, swings and attack cooldown; phase gates only. */
    private static final class CombatMeleeGoal extends MeleeAttackGoal {
        private final Enderman owner;
        CombatMeleeGoal(Enderman owner) { super(owner, 1, true); this.owner = owner; }
        private boolean enabled() {
            var state=state(owner);
            return state!=null && (state.phase==Phase.CHASE || state.phase==Phase.MELEE || state.phase==Phase.RECOVERY_MELEE);
        }
        @Override public boolean canUse() { return enabled() && super.canUse(); }
        @Override public boolean canContinueToUse() { return enabled() && super.canContinueToUse(); }
    }

    public static final class State implements AutoCloseable {
        final Enderman owner;
        final ServerLevel level;
        public Phase phase = Phase.IDLE;
        public int age;
        public float swing;
        public int swingSide = 1;
        LivingEntity target;
        boolean intentionalTeleport, recoveryDash;
        private Phase afterChase = Phase.MELEE;
        private RoninTelegraph telegraph;
        private final ArrayList<RoninBlade> blades = new ArrayList<>(12);
        private final ArrayList<RoninPresentation.Echo> echoes = new ArrayList<>(4);
        private final Set<Integer> dashHits = new HashSet<>();
        private Vec3 dashOrigin, dashVector;
        private RoninPatterns.Pattern pattern;
        private RoninPatterns.Variation variation;
        private Vec3 stormOrigin;
        private int emitted;
        private double orbitAngle;
        private Vec3 safeGround;
        private int fallRetry;
        State(Enderman owner) { this.owner = owner; level = (ServerLevel) owner.level();target=EntityReference.getLivingEntity(owner.getPersistentAngerTarget(),level); }
        void acquire(LivingEntity attacker){
            target=attacker;owner.setTarget(attacker);
            var old=owner.getPersistentAngerTarget();
            if(old==null || !old.matches(attacker))owner.setPersistentAngerTarget(EntityReference.of(attacker));
            owner.setPersistentAngerEndTime(Long.MAX_VALUE);
        }
        boolean stationary() {
            return phase != Phase.IDLE && phase != Phase.CHASE && phase != Phase.MELEE && phase != Phase.RECOVERY_MELEE;
        }
        void enter(Phase next) {
            if (telegraph != null) { telegraph.close(); telegraph = null; }
            phase = next; age = 0;
            if(stationary())owner.getNavigation().stop();
            owner.getAttribute(Attributes.MOVEMENT_SPEED).removeModifier(CHASE_SPEED);
            owner.getAttribute(Attributes.MOVEMENT_SPEED).removeModifier(MELEE_SPEED);
            if (next == Phase.CHASE) owner.getAttribute(Attributes.MOVEMENT_SPEED).addTransientModifier(
                    new AttributeModifier(CHASE_SPEED, .4, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            if (next == Phase.MELEE || next == Phase.RECOVERY_MELEE) owner.getAttribute(Attributes.MOVEMENT_SPEED).addTransientModifier(
                    new AttributeModifier(MELEE_SPEED, -.2, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            if (next == Phase.DRAW || next == Phase.DASH_CHARGE) RoninSounds.play(owner, Content.RONIN_EXECUTE_PREPARE);
            if (next == Phase.DRAW) telegraph = RoninTelegraph.circle(owner, 4);
            if (next == Phase.STORM) {
                emitted = 0; stormOrigin = owner.position();
                pattern = RoninPatterns.Pattern.values()[owner.getRandom().nextInt(4)];
                variation = RoninPatterns.variation(owner.getRandom().nextLong());
            }
        }
        void tick() {
            if (!owner.isAlive()) return;
            if (!isClone(owner)) {
                if (fallRetry > 0) fallRetry--;
                if (owner.onGround() && SafeTeleport.isSafeLanding(level, owner, owner.position())) safeGround = owner.position();
                if (recoverFall(owner.fallDistance)) return;
            }
            if (owner.isNoAi()) return;
            if (isClone(owner)) {
                UUID parent = ((AttachmentTarget) owner).getAttached(CLONE_OWNER);
                if (STANDALONE_CLONE.equals(parent)) return;
                var group = RoninClones.get(level).group(parent);
                if (group == null || !group.clones.contains(owner.getUUID())) { dissolve(owner); return; }
                var actualOwner = level.getEntity(parent);
                if (actualOwner instanceof Enderman ronin && validTarget(ronin.getTarget(), owner)
                        && owner.getTarget() != ronin.getTarget()) owner.setTarget(ronin.getTarget());
                return;
            }
            swing = Math.max(0, swing - .34f);
            for (int i = blades.size() - 1; i >= 0; i--) if (blades.get(i).tick()) blades.remove(i).close();
            for (int i = echoes.size() - 1; i >= 0; i--) if (echoes.get(i).tick()) echoes.remove(i).close();
            if (WeakPoints.stunned(owner)) {
                if (telegraph != null) { telegraph.close(); telegraph = null; }
                owner.getAttribute(Attributes.MOVEMENT_SPEED).removeModifier(CHASE_SPEED);
                owner.getAttribute(Attributes.MOVEMENT_SPEED).removeModifier(MELEE_SPEED);
                target = null; phase = Phase.IDLE; age = 0;
                return;
            }
            if (!validTarget(target, owner)) target = EntityReference.getLivingEntity(owner.getPersistentAngerTarget(),level);
            if (!validTarget(target, owner)) target = MobVariant.attackTarget(owner);
            if (!validTarget(target, owner)) {
                if (phase != Phase.IDLE) { close(); owner.getNavigation().stop(); }
                if(owner.getPersistentAngerTarget()!=null)owner.setPersistentAngerEndTime(Long.MAX_VALUE);
                return;
            }
            // Enderman's ordinary anger and target goals must not forget a running-away target.
            acquire(target);
            owner.getLookControl().setLookAt(target, 90, 90);
            if (phase == Phase.IDLE) {
                enter(RoninClones.get(level).group(owner.getUUID()) != null ? Phase.ORBIT : Phase.DRAW);
            }
            if (phase != Phase.CHASE && phase != Phase.DASH && phase != Phase.DASH_CHARGE && phase != Phase.ORBIT
                    && owner.distanceToSqr(target) > 400) {
                afterChase = phase == Phase.RECOVERY_MELEE ? Phase.RECOVERY_MELEE : Phase.MELEE;
                enter(Phase.CHASE);
            }
            if (stationary()) {
                owner.getNavigation().stop();
                owner.setDeltaMovement(owner.getDeltaMovement().multiply(0, 1, 0));
            }
            switch (phase) {
                case DRAW -> {
                    if (telegraph != null) telegraph.opacity(Math.min(1, (age + 1) / 20f));
                    if (++age >= 20) {
                        // Keep the fully opaque warning through the complete three-second stance.
                        var warning = telegraph; telegraph = null; enter(Phase.STANCE); telegraph = warning;
                    }
                }
                case STANCE -> {
                    if (owner.distanceToSqr(target) < 16) enter(Phase.SLASH);
                    else if (++age >= 60) enter(Phase.STORM);
                }
                case SLASH -> {
                    swing = 1;
                    if (age++ == 1) { RoninSounds.play(owner, Content.RONIN_EXECUTE); radiusDamage(50); }
                    if (age >= 3) beginDash(false, true);
                }
                case DASH_CHARGE -> {
                    telegraph.progress(Math.min(1, (age + 1) / 20f));
                    if (++age >= 20) { enter(Phase.DASH); dashHits.clear(); }
                }
                case DASH -> {
                    if (age == 0) RoninSounds.play(owner, Content.RONIN_DASH_ATTACK);
                    echo();
                    Vec3 before = owner.position();
                    Vec3 next = dashOrigin.add(dashVector.scale((age + 1) / 3.0));
                    owner.move(MoverType.SELF, next.subtract(before));
                    RoninBlade.hit(owner, before.add(0, owner.getBbHeight() / 2, 0),
                            owner.position().add(0, owner.getBbHeight() / 2, 0), 2,
                            owner.getBbHeight() / 2, 20, dashHits);
                    if (++age >= 3) beginMelee(recoveryDash);
                }
                case STORM -> {
                    if (emitted < RoninPatterns.SEGMENT_COUNT && age >= RoninPatterns.emissionAge(emitted)) spawnBlade();
                    if (++age >= RoninPatterns.ATTACK_TICKS && blades.isEmpty()) beginMelee(false);
                }
                case CHASE -> {
                    age++;
                    if (owner.distanceToSqr(target) < 100) enter(afterChase);
                }
                case MELEE, RECOVERY_MELEE -> {
                    int duration = phase == Phase.RECOVERY_MELEE ? 140 : 60;
                    if (++age >= duration) {
                        if (phase == Phase.RECOVERY_MELEE) enter(Phase.DRAW);
                        else { RoninClones.get(level).start(owner.getUUID()); orbitAngle = owner.getRandom().nextDouble() * Math.PI * 2; enter(Phase.ORBIT); }
                    }
                }
                case ORBIT -> {
                    var groups = RoninClones.get(level);
                    var group = groups.group(owner.getUUID());
                    if (age >= 300 || group != null && group.defeated >= 10) {
                        groups.retire(level, owner.getUUID()); beginDash(true); break;
                    }
                    age++;
                    orbitAngle += Math.toRadians(35);
                    Vec3 destination = ringDestination(target.position(), orbitAngle, 8);
                    if (destination != null && teleport(destination) && owner.getRandom().nextFloat() < .05f
                            && group != null && group.clones.size() < RoninClones.MAX_ALIVE) spawnClone(group);
                }
                default -> {}
            }
            if (telegraph != null) telegraph.tick(age);
        }
        private void beginMelee(boolean recovery) {
            afterChase = recovery ? Phase.RECOVERY_MELEE : Phase.MELEE;
            enter(owner.distanceToSqr(target) < 100 ? afterChase : Phase.CHASE);
        }
        void beginDash(boolean recovery) {
            beginDash(recovery, false);
        }
        private void beginDash(boolean recovery, boolean retreat) {
            if (!validTarget(target, owner)) return;
            for (var blade : blades) blade.close(); blades.clear();
            recoveryDash = recovery;
            var random = owner.getRandom();
            Vec3 away = owner.position().subtract(target.position()).multiply(1, 0, 1);
            double angle = retreat && away.lengthSqr() > 1e-6 ? Math.atan2(away.z, away.x)
                    : random.nextDouble() * Math.PI * 2;
            // A safe nearby surface; bounded attempts and no chunk generation.
            for (int i = 0; i < 16; i++) {
                double radius = retreat ? away.length() + 4 : 4 + random.nextDouble() * 6;
                // First try directly away from the target, then a small safe rear fan.
                double offset = retreat ? (i + 1) / 2 * (i % 2 == 0 ? 1 : -1) * Math.PI / 24 : i * 2.399963;
                Vec3 destination = ringDestination(target.position(), angle + offset, radius);
                if (destination != null && teleport(destination)) break;
            }
            dashOrigin = owner.position();
            Vec3 horizontal = target.position().subtract(dashOrigin).multiply(1, 0, 1);
            if (horizontal.lengthSqr() < 1e-6) horizontal = new Vec3(0, 0, 1);
            dashVector = horizontal.scale(2);
            enter(Phase.DASH_CHARGE);
            telegraph = RoninTelegraph.rectangle(owner, dashOrigin, dashVector, 4);
        }
        private Vec3 ringDestination(Vec3 center, double angle, double radius) {
            double x = center.x + Math.cos(angle) * radius, z = center.z + Math.sin(angle) * radius;
            var surface = AttackSurface.find(level, new Vec3(x, center.y, z));
            if (surface == null) return null;
            var feet = new Vec3(x, surface.y + .001, z);
            return SafeTeleport.isSafe(level, owner, feet) ? feet : null;
        }
        private boolean teleport(Vec3 destination) {
            intentionalTeleport = true;
            try {
                boolean moved = owner.teleport(destination.x, destination.y, destination.z);
                if (moved && SafeTeleport.isSafeLanding(level, owner, owner.position())) safeGround = owner.position();
                return moved;
            }
            finally { intentionalTeleport = false; }
        }
        private boolean recoverFall(double distance) {
            if (distance <= 10 || fallRetry > 0) return false;
            fallRetry = 10;
            Vec3 destination = recoverySurface(owner.position());
            if (destination == null && safeGround != null && SafeTeleport.isSafeLanding(level, owner, safeGround)) destination = safeGround;
            if (destination == null && validTarget(target, owner)) destination = recoverySurface(target.position());
            for (int radius = 2; destination == null && radius <= 16; radius *= 2) {
                for (int i = 0; destination == null && i < 8; i++) {
                    double angle = i * Math.PI / 4;
                    destination = recoverySurface(owner.position().add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius));
                }
            }
            if (destination == null || !teleport(destination)) return false;
            owner.resetFallDistance(); owner.setDeltaMovement(Vec3.ZERO); owner.getNavigation().stop(); fallRetry = 0;
            if (phase == Phase.DASH || phase == Phase.DASH_CHARGE) {
                if (validTarget(target, owner)) beginMelee(recoveryDash); else enter(Phase.IDLE);
            }
            return true;
        }
        private Vec3 recoverySurface(Vec3 at) {
            var pos = BlockPos.containing(at);
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunk == null) return null;
            int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX() & 15, pos.getZ() & 15) + 1;
            var destination = new Vec3(at.x, y, at.z);
            return SafeTeleport.isSafeLanding(level, owner, destination) ? destination : null;
        }
        private void spawnClone(RoninClones.Group group) {
            var clone = EntityTypes.ENDERMAN.create(level, EntitySpawnReason.MOB_SUMMONED);
            if (clone == null) return;
            ((AttachmentTarget) clone).setAttached(CLONE_OWNER, owner.getUUID());
            VARIANT.mark(clone);
            clone.snapTo(owner.getX(), owner.getY(), owner.getZ(), owner.getYRot(), owner.getXRot());
            clone.setPersistenceRequired();
            RoninClones.get(level).add(owner.getUUID(), clone.getUUID());
            if (!level.addFreshEntity(clone)) {
                RoninClones.get(level).removed(owner.getUUID(), clone.getUUID(), false); return;
            }
            clone.setTarget(target);
        }
        private void spawnBlade() {
            Vec3 direction = target.position().add(0, .9, 0).subtract(stormOrigin.add(0, .9, 0)).normalize();
            if (direction.lengthSqr() < 1e-6) direction = new Vec3(0, 0, 1);
            Vec3 side = direction.cross(new Vec3(0, 1, 0)).normalize();
            if (side.lengthSqr() < 1e-6) side = new Vec3(1, 0, 0);
            double angle = emitted * (RoninPatterns.angularStep(pattern) + variation.angularBonusRadians());
            var originPoint = point(stormOrigin.add(0, .9, 0));
            var targetPoint = point(target.position().add(0, .9, 0));
            var rotated = RoninPatterns.rotateAroundAxis(point(side), originPoint, targetPoint, -angle);
            Vec3 across = new Vec3(rotated.x(), rotated.y(), rotated.z());
            Vec3 center;
            double advance = emitted * .5;
            if (advance <= stormOrigin.distanceTo(target.position()) + 2) {
                var at = RoninPatterns.approachPoint(originPoint, point(direction), emitted);
                center = new Vec3(at.x(), at.y(), at.z()).add(across.scale(variation.radialOffset()));
            } else {
                var random = owner.getRandom();
                center = target.position().add((random.nextDouble() - .5) * 12, .5 + random.nextDouble() * 2,
                        (random.nextDouble() - .5) * 12);
                double yaw = random.nextDouble() * Math.PI * 2, pitch = (random.nextDouble() - .5) * Math.PI;
                across = new Vec3(Math.cos(yaw) * Math.cos(pitch), Math.sin(pitch), Math.sin(yaw) * Math.cos(pitch));
            }
            blades.add(new RoninBlade(owner, center.subtract(across.scale(7.5)), center.add(across.scale(7.5)), emitted % 2 == 0));
            emitted++;
        }
        void bladeAttack() {
            swingSide = -swingSide;
            swing = 1;
            RoninSounds.play(owner, Content.RONIN_ATTACK);
        }
        private static RoninPatterns.Vec3 point(Vec3 at) { return new RoninPatterns.Vec3(at.x, at.y, at.z); }
        private void radiusDamage(float damage) {
            var box = owner.getBoundingBox().inflate(4, 0, 4);
            for (var victim : level.getEntitiesOfClass(LivingEntity.class, box, entity -> canDamage(entity)
                    && entity.isAlive() && !entity.isSpectator())) {
                AABB targetBox = victim.getBoundingBox();
                double x = Math.max(targetBox.minX, Math.min(owner.getX(), targetBox.maxX));
                double z = Math.max(targetBox.minZ, Math.min(owner.getZ(), targetBox.maxZ));
                if ((x - owner.getX()) * (x - owner.getX()) + (z - owner.getZ()) * (z - owner.getZ()) <= 16)
                    victim.hurtServer(level, level.damageSources().mobAttack(owner), damage);
            }
        }
        private void echo() {
            if (PolymerEntity.get(owner) instanceof RoninPresentation presentation) echoes.add(presentation.echo());
        }
        @Override public void close() {
            if (telegraph != null) { telegraph.close(); telegraph = null; }
            blades.forEach(RoninBlade::close); blades.clear();
            echoes.forEach(RoninPresentation.Echo::close); echoes.clear();
            owner.getAttribute(Attributes.MOVEMENT_SPEED).removeModifier(CHASE_SPEED);
            owner.getAttribute(Attributes.MOVEMENT_SPEED).removeModifier(MELEE_SPEED);
            target = null; phase = Phase.IDLE; age = 0;
        }
    }
}
