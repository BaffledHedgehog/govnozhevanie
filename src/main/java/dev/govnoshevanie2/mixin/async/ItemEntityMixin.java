package dev.govnoshevanie2.mixin.async;

import dev.govnoshevanie2.async.MapLogic;
import dev.govnoshevanie2.Conveyors;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.item.Item;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import java.util.function.Predicate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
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

	@ModifyArg(method="mergeWithNeighbours",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"),index=2)
	private Predicate<ItemEntity> gv2$onlyMatchingItemKinds(Predicate<ItemEntity> original){
		Item kind=getItem().getItem();
		// Preserve native candidate order, while avoiding full-stack/component work
		// and large temporary lists for neighbors which can never merge with us.
		return other->other.getItem().getItem()==kind && original.test(other);
	}

	@WrapOperation(method="tryToMerge",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/item/ItemEntity;areMergable(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Z"))
	private boolean gv2$conveyorBoundaryAfterNativeEligibility(ItemStack first,ItemStack second,Operation<Boolean> original,@Local(argsOnly=true)ItemEntity other){
		// Ownership, capacity and components reject most pairs without any world reads.
		return first.getItem()==second.getItem() && original.call(first,second)
				&& Conveyors.mayUseNativeItemMerge((ItemEntity)(Object)this,other);
	}
}
