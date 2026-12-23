package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.llamalad7.mixinextras.sugar.Local;
import dev.govnoshevanie2.ArtifactExtraProjectiles;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.*;
import net.minecraft.world.damagesource.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.*;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.level.Level;
import org.apache.commons.lang3.mutable.MutableFloat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

public final class ArtifactExtraProjectileMixins {
    private ArtifactExtraProjectileMixins(){}
    @Mixin(ProjectileWeaponItem.class)
    public static abstract class Weapons {
        @WrapMethod(method="draw")
        private static List<ItemStack> gv2$markExtraAmmunition(ItemStack weapon,ItemStack ammunition,LivingEntity owner,Operation<List<ItemStack>> original){
            return ArtifactExtraProjectiles.drawing(()->original.call(weapon,ammunition,owner));
        }
        @WrapOperation(method="shoot",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/ProjectileWeaponItem;createProjectile(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/entity/projectile/Projectile;"))
        private Projectile gv2$transferExtraMarker(ProjectileWeaponItem item,Level level,LivingEntity owner,ItemStack weapon,ItemStack ammunition,boolean critical,Operation<Projectile> original){
            boolean extra=ArtifactExtraProjectiles.markedAmmunition(ammunition);
            var projectile=original.call(item,level,owner,weapon,ArtifactExtraProjectiles.cleanAmmunition(ammunition),critical);
            if(extra)projectile.addTag(ArtifactExtraProjectiles.TAG);
            return projectile;
        }
    }
    @Mixin(EnchantmentHelper.class)
    public static abstract class Counts {
        @WrapOperation(method="lambda$processProjectileCount$0",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/enchantment/Enchantment;modifyProjectileCount(Lnet/minecraft/server/level/ServerLevel;ILnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/Entity;Lorg/apache/commons/lang3/mutable/MutableFloat;)V"))
        private static void gv2$generatedCount(Enchantment enchantment,ServerLevel level,int strength,ItemStack weapon,Entity owner,MutableFloat count,Operation<Void> original,@Local(argsOnly=true) Holder<Enchantment> holder){
            float before=count.floatValue();original.call(enchantment,level,strength,weapon,owner,count);
            ArtifactExtraProjectiles.generatedCount(holder,before,count.floatValue());
        }
    }
    @Mixin(LivingEntity.class)
    public static abstract class Damage {
        @WrapOperation(method="hurtServer",at=@At(value="INVOKE",target="Lnet/minecraft/world/damagesource/DamageSource;is(Lnet/minecraft/tags/TagKey;)Z"))
        private boolean gv2$onlyDuplicateCooldown(DamageSource source,TagKey<DamageType> tag,Operation<Boolean> original){
            return tag.equals(DamageTypeTags.BYPASSES_COOLDOWN)&&ArtifactExtraProjectiles.bypassesCooldown(source)||original.call(source,tag);
        }
    }
}
