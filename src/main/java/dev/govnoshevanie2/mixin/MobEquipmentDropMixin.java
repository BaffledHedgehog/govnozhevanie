package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.MobEquipmentScaling;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Mob.class)
abstract class MobEquipmentDropMixin {
    @WrapOperation(method = "dropCustomDeathLoot", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;setDamageValue(I)V"))
    private void gv2$preserveUndamagedGear(ItemStack stack, int damage, Operation<Void> original) {
        Mob mob = (Mob)(Object)this;
        if (MobEquipmentScaling.shouldLeaveUndamaged(mob, stack)) stack.setDamageValue(0);
        else original.call(stack, damage);
    }
}
