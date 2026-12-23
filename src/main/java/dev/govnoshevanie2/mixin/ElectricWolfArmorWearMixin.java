package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.govnoshevanie2.ElectricDamage;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Wolf body armor absorbs damage in a separate native path, outside hurtArmor. */
@Mixin(Wolf.class)
abstract class ElectricWolfArmorWearMixin {
    @WrapOperation(method="actuallyHurt",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/ItemStack;hurtAndBreak(ILnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;)V"))
    private void gv2$electricityDoesNotWearBodyArmor(ItemStack armor,int damage,LivingEntity wearer,EquipmentSlot slot,
            Operation<Void> original,@Local(argsOnly=true) DamageSource source){
        if(!ElectricDamage.isElectric(source))original.call(armor,damage,wearer,slot);
    }
}
