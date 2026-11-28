package dev.govnoshevanie2.mixin.async;

import dev.govnoshevanie2.async.MapLogic;
import net.minecraft.world.inventory.MerchantResultSlot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Prevents the merchant result slot override from charging for a map whose target is still being located. */
@Mixin(MerchantResultSlot.class)
public abstract class MerchantResultSlotMixin {
	@Inject(method = "mayPickup", at = @At("HEAD"), cancellable = true)
	private void gv2async$holdPendingMapTrade(net.minecraft.world.entity.player.Player player, CallbackInfoReturnable<Boolean> cir) {
		ItemStack result = ((MerchantResultSlot) (Object) this).getItem();
		if (!result.isEmpty() && MapLogic.pendingId(result) != null) cir.setReturnValue(false);
	}
}
