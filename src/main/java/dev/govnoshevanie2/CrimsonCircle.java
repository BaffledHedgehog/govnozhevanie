package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

final class CrimsonCircle implements AutoCloseable {
    static final int CHARGE_TICKS = 32;
    private static final BlockParticleOption REDSTONE = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.REDSTONE_BLOCK.defaultBlockState());
    private static final BlockParticleOption WART = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.NETHER_WART.defaultBlockState());
    private final WitherSkeleton owner;
    private final ServerLevel level;
    private final Vec3 center;
    private final double radius;
    private final WorldEffect effect;
    private final ItemDisplayElement outline, fill;
    private int age;

    CrimsonCircle(WitherSkeleton owner, Vec3 center, double radius) {
        this.owner = owner; this.level = (ServerLevel) owner.level(); this.center = center; this.radius = radius;
        effect = new WorldEffect(level, center);
        outline = effect.model("crimson_ring", new Vector3f((float) radius * 2, 1, (float) radius * 2));
        fill = effect.model("crimson_charge", new Vector3f(.001f, 1, .001f));
        fill.setTranslation(new Vector3f(0, .00002f, 0));
        fill.setInterpolationDuration(CHARGE_TICKS - 1);
        effect.tick(0);
        level.playSound(null, center.x, center.y, center.z, Content.CRIMSON_ATTACK, SoundSource.HOSTILE, .7F, 1F);
    }

    boolean tick() {
        if (++age > CHARGE_TICKS) return true;
        if (age == 1) {
            fill.setScale(new Vector3f((float) radius * 2, 1, (float) radius * 2));
            fill.startInterpolation();
        }
        if (age == CHARGE_TICKS) {
            var flash = outline.getItem().copy();
            flash.set(DataComponents.ITEM_MODEL, Govnoshevanie2.id("crimson_flash"));
            outline.setItem(flash); fill.setItem(flash);
            damage();
        }
        effect.tick(age);
        return false;
    }

    private void damage() {
        var bounds = new AABB(center.x - radius, center.y, center.z - radius,
                center.x + radius, center.y + 6, center.z + radius);
        for (var entity : level.getEntities((Entity) owner, bounds, e -> e.isAlive() && !e.isSpectator())) {
            var box = entity.getBoundingBox();
            if (!CrimsonPatterns.intersects(center.x, center.y, center.z, radius,
                    box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ)) continue;
            if (entity.hurtServer(level, level.damageSources().mobAttack(owner), 7) && entity instanceof LivingEntity living)
                living.addEffect(new MobEffectInstance(MobEffects.WITHER, 160, 1), owner);
        }
        for (int i = 0; i < 50; i++) {
            double angle = level.getRandom().nextDouble() * Math.PI * 2;
            double r = radius * (.9 + level.getRandom().nextDouble() * .1);
            level.sendParticles((i & 1) == 0 ? REDSTONE : WART,
                    center.x + Math.cos(angle) * r, center.y, center.z + Math.sin(angle) * r,
                    0, 0, .2 + level.getRandom().nextDouble() * 1.3, 0, 1);
        }
    }

    @Override public void close() { effect.close(); }
}
