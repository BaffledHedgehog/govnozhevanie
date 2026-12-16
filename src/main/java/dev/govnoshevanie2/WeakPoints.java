package dev.govnoshevanie2;

import dev.govnoshevanie2.mixin.WardenAngerAccessor;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.monster.warden.AngerManagement;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import org.joml.Vector3f;
import java.util.*;

/** Only marked/stunned entities are visited; no world/entity scans, chunk loads or persistent AI changes. */
public final class WeakPoints {
    private static final IdentityHashMap<LivingEntity, MarkSet> MARKS = new IdentityHashMap<>();
    private static final IdentityHashMap<LivingEntity, Stun> STUNS = new IdentityHashMap<>();
    private static final Identifier STUN = Govnoshevanie2.id("weak_point_stun");
    private static final List<Holder<Attribute>> LOCKED = List.of(Attributes.MOVEMENT_SPEED,
            Attributes.FLYING_SPEED, Attributes.ATTACK_DAMAGE, Attributes.JUMP_STRENGTH);
    private static final ThreadLocal<Melee> MELEE = new ThreadLocal<>();
    private WeakPoints() {}

    public static void initialize() {
        UseEntityCallback.EVENT.register((player, world, hand, entity, hit) -> player.getItemInHand(hand).is(Content.GOODWILL_SCEPTER)
                ? use(player, hand) : InteractionResult.PASS);
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            var marks = MARKS.entrySet().iterator();
            while (marks.hasNext()) {
                var entry = marks.next(); var target = entry.getKey(); var set = entry.getValue();
                if (!target.isAlive() || target.isRemoved() || target.level() != set.level
                        || set.level.getGameTime() >= set.expires) {
                    set.close(); marks.remove();
                } else set.tick();
            }
            var stuns = STUNS.entrySet().iterator();
            while (stuns.hasNext()) {
                var entry = stuns.next(); var entity = entry.getKey(); var stun = entry.getValue();
                if (!entity.isAlive() || entity.isRemoved() || entity.level() != stun.level
                        || stun.level.getGameTime() >= stun.expires) {
                    stun.close(entity); stuns.remove();
                } else stun.suppressAggro(entity);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            MARKS.values().forEach(MarkSet::close); MARKS.clear();
            STUNS.forEach((entity, stun) -> stun.close(entity)); STUNS.clear(); MELEE.remove();
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, world) -> {
            if (entity instanceof LivingEntity living) {
                var set = MARKS.remove(living); if (set != null) set.close();
                var stun = STUNS.remove(living); if (stun != null) stun.close(living);
            }
        });
    }

    static InteractionResult use(Player player, InteractionHand hand) {
        if (!(player instanceof ServerPlayer caster)) return InteractionResult.SUCCESS;
        ItemStack stack = caster.getItemInHand(hand);
        if (caster.isSpectator() || caster.getCooldowns().isOnCooldown(stack)) return InteractionResult.SUCCESS;
        caster.getCooldowns().addCooldown(stack, 10);
        caster.level().playSound(null, caster.getX(), caster.getY(), caster.getZ(), Content.WEAK_POINT_CAST, SoundSource.PLAYERS, 1, 1);
        var aim = LoadedRay.aim(caster);
        LivingEntity chosen = null; double best = 25;
        for (var candidate : caster.level().getEntities(caster, new AABB(aim, aim).inflate(5),
                e -> CrimsonCircle.isCombatTarget(e) && e.isAlive() && !e.isSpectator())) {
            var target = (LivingEntity) candidate;
            double distance = distanceSquared(aim, target.getBoundingBox());
            if (distance < best || distance == best && (chosen == null || target.getId() < chosen.getId())) {
                best = distance; chosen = target;
            }
        }
        if (chosen != null && apply(caster, chosen, stack))
            stack.hurtAndBreak(1, caster, hand == InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND);
        return InteractionResult.SUCCESS;
    }

    static boolean apply(ServerPlayer caster, LivingEntity target, ItemStack stack) {
        if (target == caster || !CrimsonCircle.isCombatTarget(target) || !target.isAlive() || target.isSpectator()) return false;
        var existing = MARKS.get(target);
        if (existing != null && existing.expires > target.level().getGameTime()) return false;
        if (existing != null) existing.close();
        int efficiency = BloodWandItem.enchantment(stack, caster, Enchantments.EFFICIENCY);
        int power = BloodWandItem.enchantment(stack, caster, Enchantments.POWER);
        int fortune = BloodWandItem.enchantment(stack, caster, Enchantments.FORTUNE);
        int knockback = BloodWandItem.enchantment(stack, caster, Enchantments.KNOCKBACK);
        float scale=AdvancedEnchantmentResistance.scale(target);
        int count = 1;
        for (int i = 0; i < fortune; i++) if (scale==1?caster.getRandom().nextBoolean():caster.getRandom().nextFloat()<.5F*scale) count++;
        MARKS.put(target, new MarkSet(target, 1200L + Math.round(60.0 * efficiency * scale), 2 + .3F * power,
                (int) Math.min(Integer.MAX_VALUE, 40L + 20L * knockback), count));
        target.level().playSound(null, target.getX(), target.getY(), target.getZ(), Content.WEAK_POINT_MARK, SoundSource.PLAYERS, 1, 1);
        return true;
    }

    private static double distanceSquared(Vec3 point, AABB box) {
        double x = Math.max(box.minX - point.x, Math.max(0, point.x - box.maxX));
        double y = Math.max(box.minY - point.y, Math.max(0, point.y - box.maxY));
        double z = Math.max(box.minZ - point.z, Math.max(0, point.z - box.maxZ));
        return x*x + y*y + z*z;
    }

    public record Melee(LivingEntity attacker, Entity target, Melee previous) implements AutoCloseable {
        @Override public void close() { if (previous == null) MELEE.remove(); else MELEE.set(previous); }
    }
    public static Melee melee(LivingEntity attacker, Entity target) {
        var context = new Melee(attacker, target, MELEE.get()); MELEE.set(context); return context;
    }
    record Ray(Vec3 start, Vec3 end) {}
    private static Ray ray(LivingEntity target, DamageSource source) {
        if (source.getEntity() == target) return null;
        if (source.getDirectEntity() instanceof Projectile projectile) {
            if (!source.is(net.minecraft.tags.DamageTypeTags.IS_PROJECTILE)
                    || source.is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION)) return null;
            var velocity = projectile.getDeltaMovement();
            if (velocity.lengthSqr() < 1E-12) return null;
            // Native projectiles stop at the body's outer AABB. Continue that same swept
            // trajectory across its interior; never use the shooter's current look vector.
            var start = projectile.position().subtract(velocity);
            double length = Math.max(velocity.length() * 2, target.getBoundingBox().getSize() * 3 + 2);
            return new Ray(start, projectile.position().add(velocity.normalize().scale(length)));
        }
        var melee = MELEE.get();
        if (melee == null || melee.target != target || source.getDirectEntity() != melee.attacker) return null;
        var eye = melee.attacker.getEyePosition();
        double reach = melee.attacker instanceof Player player ? player.getAttributeValue(Attributes.ENTITY_INTERACTION_RANGE)
                : melee.attacker.getBbWidth() + target.getBbWidth() + 2;
        var direction=melee.attacker.getLookAngle();var body=target.getBoundingBox();
        // Reach applies to the selected entity's near surface, not its far-side
        // weak point. A legal melee hit may traverse the whole same hitbox.
        if(!body.contains(eye)&&body.clip(eye,eye.add(direction.scale(reach))).isEmpty())return null;
        double diameter=Math.sqrt(body.getXsize()*body.getXsize()+body.getYsize()*body.getYsize()+body.getZsize()*body.getZsize());
        return new Ray(eye, eye.add(direction.scale(reach+diameter)));
    }

    public record Hit(LivingEntity target, Object mark, float multiplier, int stunTicks) {}
    public static Hit hit(LivingEntity target, DamageSource source) {
        var set = MARKS.get(target);
        if (set == null || set.expires <= set.level.getGameTime() || target.level() != set.level) return null;
        var ray = ray(target, source); if (ray == null) return null;
        Mark closest = null; double best = Double.POSITIVE_INFINITY;
        var melee = MELEE.get();
        var wallHit = target.level().clip(new ClipContext(ray.start, ray.end, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, melee == null ? source.getEntity() : melee.attacker));
        double wallDistance = wallHit.getType() == HitResult.Type.MISS ? Double.POSITIVE_INFINITY
                : wallHit.getLocation().distanceToSqr(ray.start);
        for (var mark : set.marks) {
            for (var box : mark.hitBounds(target)) {
                var intersection = box.contains(ray.start)?Optional.of(ray.start):box.clip(ray.start, ray.end);
                if (intersection.isEmpty()) continue;
                double distance = intersection.get().distanceToSqr(ray.start);
                if (distance > wallDistance) continue;
                if (distance < best) { closest = mark; best = distance; }
            }
        }
        return closest == null ? null : new Hit(target, closest, AdvancedEnchantmentResistance.delta(target,2,set.multiplier),
                40+Math.round((set.stunTicks-40)*AdvancedEnchantmentResistance.scale(target)));
    }
    public static void consume(Hit hit) {
        var set = MARKS.get(hit.target);
        if (set == null || !set.marks.remove(hit.mark)) return;
        var mark = (Mark) hit.mark;
        WorldAttacks.add(set.level, new Flash(set.target, mark));
        mark.close();
        if (set.marks.isEmpty()) MARKS.remove(hit.target);
        stun(hit.target, hit.stunTicks);
        hit.target.level().playSound(null, hit.target.getX(), hit.target.getY(), hit.target.getZ(), Content.WEAK_POINT_HIT, SoundSource.PLAYERS, 1, 1);
    }
    public static boolean stunned(LivingEntity entity) { return STUNS.containsKey(entity); }
    static void stun(LivingEntity entity, int ticks) {
        ticks=ArtifactSurvival.stunDuration(entity,ticks);
        if(ticks<=0)return;
        if (entity instanceof Player) entity.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, ticks, 0, false, false, false));
        var old = STUNS.get(entity);
        if (old != null) {
            old.expires = Math.max(old.expires, entity.level().getGameTime() + ticks);
            old.suppressAggro(entity); return;
        }
        var stun = new Stun(entity, ticks); STUNS.put(entity, stun); stun.suppressAggro(entity);
    }

    static List<AABB> bounds(LivingEntity target) {
        var set = MARKS.get(target); return set == null ? List.of() : set.marks.stream().map(mark -> mark.bounds(target)).toList();
    }
    private static class MarkSet {
        final LivingEntity target; final ServerLevel level; final long expires; final float multiplier; final int stunTicks;
        final ArrayList<Mark> marks = new ArrayList<>(); int age;
        MarkSet(LivingEntity target, long duration, float multiplier, int stunTicks, int count) {
            this.target = target; level = (ServerLevel) target.level(); expires = level.getGameTime() + duration;
            this.multiplier = multiplier; this.stunTicks = stunTicks;
            for (int i = 0; i < count; i++) marks.add(new Mark(target));
            tick();
        }
        void tick() { for (var mark : marks) mark.tick(target, age); age++; }
        void close() { marks.forEach(Mark::close); }
    }
    private static final class Mark {
        final double x, y, z; final WorldEffect effect; final ItemDisplayElement display, glow;
        private record BoundsAt(long tick, AABB box) {}
        private final ArrayDeque<BoundsAt> recentBounds = new ArrayDeque<>(4);
        Mark(LivingEntity target) {
            var random = target.getRandom();
            double[] local = {random.nextDouble(), random.nextDouble(), random.nextDouble()};
            local[random.nextInt(3)] = random.nextBoolean() ? 1 : 0;
            x = local[0]; y = local[1]; z = local[2];
            effect = new WorldEffect(target);
            var box=bounds(target);remember(target,box);var center=box.getCenter().subtract(target.position());
            display = model("weak_point", box, center);
            glow = model("weak_point_glow", box, center);
        }
        private ItemDisplayElement model(String model, AABB box, Vec3 center) {
            return effect.model(model, new Vector3f((float)box.getXsize()), part->{
                part.setTranslation(center.toVector3f());
                part.setInterpolationDuration(3);part.setTeleportDuration(3);
            });
        }
        AABB bounds(LivingEntity target) {
            var box = target.getBoundingBox(); double side = Math.min(box.getXsize(), Math.min(box.getYsize(), box.getZsize())) / 2;
            double left = box.minX + x * (box.getXsize() - side), bottom = box.minY + y * (box.getYsize() - side);
            double back = box.minZ + z * (box.getZsize() - side);
            return new AABB(left, bottom, back, left + side, bottom + side, back + side);
        }
        void tick(LivingEntity target, int age) {
            var box = bounds(target); remember(target,box);var center = box.getCenter().subtract(target.position());
            update(display,box,center);update(glow,box,center);effect.tick(age);
        }
        List<AABB> hitBounds(LivingEntity target) {
            var current = bounds(target);remember(target,current);
            long now = target.level().getGameTime();
            var result = new ArrayList<AABB>(4);
            result.add(current);
            for (var previous : recentBounds) {
                if (now - previous.tick <= 3 && !sameBounds(previous.box,current)) result.add(previous.box);
            }
            return result;
        }
        private void remember(LivingEntity target,AABB box) {
            long now = target.level().getGameTime();
            var last = recentBounds.peekLast();
            if (last == null || last.tick != now || !sameBounds(last.box,box)) recentBounds.addLast(new BoundsAt(now,box));
            while (recentBounds.size() > 4 || !recentBounds.isEmpty() && now - recentBounds.peekFirst().tick > 3) recentBounds.removeFirst();
        }
        private static boolean sameBounds(AABB a,AABB b) {
            return a.minX==b.minX&&a.minY==b.minY&&a.minZ==b.minZ&&a.maxX==b.maxX&&a.maxY==b.maxY&&a.maxZ==b.maxZ;
        }
        private void update(ItemDisplayElement part,AABB box,Vec3 center) {
            part.setTranslation(center.toVector3f());part.setScale(new Vector3f((float)box.getXsize()));part.startInterpolationIfDirty();
        }
        void close() { effect.close(); }
    }
    private static final class Flash implements WorldAttacks.Effect {
        final WorldEffect effect; final ItemDisplayElement display; int age;
        Flash(LivingEntity target, Mark mark) {
            var box = mark.bounds(target); effect = new WorldEffect((ServerLevel) target.level(), box.getCenter());
            display = effect.model("weak_point_flash", new Vector3f((float) box.getXsize())); effect.tick(0);
        }
        @Override public boolean tick() {
            if (++age >= 3) return true;
            var item = display.getItem().copy();
            item.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(List.of(), List.of(), List.of(),
                    List.of((20 << 16) | ((255 - age * 85) << 8) | 255)));
            display.setItem(item); effect.tick(age); return false;
        }
        @Override public void close() { effect.close(); }
    }
    private static final class Stun {
        final ServerLevel level; long expires;
        Stun(LivingEntity entity, int ticks) {
            level = (ServerLevel) entity.level(); expires = level.getGameTime() + ticks;
            for (var attribute : LOCKED) {
                var instance = entity.getAttribute(attribute);
                if (instance != null) instance.addOrUpdateTransientModifier(new AttributeModifier(STUN, -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            }
            if (entity instanceof Mob mob) {
                mob.getNavigation().stop();
                mob.setSpeed(0); mob.xxa = 0; mob.yya = 0; mob.zza = 0;
            }
        }
        void close(LivingEntity entity) {
            for (var attribute : LOCKED) { var instance = entity.getAttribute(attribute); if (instance != null) instance.removeModifier(STUN); }
            suppressAggro(entity);
        }
        void suppressAggro(LivingEntity entity) {
            if (!(entity instanceof Mob mob)) return;
            @SuppressWarnings("unchecked") Brain<Mob> brain = (Brain<Mob>) (Brain<?>) mob.getBrain();
            brain.stopAll(level, mob);
            if (mob instanceof Warden warden) {
                ((WardenAngerAccessor) warden).gv2$setAngerManagement(
                        new AngerManagement(warden::canTargetEntity, List.of()));
                ((WardenAngerAccessor) warden).gv2$syncClientAngerLevel();
            }
            if (mob instanceof NeutralMob neutral) neutral.stopBeingAngry();
            mob.setTarget(null);
            mob.setLastHurtByMob(null);
            brain.eraseMemory(MemoryModuleType.ATTACK_TARGET);
            brain.eraseMemory(MemoryModuleType.HURT_BY);
            brain.eraseMemory(MemoryModuleType.HURT_BY_ENTITY);
            brain.eraseMemory(MemoryModuleType.ANGRY_AT);
        }
    }
}
