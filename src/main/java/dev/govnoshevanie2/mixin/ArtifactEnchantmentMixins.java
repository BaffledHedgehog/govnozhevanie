package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.llamalad7.mixinextras.sugar.Local;
import dev.govnoshevanie2.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.*;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.arrow.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.function.Consumer;
import static dev.govnoshevanie2.ArtifactEnchantmentHooks.*;

/** Additional native enchantment paths; virtual enchantments exist only on local copies. */
public final class ArtifactEnchantmentMixins {
    @Mixin(EnchantmentHelper.class)
    public static abstract class Helpers {
        @ModifyVariable(method="doPostAttackEffectsWithItemSourceOnBreak",at=@At("HEAD"),argsOnly=true)
        private static ItemStack gv2$windBurst(ItemStack original,@Local(argsOnly=true)DamageSource source) {
            var player=owner(source.getEntity());
            if(player==null || original==null || !original.is(Items.MACE))return original;
            int bonus=ArtifactPassives.fractional(player,ArtifactPassives.value(player,"wind_burst"));
            if(bonus<=0)return original;
            var enchantment=player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.WIND_BURST);
            int level=(int)Math.min(Integer.MAX_VALUE,(long)EnchantmentHelper.getItemEnchantmentLevel(enchantment,original)+bonus);
            ItemStack copy=original.copy();
            EnchantmentHelper.updateEnchantments(copy,values -> values.set(enchantment,level));
            return copy;
        }
        @Inject(method="doPostPiercingAttackEffects",at=@At("TAIL"))
        private static void gv2$lunge(ServerLevel level,LivingEntity entity,CallbackInfo ci) {
            if(!(entity instanceof ServerPlayer player) || !player.getMainHandItem().is(net.minecraft.tags.ItemTags.SPEARS)
                    || player.isPassenger() || player.isFallFlying() || player.isInWater() || !player.isCreative() && player.getFoodData().getFoodLevel()<7)return;
            double strength=Math.min(Float.MAX_VALUE,ArtifactPassives.value(player,"lunge"));
            if(strength<=0)return;
            var look=player.getLookAngle();
            // Same horizontal 0.458 impulse per level as native Lunge; fractional levels remain useful.
            player.push(look.x*.458*strength,0,look.z*.458*strength);
            player.syncVelocity=true;
        }
        @ModifyReturnValue(method="modifyCrossbowChargingTime",at=@At("RETURN"))
        private static float gv2$quickCharge(float result,ItemStack weapon,LivingEntity entity,float base) {
            return (float)(result/(1+ArtifactPassives.value(entity,"quick_charge")));
        }
        @ModifyReturnValue(method="getFishingLuckBonus",at=@At("RETURN"))
        private static int gv2$fishingLuck(int result,ServerLevel level,ItemStack rod,Entity entity) {
            var player=owner(entity);
            return player==null?result:(int)Math.min(Integer.MAX_VALUE-1,(long)result+ArtifactPassives.fractional(player,ArtifactPassives.value(player,"fishing_luck")));
        }
        @ModifyReturnValue(method="getFishingTimeReduction",at=@At("RETURN"))
        private static float gv2$lure(float result,ServerLevel level,ItemStack rod,Entity entity) {
            var player=owner(entity);
            // Native caller converts seconds to integer ticks. Roll the fractional tick here.
            double seconds=4.95*ArtifactPassives.probability(player==null?0:ArtifactPassives.value(player,"lure")/4.95);
            return player==null?result:ArtifactPassives.number(result+ArtifactPassives.fractional(player,20*seconds)/20d);
        }
        @ModifyReturnValue(method="getTridentReturnToOwnerAcceleration",at=@At("RETURN"))
        private static int gv2$loyalty(int result,ServerLevel level,ItemStack trident,Entity entity) {
            var player=owner(entity);
            return player==null?result:(int)Math.min(127,(long)result+ArtifactPassives.fractional(player,ArtifactPassives.value(player,"loyalty")));
        }
        @ModifyReturnValue(method="getTridentSpinAttackStrength",at=@At("RETURN"))
        private static float gv2$riptide(float result,ItemStack trident,LivingEntity entity) {
            return result<=0?result:ArtifactPassives.number(result*(1+ArtifactPassives.value(entity,"riptide_strength")));
        }
        @ModifyReturnValue(method="processProjectileCount",at=@At("RETURN"))
        private static int gv2$multishot(int result,ServerLevel level,ItemStack weapon,Entity entity,int base) {
            // One extra native pair per volley; native draw owns ammo and intangible pickup rules.
            boolean extra=proc(owner(entity),"multishot")&&result<=Integer.MAX_VALUE-2;
            int count=extra?result+2:result;
            ArtifactExtraProjectiles.count(count,extra);
            return count;
        }
    }
    @Mixin(ProjectileWeaponItem.class)
    public static abstract class Infinity {
        @WrapOperation(method="useAmmo",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/enchantment/EnchantmentHelper;processAmmoUse(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;I)I"))
        private static int gv2$infinity(ServerLevel level,ItemStack weapon,ItemStack ammo,int amount,Operation<Integer> original,@Local(argsOnly=true)LivingEntity entity) {
            return ammo.is(Items.ARROW) && proc(owner(entity),"infinity")?0:original.call(level,weapon,ammo,amount);
        }
    }
    @Mixin(AbstractArrow.class)
    public interface PierceAccess {
        @Invoker("setPierceLevel") void gv2$setPierceLevel(byte level);
    }
    @Mixin(Projectile.class)
    public static abstract class Piercing {
        @Unique private boolean gv2$piercingApplied;
        @Inject(method="shoot",at=@At("RETURN"))
        private void gv2$piercing(double x,double y,double z,float speed,float spread,CallbackInfo ci) {
            if(gv2$piercingApplied)return;
            gv2$piercingApplied=true;
            if((Object)this instanceof AbstractArrow arrow && !(arrow instanceof ThrownTrident) && arrow.getOwner() instanceof ServerPlayer player) {
                int bonus=ArtifactPassives.fractional(player,ArtifactPassives.value(player,"piercing"));
                ((PierceAccess)arrow).gv2$setPierceLevel((byte)Math.min(127,(long)Math.max(0,arrow.getPierceLevel())+bonus));
            }
        }
    }
    @Mixin(ThrownTrident.class)
    public static abstract class Channeling {
        @WrapOperation(method="onHitEntity",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/enchantment/EnchantmentHelper;doPostAttackEffectsWithItemSourceOnBreak(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/damagesource/DamageSource;Lnet/minecraft/world/item/ItemStack;Ljava/util/function/Consumer;)V"))
        private void gv2$channeling(ServerLevel level,Entity target,DamageSource source,ItemStack trident,Consumer<ItemStack> onBreak,Operation<Void> original) {
            var player=owner((ThrownTrident)(Object)this);
            ItemStack effective=proc(player,"channeling")?enchanted(player,trident,Enchantments.CHANNELING):trident;
            original.call(level,target,source,effective,onBreak);
        }
    }
    @Mixin(ServerPlayerGameMode.class)
    public static abstract class SilkTouch {
        @WrapOperation(method="destroyBlock",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/block/Block;playerDestroy(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/world/item/ItemStack;)V"))
        private void gv2$silk(Block block,ServerLevel level,ServerPlayer player,BlockPos pos,BlockState state,BlockEntity entity,ItemStack tool,Operation<Void> original) {
            ItemStack effective=proc(player,"silk_touch")?enchanted(player,tool,Enchantments.SILK_TOUCH):tool;
            original.call(block,level,player,pos,state,entity,effective);
        }
    }
    @Mixin(AdvancedEnchantmentResistance.class)
    public static abstract class Resistance {
        @ModifyReturnValue(method="scale",at=@At("RETURN"))
        private static float gv2$resistance(float result,Entity entity) {
            return entity instanceof LivingEntity living?(float)(result/(1+ArtifactPassives.value(living,"enchantment_resistance"))):result;
        }
    }
}
