package dev.govnoshevanie2.mixin.async;

import dev.govnoshevanie2.async.MapLogic;
import dev.govnoshevanie2.Conveyors;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A dropped copy of a pending map is finished as soon as its search is done. */
@Mixin(ItemEntity.class)
public abstract class ItemEntityMixin {
	@Shadow public abstract ItemStack getItem();
	@Shadow private int age;

	@Inject(method = "tick", at = @At("HEAD"))
	private void gv2async$finishDroppedMap(CallbackInfo ci) {
		ItemStack stack = getItem();
		ItemEntity item = (ItemEntity) (Object) this;
		if (Conveyors.isResident(item)) age = 0;
		if (!stack.isEmpty() && item.level() instanceof ServerLevel level) MapLogic.resolve(stack, level, null);
	}

	@Inject(method = "tryToMerge", at = @At("HEAD"), cancellable = true)
	private void gv2$conveyorOwnsResidentMerging(ItemEntity other, CallbackInfo ci) {
		ItemEntity item = (ItemEntity) (Object) this;
		if (Conveyors.isResident(item) || Conveyors.isResident(other)) ci.cancel();
	}
}
