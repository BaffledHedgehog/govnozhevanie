package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.llamalad7.mixinextras.sugar.Local;
import dev.govnoshevanie2.ArtifactPassives;
import net.minecraft.core.Holder;
import net.minecraft.server.level.*;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.*;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

public final class ArtifactPassiveMixins {
    @Mixin(LivingEntity.class)
    public static abstract class Immunity {
        @WrapMethod(method="hurtServer")
        private boolean gv2$postHitImmunity(ServerLevel level,DamageSource source,float amount,Operation<Boolean> original) {
            var self=(LivingEntity)(Object)this;
            int previousCooldown=self.damageCooldownTime;
            float previousHealth=self.getHealth(),previousAbsorption=self.getAbsorptionAmount();
            boolean successful=original.call(level,source,amount);
            if(!(self instanceof ServerPlayer player) || !successful || self.damageCooldownTime<=0
                    || previousCooldown>10 && !source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_COOLDOWN)
                    || self.getHealth()>=previousHealth && self.getAbsorptionAmount()>=previousAbsorption)return successful;
            double seconds=ArtifactPassives.value(player,"post_hit_immunity");
            if(seconds>0) {
                int bonus=ArtifactPassives.fractional(player,seconds*20);
                // Run after native return injections: Machinegun's four ticks remain its base.
                self.damageCooldownTime=(int)Math.min(Integer.MAX_VALUE,(long)self.damageCooldownTime+bonus);
            }
            return successful;
        }
    }
    @Mixin(Player.class)
    public static abstract class Attributes {
        @Inject(method="createAttributes",at=@At("RETURN"))
        private static void gv2$customAttributes(CallbackInfoReturnable<net.minecraft.world.entity.ai.attributes.AttributeSupplier.Builder> cir) {
            for(var attribute:ArtifactPassives.customAttributes())cir.getReturnValue().add(attribute);
        }
    }
    @Mixin({LivingEntity.class, Player.class})
    public static abstract class Living {
        @WrapMethod(method="actuallyHurt")
        private void gv2$passiveDamage(ServerLevel level,DamageSource source,float amount,Operation<Void> original) {
            LivingEntity self=(LivingEntity)(Object)this;
            float before=self.getHealth();
            original.call(level,source,ArtifactPassives.damage(self,source,amount));
            ArtifactPassives.dealt(self,source,before);
        }
    }
    @Mixin(LivingEntity.class)
    public static abstract class Armor {
        @WrapOperation(method="getDamageAfterArmorAbsorb",at=@At(value="INVOKE",target="Lnet/minecraft/world/damagesource/CombatRules;getDamageAfterAbsorb(Lnet/minecraft/world/entity/LivingEntity;FLnet/minecraft/world/damagesource/DamageSource;FF)F"))
        private float gv2$breach(LivingEntity target,float damage,DamageSource source,float armor,float toughness,Operation<Float> original) {
            double breach=source.getEntity() instanceof ServerPlayer player && player.getMainHandItem().is(Items.MACE)?ArtifactPassives.value(player,"armor_breach"):0;
            return original.call(target,damage,source,(float)(armor/(1+breach)),toughness);
        }
    }
    @Mixin(ServerPlayer.class)
    public static abstract class Tick {
        @Inject(method="doTick",at=@At("TAIL"))
        private void gv2$passives(CallbackInfo ci) { ArtifactPassives.tick((ServerPlayer)(Object)this); }
    }
    @Mixin(Player.class)
    public static abstract class Food {
        @ModifyConstant(method="attack",constant=@Constant(floatValue=1.5f))
        private float gv2$nativeCritical(float value) { return ArtifactPassives.number(value+ArtifactPassives.value((Player)(Object)this,"jump_critical_bonus")); }
        @ModifyVariable(method="causeFoodExhaustion",at=@At("HEAD"),argsOnly=true)
        private float gv2$efficientFood(float amount) { return amount/(float)(1+ArtifactPassives.value((Player)(Object)this,"hunger_reduction")); }
        @ModifyVariable(method="giveExperiencePoints",at=@At("HEAD"),argsOnly=true)
        private int gv2$experience(int amount) {
            if(amount<=0)return amount;
            var self=(Player)(Object)this;
            if(!(self instanceof ServerPlayer player))return amount;
            return (int)Math.min(Integer.MAX_VALUE,(long)amount+ArtifactPassives.fractional(player,amount*ArtifactPassives.value(player,"experience_bonus")));
        }
    }
    @Mixin(Projectile.class)
    public static abstract class Launch {
        @Unique private boolean gv2$passiveLaunched;
        @Inject(method="shoot",at=@At("RETURN"))
        private void gv2$launch(double x,double y,double z,float speed,float spread,CallbackInfo ci) {
            if(!gv2$passiveLaunched) { gv2$passiveLaunched=true;ArtifactPassives.launch((Projectile)(Object)this); }
        }
    }
    @Mixin(AbstractArrow.class)
    public static abstract class Arrow {
        @WrapOperation(method="onHitEntity",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/Entity;hurtOrSimulate(Lnet/minecraft/world/damagesource/DamageSource;F)Z"))
        private boolean gv2$passiveFlame(Entity target,DamageSource source,float amount,Operation<Boolean> original) {
            boolean hit=original.call(target,source,amount);
            var owner=((AbstractArrow)(Object)this).getOwner();
            if(hit && owner instanceof ServerPlayer player && ArtifactPassives.value(player,"flame_duration")>0)
                target.igniteForSeconds(ArtifactPassives.number(ArtifactPassives.value(player,"flame_duration")));
            return hit;
        }
        @ModifyExpressionValue(method="onHitEntity",at=@At(value="FIELD",target="Lnet/minecraft/world/entity/projectile/arrow/AbstractArrow;baseDamage:D"))
        private double gv2$power(double original) {
            var owner=((AbstractArrow)(Object)this).getOwner();
            return owner instanceof ServerPlayer player ? ArtifactPassives.finite(original*(1+ArtifactPassives.value(player,"bow_power"))) : original;
        }
        @WrapOperation(method="onHitEntity",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/Entity;igniteForSeconds(F)V"))
        private void gv2$flame(Entity target,float seconds,Operation<Void> original) {
            var owner=((AbstractArrow)(Object)this).getOwner();
            double bonus=owner instanceof ServerPlayer player?ArtifactPassives.value(player,"flame_duration"):0;
            original.call(target,ArtifactPassives.number(seconds+bonus));
        }
        @Inject(method="doKnockback",at=@At("TAIL"))
        private void gv2$punch(LivingEntity target,DamageSource source,CallbackInfo ci) {
            var arrow=(AbstractArrow)(Object)this;
            if(!(arrow.getOwner() instanceof ServerPlayer player))return;
            double punch=ArtifactPassives.value(player,"bow_punch");
            var direction=arrow.getDeltaMovement();
            if(punch>0)target.knockback(punch,-direction.x,-direction.z,source,0,true);
        }
    }
    @Mixin(ItemStack.class)
    public static abstract class Durability {
        @ModifyVariable(method="hurtAndBreak(ILnet/minecraft/server/level/ServerLevel;Lnet/minecraft/server/level/ServerPlayer;Ljava/util/function/Consumer;)V",at=@At("HEAD"),argsOnly=true)
        private int gv2$unbreaking(int amount,@Local(argsOnly=true)ServerPlayer player) {
            if(player==null || amount<=0)return amount;
            double reduced=amount/(1+ArtifactPassives.value(player,"unbreaking"));
            return ArtifactPassives.fractional(player,reduced);
        }
    }
    @Mixin(EnchantmentHelper.class)
    public static abstract class Looting {
        @Inject(method="getEnchantmentLevel",at=@At("RETURN"),cancellable=true)
        private static void gv2$looting(Holder<Enchantment> enchantment,LivingEntity entity,CallbackInfoReturnable<Integer> cir) {
            if(entity instanceof ServerPlayer player && enchantment.is(Enchantments.LOOTING)) {
                long sum=(long)cir.getReturnValue()+ArtifactPassives.fractional(player,ArtifactPassives.value(player,"looting"));
                cir.setReturnValue((int)Math.min(Integer.MAX_VALUE-1,sum));
            }
        }
    }
    @Mixin(net.minecraft.world.level.storage.loot.functions.ApplyBonusCount.class)
    public static abstract class Fortune {
        @WrapOperation(method="run",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/enchantment/EnchantmentHelper;getItemEnchantmentLevel(Lnet/minecraft/core/Holder;Lnet/minecraft/world/item/ItemInstance;)I"))
        private int gv2$fortune(Holder<Enchantment> enchantment,ItemInstance item,Operation<Integer> original,@Local(argsOnly=true)LootContext context) {
            int level=original.call(enchantment,item);
            if(!enchantment.is(Enchantments.FORTUNE))return level;
            var entity=context.getOptional(LootContextParams.THIS_ENTITY);
            return entity instanceof ServerPlayer player ? (int)Math.min(Integer.MAX_VALUE-2,(long)level+ArtifactPassives.fractional(player,ArtifactPassives.value(player,"fortune"))) : level;
        }
    }
    @Mixin(targets="dev.govnoshevanie2.PhantomEnchantments")
    public static abstract class PhantomFortune {
        @ModifyExpressionValue(method="dropCount",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/enchantment/EnchantmentHelper;getItemEnchantmentLevel(Lnet/minecraft/core/Holder;Lnet/minecraft/world/item/ItemInstance;)I"))
        private static int gv2$phantomFortune(int level,@Local(argsOnly=true)ServerPlayer player) {
            return (int)Math.min(Integer.MAX_VALUE-2,(long)level+ArtifactPassives.fractional(player,ArtifactPassives.value(player,"fortune")));
        }
    }
    @Mixin(dev.govnoshevanie2.MendingExperience.class)
    public static abstract class Mending {
        @WrapMethod(method="repair")
        private static int gv2$mending(ServerPlayer player,int xp,Operation<Integer> original) {
            return ArtifactPassives.mend(player,original.call(player,xp));
        }
    }
}
