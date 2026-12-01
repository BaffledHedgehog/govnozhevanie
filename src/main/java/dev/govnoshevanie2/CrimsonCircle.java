package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import java.util.List;

final class CrimsonCircle implements AutoCloseable {
    static final int CHARGE_TICKS = 32;
    private static final ItemStack[] CHARGE_FRAMES = chargeFrames();
    private static final BlockParticleOption REDSTONE = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.REDSTONE_BLOCK.defaultBlockState());
    private static final BlockParticleOption WART = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.NETHER_WART.defaultBlockState());
    private static final ItemParticleOption FOUNTAIN = new ItemParticleOption(ParticleTypes.ITEM, Items.NETHER_WART);
    private final LivingEntity owner;
    private final DamageSource source;
    private final float damage;
    private final boolean flame;
    private final boolean mobsOnly;
    private final int knockback;
    private final double launchVelocity;
    private final ServerLevel level;
    private final Vec3 center;
    private final double radius;
    private final WorldEffect effect;
    private final ItemDisplayElement outline, fill;
    private int age;

    CrimsonCircle(WitherSkeleton owner, Vec3 center, double radius) {
        this(owner,center,radius,owner.level().damageSources().mobAttack(owner),7,false,0,.65,false);
    }

    CrimsonCircle(LivingEntity owner, Vec3 center, double radius, DamageSource source,
            float damage, boolean flame, int knockback) {
        this(owner, center, radius, source, damage, flame, knockback, 0, false);
    }

    CrimsonCircle(LivingEntity owner, Vec3 center, double radius, DamageSource source,
            float damage, boolean flame, int knockback, boolean mobsOnly) {
        this(owner, center, radius, source, damage, flame, knockback, 0, mobsOnly);
    }

    private CrimsonCircle(LivingEntity owner, Vec3 center, double radius, DamageSource source,
            float damage, boolean flame, int knockback, double launchVelocity, boolean mobsOnly) {
        this.owner = owner; this.level = (ServerLevel) owner.level(); this.center = center; this.radius = radius;
        this.source = source; this.damage = damage; this.flame = flame; this.knockback = knockback;
        this.mobsOnly = mobsOnly;
        this.launchVelocity = launchVelocity;
        effect = new WorldEffect(level, center);
        outline = effect.model("crimson_ring", new Vector3f((float) radius * 2, 1, (float) radius * 2));
        fill = effect.model("crimson_charge", new Vector3f((float) radius * 2, 1, (float) radius * 2));
        fill.setItem(CHARGE_FRAMES[0]);
        fill.setTranslation(new Vector3f(0, .00002f, 0));
        effect.tick(0);
        level.playSound(null, center.x, center.y, center.z, Content.CRIMSON_ATTACK, SoundSource.HOSTILE, .7F, 1F);
    }

    boolean tick() {
        if (++age > CHARGE_TICKS) return true;
        if (age < CHARGE_TICKS) fill.setItem(CHARGE_FRAMES[age]);
        if (age == CHARGE_TICKS) {
            var flash = outline.getItem().copy();
            flash.set(DataComponents.ITEM_MODEL, Govnoshevanie2.id("crimson_flash"));
            outline.setItem(flash); fill.setItem(flash);
            damage();
        }
        effect.tick(age);
        return false;
    }

    private static ItemStack[] chargeFrames() {
        ItemStack[] frames = new ItemStack[CHARGE_TICKS];
        for (int i = 0; i < frames.length; i++) {
            ItemStack frame = new ItemStack(Content.PHASE_ECHO);
            frame.set(DataComponents.ITEM_MODEL, Govnoshevanie2.id("crimson_charge"));
            frame.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(List.of((float) i), List.of(), List.of(), List.of()));
            frames[i] = frame;
        }
        return frames;
    }

    private void damage() {
        var bounds = new AABB(center.x - radius, center.y, center.z - radius,
                center.x + radius, center.y + 6, center.z + radius);
        for (var entity : level.getEntities((Entity) owner, bounds, e -> isCombatTarget(e, mobsOnly) && e.isAlive() && !e.isSpectator()
                && CrimsonWitherSkeleton.canDamage(owner, e))) {
            var box = entity.getBoundingBox();
            if (!CrimsonPatterns.intersects(center.x, center.y, center.z, radius,
                    box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ)) continue;
            if (entity.hurtServer(level, source, damage)) {
                if (entity instanceof LivingEntity living) living.addEffect(new MobEffectInstance(MobEffects.WITHER, 160, 1), owner);
                if (flame) entity.igniteForSeconds(5);
                if (launchVelocity > 0) {
                    var velocity = entity.getDeltaMovement();
                    entity.setDeltaMovement(velocity.x, launchVelocity, velocity.z);
                    entity.resetFallDistance();
                    entity.syncVelocity = true;
                    if (entity instanceof net.minecraft.server.level.ServerPlayer player)
                        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(entity));
                } else if (knockback > 0) {
                    entity.setDeltaMovement(entity.getDeltaMovement().add(0, .75 * knockback, 0));
                    entity.syncVelocity = true;
                    if (entity instanceof net.minecraft.server.level.ServerPlayer player) player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(entity));
                }
            }
        }
        for (int i = 0; i < 50; i++) {
            double angle = level.getRandom().nextDouble() * Math.PI * 2;
            double r = radius * (.9 + level.getRandom().nextDouble() * .1);
            debris((i & 1) == 0 ? REDSTONE : WART,center.x + Math.cos(angle) * r,center.z + Math.sin(angle) * r);
        }
        for(int i=0;i<20;i++) {
            var random = level.getRandom();
            double x = center.x + random.nextDouble() * 2 - 1;
            double z = center.z + random.nextDouble() * 2 - 1;
            level.sendParticles(FOUNTAIN, x, center.y, z, 0,
                    random.nextDouble() * .6 - .3, .5 + random.nextDouble() * .5,
                    random.nextDouble() * .6 - .3, 1);
        }
    }

    /** Combat attacks affect mobs and players, never item/decorative entities such as armor stands. */
    static boolean isCombatTarget(Entity entity, boolean mobsOnly) {
        return mobsOnly ? entity instanceof Mob : entity instanceof Mob || entity instanceof Player;
    }

    private void debris(BlockParticleOption type,double x,double z){
        level.sendParticles(type,x,center.y,z,0,0,.2+level.getRandom().nextDouble()*1.3,0,1);
    }

    @Override public void close() { effect.close(); }
}
