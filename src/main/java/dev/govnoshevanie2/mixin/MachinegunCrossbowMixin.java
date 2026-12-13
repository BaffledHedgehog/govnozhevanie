package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.llamalad7.mixinextras.sugar.Local;
import dev.govnoshevanie2.Machinegun;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import java.util.List;
import java.util.function.Consumer;

@Mixin(ProjectileWeaponItem.class)
abstract class MachinegunCrossbowMixin {
    @WrapOperation(method="draw",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/enchantment/EnchantmentHelper;processProjectileCount(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/Entity;I)I"))
    private static int gv2$moreAmmo(ServerLevel world,ItemStack weapon,Entity owner,int base,Operation<Integer> original,
                                    @Local(argsOnly=true,ordinal=1) ItemStack ammo){
        int count=original.call(world,weapon,owner,base);
        return ammo.is(net.minecraft.tags.ItemTags.ARROWS)?Machinegun.projectileCount(count,weapon,owner):count;
    }
    @WrapMethod(method="shoot(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/ItemStack;Ljava/util/List;FFZLnet/minecraft/world/entity/LivingEntity;)V")
    private void gv2$volley(ServerLevel world,LivingEntity owner,InteractionHand hand,ItemStack weapon,List<ItemStack> ammo,
                            float speed,float spread,boolean critical,LivingEntity target,Operation<Void> original){
        Machinegun.shooting(world,owner,weapon,()->original.call(world,owner,hand,weapon,ammo,speed,spread,critical,target));
    }
    @WrapOperation(method="shoot",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/projectile/Projectile;spawnProjectile(Lnet/minecraft/world/entity/projectile/Projectile;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/item/ItemStack;Ljava/util/function/Consumer;)Lnet/minecraft/world/entity/projectile/Projectile;"))
    private Projectile gv2$delayedProjectile(Projectile projectile,ServerLevel world,ItemStack weapon,Consumer<Projectile> initialize,Operation<Projectile> original){
        return Machinegun.defer(projectile,world,weapon,initialize)?projectile:original.call(projectile,world,weapon,initialize);
    }
}
