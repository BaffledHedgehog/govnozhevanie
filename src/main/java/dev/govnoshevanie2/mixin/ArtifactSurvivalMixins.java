package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.govnoshevanie2.ArtifactPassives;
import dev.govnoshevanie2.ArtifactSurvival;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.item.component.BlocksAttacks;
import net.minecraft.world.item.Item;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.entity.projectile.throwableitemprojectile.AbstractThrownPotion;
import net.minecraft.world.phys.HitResult;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.component.DataComponents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;

/** Active-bag survival mechanics hooked to the 26.3 native consume, effect, hurt and shield paths. */
public final class ArtifactSurvivalMixins {
    private ArtifactSurvivalMixins() {}

    @Mixin(LivingEntity.class)
    public static abstract class Damage {
        @ModifyVariable(method = "hurtServer", at = @At("HEAD"), argsOnly = true, ordinal = 0)
        private float gv2$environmentalProtection(float amount, @Local(argsOnly=true) DamageSource source) {
            return ArtifactSurvival.environmentalDamage((LivingEntity)(Object)this, source, amount);
        }

        @ModifyExpressionValue(method = "getItemBlockingWith", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/component/BlocksAttacks;blockDelayTicks()I"))
        private int gv2$shieldRaiseSpeed(int ticks) {
            return ArtifactSurvival.shieldDelay((LivingEntity)(Object)this,ticks);
        }
        @Inject(method="startUsingItem",at=@At("TAIL"))
        private void gv2$shieldStart(net.minecraft.world.InteractionHand hand,CallbackInfo ci){ArtifactSurvival.startUse((LivingEntity)(Object)this);}
        @Inject(method="stopUsingItem",at=@At("HEAD"))
        private void gv2$shieldStop(CallbackInfo ci){ArtifactSurvival.stopUse((LivingEntity)(Object)this);}

        @WrapOperation(method = "applyItemBlocking", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/component/BlocksAttacks;resolveBlockedDamage(Lnet/minecraft/world/damagesource/DamageSource;FD)F"))
        private float gv2$shieldAngle(BlocksAttacks attacks, DamageSource source, float damage, double angle, Operation<Float> original) {
            double factor = ArtifactSurvival.shieldAngleFactor((LivingEntity)(Object)this);
            return original.call(attacks, source, damage, angle * factor);
        }

        @Inject(method = "applyItemBlocking", at = @At("RETURN"))
        private void gv2$shieldResponse(ServerLevel level,DamageSource source,float amount,CallbackInfoReturnable<Float> cir) {
            LivingEntity defender = (LivingEntity)(Object)this;
            if (cir.getReturnValue()<=0 || !(defender instanceof Player player)) return;
            double knockback = ArtifactPassives.value(player, "shield_knockback");
            if (knockback > 0 && source.getEntity() instanceof LivingEntity aggressor && aggressor.distanceToSqr(defender)<=64)
                aggressor.knockback(knockback, player.getX() - aggressor.getX(), player.getZ() - aggressor.getZ(),source,0,true);
        }
    }

    @Mixin(Projectile.class)
    public static abstract class Reflection {
        @Inject(method="hitTargetOrDeflectSelf",at=@At("HEAD"),cancellable=true)
        private void gv2$reflect(net.minecraft.world.phys.HitResult hit,CallbackInfoReturnable<net.minecraft.world.entity.projectile.ProjectileDeflection> cir) {
            if(hit instanceof net.minecraft.world.phys.EntityHitResult entity&&ArtifactSurvival.reflect((Projectile)(Object)this,entity))
                cir.setReturnValue(net.minecraft.world.entity.projectile.ProjectileDeflection.REVERSE);
        }
    }

    @Mixin(Item.class)
    public static abstract class FoodUse {
        @ModifyExpressionValue(method = "getUseDuration", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/component/Consumable;consumeTicks()I"))
        private int gv2$foodUseSpeed(int ticks, @Local(argsOnly = true) LivingEntity consumer) {
            return consumer instanceof Player player ? (int)ArtifactSurvival.foodUseDuration(player, ticks) : ticks;
        }
    }

    @Mixin(FoodProperties.class)
    public static abstract class FoodValue {
        @WrapOperation(method = "onConsume", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/food/FoodData;eat(Lnet/minecraft/world/food/FoodProperties;)V"))
        private void gv2$foodNutritionAndSaturation(FoodData data, FoodProperties food, Operation<Void> original,
                                                     @Local(argsOnly = true) LivingEntity consumer) {
            if (!(consumer instanceof Player player)) { original.call(data, food); return; }
            int nutrition = ArtifactSurvival.nutrition(player, food.nutrition());
            float saturation = ArtifactSurvival.saturation(player, food.saturation());
            original.call(data, new FoodProperties(nutrition, saturation, food.canAlwaysEat()));
        }
    }

    @Mixin(LivingEntity.class)
    public static abstract class Effects {
        @ModifyVariable(method = "addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z", at = @At("HEAD"), argsOnly = true, ordinal = 0)
        private MobEffectInstance gv2$effectDuration(MobEffectInstance incoming) {
            LivingEntity target = (LivingEntity)(Object)this;
            boolean beneficial = incoming.getEffect().value().isBeneficial();
            int duration = beneficial ? ArtifactSurvival.beneficialDuration(target, incoming.getDuration())
                    : ArtifactSurvival.harmfulDuration(target, incoming.getDuration());
            if (duration == incoming.getDuration()) return incoming;
            return new MobEffectInstance(incoming.getEffect(), duration, incoming.getAmplifier(), incoming.isAmbient(), incoming.isVisible(), incoming.showIcon());
        }
    }

    @Mixin(BlocksAttacks.class)
    public static abstract class ShieldDisable {
        @ModifyVariable(method = "disable", at = @At("HEAD"), argsOnly = true, ordinal = 0)
        private float gv2$reduceShieldDisable(float strength, @Local(argsOnly=true) LivingEntity entity) {
            return (float)(strength / (1 + ArtifactPassives.value(entity, "shield_disable_reduction")));
        }
    }

    @Mixin(targets = "net.minecraft.world.item.alchemy.PotionContents")
    public static abstract class PotionStrength {
        @ModifyVariable(method = "lambda$applyToLivingEntity$0", at = @At("HEAD"), argsOnly = true, ordinal = 0)
        private static MobEffectInstance gv2$potionStrength(MobEffectInstance effect, @Local(argsOnly=true) Player user) {
            if (user == null) return effect;
            int amplifier = ArtifactSurvival.potionEffectAmplifier(user, effect);
            if (amplifier == effect.getAmplifier()) return effect;
            return new MobEffectInstance(effect.getEffect(), effect.getDuration(), amplifier, effect.isAmbient(), effect.isVisible(), effect.showIcon());
        }
    }

    @Mixin(AbstractThrownPotion.class)
    public static abstract class ThrownPotionStrength {
        @WrapOperation(method="onHit", at=@At(value="INVOKE", target="Lnet/minecraft/world/entity/projectile/throwableitemprojectile/AbstractThrownPotion;onHitAsPotion(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/phys/HitResult;)V"))
        private void gv2$thrownPotionStrength(AbstractThrownPotion potion, ServerLevel level, net.minecraft.world.item.ItemStack stack,
                                               HitResult hit, Operation<Void> original) {
            if (!(potion.getOwner() instanceof ServerPlayer owner)
                    || ArtifactPassives.value(owner, "potion_strength") <= 0) {
                original.call(potion, level, stack, hit);
                return;
            }
            var copy = stack.copy();
            PotionContents contents = copy.getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY);
            copy.set(DataComponents.POTION_CONTENTS, ArtifactSurvival.thrownPotionContents(contents, owner));
            original.call(potion, level, copy, hit);
        }
    }
}
