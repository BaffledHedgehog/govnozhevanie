package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.Machinegun;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.CrossbowItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Includes native crossbow AI, which starts using its weapon directly. */
@Mixin(LivingEntity.class)
abstract class MachinegunReloadMixin {
    @Inject(method="startUsingItem",at=@At("HEAD"),cancellable=true)
    private void gv2$waitForLastArrow(InteractionHand hand,CallbackInfo callback){
        var owner=(LivingEntity)(Object)this;
        if(owner.getItemInHand(hand).getItem() instanceof CrossbowItem && Machinegun.firing(owner))callback.cancel();
    }
}
