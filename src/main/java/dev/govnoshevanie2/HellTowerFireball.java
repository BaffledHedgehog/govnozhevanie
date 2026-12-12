package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import eu.pb4.polymer.virtualentity.api.elements.SimpleEntityElement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** Native fireball rendering and power-five explosion, with a preflighted parabolic path. */
final class HellTowerFireball implements WorldAttacks.Effect {
    static final float POWER = 5;
    static final double WARNING_RADIUS = POWER * 2;
    static final ExplosionDamageCalculator DAMAGE = new ExplosionDamageCalculator() {
        @Override public boolean shouldDamageEntity(Explosion explosion, Entity target) {
            return CrimsonCircle.isCombatTarget(target) && !NetherRoofMobs.isRoofMob(target);
        }
        @Override public float getKnockbackMultiplier(Entity target) {
            return CrimsonCircle.isCombatTarget(target) && !NetherRoofMobs.isRoofMob(target) ? 1 : 0;
        }
    };
    private static final ItemStack[] FRAMES = frames();
    final ServerLevel level;
    final Blaze owner;
    final List<Vec3> path;
    final LargeFireball source;
    final WorldEffect projectileEffect, warningEffect;
    final SimpleEntityElement projectile;
    final ItemDisplayElement charge;
    int age;
    boolean closed;
    private HellTowerFireball(Blaze owner, List<Vec3> path, Vec3 surface) {
        this.owner = owner; level = (ServerLevel)owner.level(); this.path = path;
        source = new LargeFireball(level, owner, Vec3.ZERO, (int)POWER);
        source.setPos(path.getFirst());
        projectileEffect = new WorldEffect(level,path.getFirst(),source::position);
        projectile = new SimpleEntityElement(EntityTypes.FIREBALL);
        projectile.setNoGravity(true);
        projectileEffect.holder.addElement(projectile);
        warningEffect = new WorldEffect(level, surface.add(0, .06, 0));
        var scale = new Vector3f((float)WARNING_RADIUS * 2, 1, (float)WARNING_RADIUS * 2);
        warningEffect.model("hell_tower_ring", scale);
        charge = warningEffect.model("hell_tower_charge", scale);
        charge.setTranslation(new Vector3f(0, .00002f, 0));
        charge.setItem(FRAMES[0]);
        projectileEffect.tick(0); warningEffect.tick(0);
        level.playSound(null, owner.getX(), owner.getY(), owner.getZ(), SoundEvents.BLAZE_SHOOT, SoundSource.HOSTILE, 2, 1);
    }

    static boolean fire(Blaze owner, LivingEntity target) {
        var level = (ServerLevel)owner.level();
        var start = owner.getEyePosition();
        var random = owner.getRandom();
        var aim = target.position().add(random.nextDouble() * 4 - 2, 0, random.nextDouble() * 4 - 2);
        var surface = AttackSurface.find(level, aim);
        if (surface == null) return false;
        var path = predict(level, owner, start, surface);
        if (path.size() < 2) return false;
        // A wall/overhang can truncate the parabola. Keep the warning at that
        // exact impact point instead of snapping it to an unrelated floor.
        WorldAttacks.add(level, new HellTowerFireball(owner, path, path.getLast()));
        return true;
    }

    static List<Vec3> predict(ServerLevel level, Entity context, Vec3 start, Vec3 destination) {
        int ticks = HellTowerPaths.flightTicks(start, destination);
        var points = new ArrayList<Vec3>(ticks + 1); points.add(start);
        for (int tick = 1; tick <= ticks; tick++) {
            var from = points.getLast();
            var to = HellTowerPaths.parabola(start, destination, tick / (double)ticks);
            if (!loaded(level, new AABB(from, to))) return List.of();
            var hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, context));
            points.add(hit.getType() == HitResult.Type.MISS ? to : hit.getLocation());
            if (hit.getType() != HitResult.Type.MISS) break;
        }
        return List.copyOf(points);
    }

    static boolean loaded(ServerLevel level, AABB area) {
        int minX = ((int)Math.floor(area.minX)) >> 4, maxX = ((int)Math.floor(area.maxX)) >> 4;
        int minZ = ((int)Math.floor(area.minZ)) >> 4, maxZ = ((int)Math.floor(area.maxZ)) >> 4;
        if ((long)(maxX - minX + 1) * (maxZ - minZ + 1) > 64) return false;
        for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++)
            if (level.getChunkSource().getChunkNow(x, z) == null) return false;
        return true;
    }

    @Override public boolean tick() {
        if (closed) return true;
        if (age >= path.size() - 1) return true;
        var from = path.get(age);
        var next = path.get(++age);
        if (!loaded(level, new AABB(from, next))) return true;
        var collision = level.clip(new ClipContext(from, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
        boolean impact = collision.getType() != HitResult.Type.MISS || age == path.size() - 1;
        var point = collision.getType() == HitResult.Type.MISS ? next : collision.getLocation();
        source.setPos(point);
        projectile.setOffset(point.subtract(path.getFirst()));
        charge.setItem(FRAMES[Math.min(31, age * 32 / (path.size() - 1))]);
        projectileEffect.tick(age); warningEffect.tick(age);
        if (impact) {
            source.setPos(point);
            level.explode(source, level.damageSources().explosion(source, owner), DAMAGE, point, POWER, true, Level.ExplosionInteraction.MOB);
        }
        return impact;
    }

    private static ItemStack[] frames() {
        var result = new ItemStack[32];
        for (int i = 0; i < result.length; i++) {
            var stack = new ItemStack(Content.PHASE_ECHO);
            stack.set(DataComponents.ITEM_MODEL, Govnoshevanie2.id("hell_tower_charge"));
            stack.set(DataComponents.CUSTOM_MODEL_DATA, new net.minecraft.world.item.component.CustomModelData(
                    List.of((float)i), List.of(), List.of(), List.of()));
            result[i] = stack;
        }
        return result;
    }
    @Override public void close() {
        if (closed) return;
        closed = true; projectileEffect.close(); warningEffect.close();
    }
}
