package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.ElectricDamage;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keep native armor mitigation, cancelling only the equipment-durability stage. */
@Mixin(LivingEntity.class)
abstract class ElectricArmorWearMixin {
    @Inject(method="doHurtEquipment",at=@At("HEAD"),cancellable=true)
    private void gv2$electricityDoesNotWearArmor(DamageSource source,float amount,EquipmentSlot[] slots,CallbackInfo callback){
        if(ElectricDamage.isElectric(source))callback.cancel();
    }
}
