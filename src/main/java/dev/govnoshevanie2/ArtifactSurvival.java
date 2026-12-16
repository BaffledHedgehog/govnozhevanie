package dev.govnoshevanie2;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.alchemy.PotionContents;
import java.util.ArrayList;
import java.util.List;

/** Bounded calculations for artifact survival hooks; values only resolve for active bags. */
public final class ArtifactSurvival {
    private record ShieldDelay(net.minecraft.world.item.ItemStack stack,int ticks) {}
    private static final java.util.Map<LivingEntity,ShieldDelay> SHIELDS=new java.util.WeakHashMap<>();
    private ArtifactSurvival() {}

    public static double value(LivingEntity entity, String id) {
        return ArtifactPassives.value(entity, id);
    }

    public static int foodUseDuration(Player player, int ticks) {
        double speed = value(player, "food_use_speed");
        return speed<=0?ticks:Math.max(1,duration(player,ticks/(1+speed)));
    }

    public static int nutrition(Player player, int nutrition) {
        if (!(player instanceof ServerPlayer server) || nutrition <= 0) return nutrition;
        double bonus = value(player, "food_nutrition");
        return (int)Math.min(Integer.MAX_VALUE, nutrition + ArtifactPassives.fractional(server, nutrition * bonus));
    }

    public static float saturation(Player player, float saturation) {
        return (float)Math.min(Float.MAX_VALUE, saturation * (1 + value(player, "food_saturation")));
    }

    public static int beneficialDuration(LivingEntity entity, int duration) {
        if (duration < 0) return duration;
        double bonus=value(entity,"beneficial_duration");
        return bonus<=0?duration:Math.max(duration,duration(entity,duration*(1+bonus)));
    }

    public static int harmfulDuration(LivingEntity entity, int duration) {
        if (duration < 0) return duration;
        double bonus=value(entity,"harmful_duration_reduction");
        return bonus<=0?duration:duration(entity,duration/(1+bonus));
    }

    public static int stunDuration(LivingEntity entity, int ticks) {
        double bonus=value(entity,"stun_resistance");
        return bonus<=0?ticks:duration(entity,ticks/(1+bonus));
    }
    private static int duration(LivingEntity entity,double ticks) {
        if(ticks>=Integer.MAX_VALUE)return Integer.MAX_VALUE;
        return entity instanceof ServerPlayer player?ArtifactPassives.fractional(player,Math.max(0,ticks)):(int)Math.ceil(ticks);
    }
    public static void startUse(LivingEntity entity) {
        var item=entity.getUseItem();var attacks=item.get(net.minecraft.core.component.DataComponents.BLOCKS_ATTACKS);
        double speed=value(entity,"shield_raise_speed");
        if(attacks==null||speed<=0){SHIELDS.remove(entity);return;}
        var previous=SHIELDS.get(entity);
        if(previous!=null&&previous.stack()==item&&entity.getTicksUsingItem()>0)return;
        SHIELDS.put(entity,new ShieldDelay(item,duration(entity,attacks.blockDelayTicks()/(1+speed))));
    }
    public static int shieldDelay(LivingEntity entity,int original) {
        var delay=SHIELDS.get(entity);
        return delay!=null&&delay.stack()==entity.getUseItem()?delay.ticks():original;
    }
    public static void stopUse(LivingEntity entity) {SHIELDS.remove(entity);}
    /** Intercept the projectile before its hit handler can discard it or create an explosion/cloud. */
    public static boolean reflect(net.minecraft.world.entity.projectile.Projectile projectile,net.minecraft.world.phys.EntityHitResult hit) {
        if(!(hit.getEntity() instanceof ServerPlayer player)||!projectile.isAlive()||projectile.getOwner()==player
                ||!(projectile.level() instanceof net.minecraft.server.level.ServerLevel level))return false;
        double chance=ArtifactPassives.probability(value(player,"shield_reflect"));
        if(chance<=0)return false;
        var blocking=player.getItemBlockingWith();if(blocking==null)return false;
        if(projectile instanceof net.minecraft.world.entity.projectile.arrow.AbstractArrow arrow&&arrow.getPierceLevel()>0)return false;
        var attacks=blocking.get(net.minecraft.core.component.DataComponents.BLOCKS_ATTACKS);if(attacks==null)return false;
        var previousOwner=projectile.getOwner();var source=impactSource(projectile);
        if(attacks.bypassedBy().map(types->types.contains(source.typeHolder())).orElse(false))return false;
        var from=projectile.position().subtract(player.position()).multiply(1,0,1).normalize();
        double yaw=Math.toRadians(player.getYHeadRot());
        double dot=from.dot(new net.minecraft.world.phys.Vec3(-Math.sin(yaw),0,Math.cos(yaw)));
        double angle=Math.acos(Math.clamp(dot,-1,1))*shieldAngleFactor(player);
        if(attacks.resolveBlockedDamage(source,1,angle)<=0||player.getRandom().nextDouble()>=chance)return false;
        boolean pearl=net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(projectile.getType()).getPath().equals("ender_pearl");
        net.minecraft.world.entity.EntityReference<net.minecraft.world.entity.Entity> owner=pearl
                ?previousOwner==null?null:net.minecraft.world.entity.EntityReference.of(previousOwner):net.minecraft.world.entity.EntityReference.of(player);
        if(!projectile.deflect(net.minecraft.world.entity.projectile.ProjectileDeflection.REVERSE,player,owner,true,1d))return false;
        player.applyItemBlocking(level,source,1);
        level.broadcastEntityEvent(player,(byte)29);
        player.gameEvent(net.minecraft.world.level.gameevent.GameEvent.ITEM_INTERACT_FINISH);
        return true;
    }

    private static DamageSource impactSource(net.minecraft.world.entity.projectile.Projectile projectile) {
        var sources=projectile.damageSources();var owner=projectile.getOwner();
        String type=net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(projectile.getType()).getPath();
        if(type.equals("trident"))return sources.trident(projectile,owner);
        if(projectile instanceof net.minecraft.world.entity.projectile.arrow.AbstractArrow arrow)return sources.arrow(arrow,owner);
        if(projectile instanceof net.minecraft.world.entity.projectile.hurtingprojectile.Fireball fireball)return sources.fireball(fireball,owner);
        if(projectile instanceof net.minecraft.world.entity.projectile.hurtingprojectile.WitherSkull skull)return sources.witherSkull(skull,owner);
        if(projectile instanceof net.minecraft.world.entity.projectile.FireworkRocketEntity rocket)return sources.fireworks(rocket,owner);
        if(type.equals("dragon_fireball")||type.equals("splash_potion")||type.equals("lingering_potion"))return sources.indirectMagic(projectile,owner);
        if(owner instanceof LivingEntity living) {
            if(type.equals("wind_charge")||type.equals("breeze_wind_charge"))return sources.windCharge(projectile,living);
            if(type.equals("llama_spit"))return sources.spit(projectile,living);
            if(type.equals("shulker_bullet"))return sources.mobProjectile(projectile,living);
        }
        return sources.thrown(projectile,owner);
    }

    public static float environmentalDamage(LivingEntity entity, DamageSource source, float amount) {
        String id = source.is(net.minecraft.world.damagesource.DamageTypes.DROWN) ? "drowning_protection"
                : source.is(net.minecraft.world.damagesource.DamageTypes.IN_WALL) ? "suffocation_protection"
                : source.is(net.minecraft.world.damagesource.DamageTypes.FREEZE) ? "freezing_protection"
                : source.is(net.minecraft.world.damagesource.DamageTypes.FLY_INTO_WALL) && entity.isFallFlying() ? "elytra_collision_protection"
                : null;
        if (id == null) return amount;
        return (float)(amount / (1 + value(entity, id)));
    }

    public static double shieldAngleFactor(LivingEntity entity) {
        return 1 / (1 + value(entity, "shield_angle"));
    }

    public static double shieldRaiseMultiplier(LivingEntity entity) {
        return 1 + value(entity, "shield_raise_speed");
    }

    public static int shieldDisableTicks(LivingEntity entity, int ticks) {
        return (int)Math.ceil(ticks / (1 + value(entity, "shield_disable_reduction")));
    }

    /** Fractional potion strength raises effect level while preserving sub-level progress. */
    public static int potionAmplifier(LivingEntity entity, int amplifier) {
        double strength = value(entity, "potion_strength");
        if (strength <= 0) return amplifier;
        if (!(entity instanceof ServerPlayer player)) return amplifier;
        double effectiveLevel = (amplifier + 1d) * (1 + strength);
        return Math.max(amplifier, ArtifactPassives.fractional(player, effectiveLevel) - 1);
    }
    /** Instant healing/harming scale exponentially; multiply their amount rather than level count. */
    public static int potionEffectAmplifier(LivingEntity entity,MobEffectInstance effect) {
        var type=effect.getEffect();
        if(!type.is(net.minecraft.world.effect.MobEffects.INSTANT_HEALTH)&&!type.is(net.minecraft.world.effect.MobEffects.INSTANT_DAMAGE))
            return potionAmplifier(entity,effect.getAmplifier());
        double multiplier=1+value(entity,"potion_strength");
        if(!(entity instanceof ServerPlayer player)||multiplier<=1)return effect.getAmplifier();
        int exponent=Math.getExponent(multiplier);
        double fraction=multiplier/Math.scalb(1d,exponent)-1;
        long extra=exponent+(player.getRandom().nextDouble()<fraction?1:0);
        return (int)Math.min(Integer.MAX_VALUE-1,(long)effect.getAmplifier()+extra);
    }

    /** Build the boosted effect list used only by an owner's thrown potion application. */
    public static PotionContents thrownPotionContents(PotionContents contents, ServerPlayer owner) {
        double strength = value(owner, "potion_strength");
        if (strength <= 0) return contents;
        List<MobEffectInstance> effects = new ArrayList<>();
        for (MobEffectInstance effect : contents.getAllEffects()) {
            int amplifier = potionEffectAmplifier(owner, effect);
            effects.add(amplifier == effect.getAmplifier() ? effect
                    : new MobEffectInstance(effect.getEffect(), effect.getDuration(), amplifier,
                            effect.isAmbient(), effect.isVisible(), effect.showIcon()));
        }
        // Flatten base potion effects into this transient stack so the native projectile
        // handler does not apply the original base effects a second time.
        return new PotionContents(java.util.Optional.empty(), contents.customColor(), effects, contents.customName());
    }
}
