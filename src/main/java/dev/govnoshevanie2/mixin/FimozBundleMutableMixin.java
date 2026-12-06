package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.govnoshevanie2.FimozBundleCapacity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import org.apache.commons.lang3.math.Fraction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.Shadow;
import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;

@Mixin(BundleContents.Mutable.class)
abstract class FimozBundleMutableMixin extends net.minecraft.world.item.component.GrowableMutableContainer<BundleContents>
        implements FimozBundleCapacity.Access {
    protected FimozBundleMutableMixin(java.util.List<ItemStack> items) { super(items); }
    @Unique private int govnoshevanie2$capacity = FimozBundleCapacity.VANILLA_CAPACITY;
    @Shadow private int findStackIndex(ItemStack stack) { throw new AssertionError(); }
    @Shadow private boolean needsFlattening;
    @Shadow private int selectedItem;

    @Inject(method = "mergeIdenticalStacks", at = @At("HEAD"), cancellable = true)
    private void gv2$flattenValidRows(CallbackInfo ci) {
        if (govnoshevanie2$capacity <= 1) return;
        if (needsFlattening) {
            for (int i = 0; i < items.size(); i++) {
                var row = items.get(i);
                if (!row.isEmpty()) for (int j = i + 1; j < items.size() && row.getCount() < row.getMaxStackSize(); j++) {
                    var other = items.get(j);
                    if (ItemStack.isSameItemSameComponents(row, other)) {
                        int moved = Math.min(row.getMaxStackSize() - row.getCount(), other.getCount());
                        row.grow(moved); other.shrink(moved);
                    }
                }
            }
            for (int i = items.size()-1; i >= 0; i--) if (items.get(i).isEmpty()) {
                items.remove(i);
                if (selectedItem == i) selectedItem = -1;
                else if (selectedItem > i) selectedItem--;
            }
            needsFlattening = false;
        }
        ci.cancel();
    }

    @WrapMethod(method = "findStackIndex")
    private int gv2$findNonFullRow(ItemStack stack, Operation<Integer> original) {
        if (govnoshevanie2$capacity <= 1) return original.call(stack);
        for (int i = 0; i < items.size(); i++) {
            var row = items.get(i);
            if (row.getCount() < row.getMaxStackSize() && ItemStack.isSameItemSameComponents(row, stack)) return i;
        }
        return -1;
    }

    @ModifyExpressionValue(method = "tryInsert", at = @At(value = "INVOKE", target = "Ljava/lang/Math;min(II)I"))
    private int gv2$keepValidRowSize(int allowed, @Local(argsOnly = true) ItemStack stack) {
        if (govnoshevanie2$capacity <= 1) return allowed;
        int index = findStackIndex(stack);
        return Math.min(allowed, stack.getMaxStackSize() - (index < 0 ? 0 : items.get(index).getCount()));
    }

    @WrapMethod(method = "tryInsert")
    private int gv2$splitIntoValidRows(ItemStack stack, Operation<Integer> original) {
        if (govnoshevanie2$capacity <= 1) return original.call(stack);
        int added = 0, count;
        do {
            count = original.call(stack); added += count;
        } while (count > 0 && !stack.isEmpty());
        return added;
    }

    @Inject(method = "<init>()V", at = @At("TAIL"))
    private void govnoshevanie2$copyConstructorCapacity(CallbackInfo ci) {
        govnoshevanie2$capacity = FimozBundleCapacity.copyCapacity();
    }

    @Override
    public int govnoshevanie2$getCapacity() {
        return govnoshevanie2$capacity;
    }

    @Override
    public void govnoshevanie2$setCapacity(int capacity) {
        govnoshevanie2$capacity = Math.max(FimozBundleCapacity.VANILLA_CAPACITY, capacity);
    }

    @ModifyExpressionValue(method = "getMaxAmountToAdd", at = @At(value = "FIELD",
            target = "Lorg/apache/commons/lang3/math/Fraction;ONE:Lorg/apache/commons/lang3/math/Fraction;"))
    private Fraction govnoshevanie2$maximumInsertWeight(Fraction vanillaMaximum) {
        int capacity = FimozBundleCapacity.effectiveCapacity((BundleContents.Mutable) (Object) this);
        return capacity > FimozBundleCapacity.VANILLA_CAPACITY
                ? Fraction.getFraction(capacity, 1) : vanillaMaximum;
    }

    @ModifyExpressionValue(method = "canInsertNewSlots", at = @At(value = "FIELD",
            target = "Lorg/apache/commons/lang3/math/Fraction;ONE:Lorg/apache/commons/lang3/math/Fraction;"))
    private Fraction govnoshevanie2$maximumNewSlotWeight(Fraction vanillaMaximum) {
        int capacity = FimozBundleCapacity.effectiveCapacity((BundleContents.Mutable) (Object) this);
        return capacity > FimozBundleCapacity.VANILLA_CAPACITY
                ? Fraction.getFraction(capacity, 1) : vanillaMaximum;
    }

    @WrapMethod(method = "setItem(ILnet/minecraft/world/item/ItemStack;)Z")
    private boolean govnoshevanie2$setItemWithinCapacity(int slot, ItemStack stack,
            Operation<Boolean> original) {
        return FimozBundleCapacity.withCopyCapacity(govnoshevanie2$capacity,
                () -> original.call(slot, stack));
    }

    @WrapMethod(method = "addSlotWithItem(Lnet/minecraft/world/item/ItemProvider;)Z")
    private boolean govnoshevanie2$addSlotWithinCapacity(net.minecraft.world.item.ItemProvider provider,
            Operation<Boolean> original) {
        return FimozBundleCapacity.withCopyCapacity(govnoshevanie2$capacity,
                () -> original.call(provider));
    }

    @ModifyExpressionValue(method = "getWeightWithAddedItems", at = @At(value = "FIELD",
            target = "Lorg/apache/commons/lang3/math/Fraction;ONE:Lorg/apache/commons/lang3/math/Fraction;"))
    private static Fraction govnoshevanie2$allowCapacityWeight(Fraction vanillaMaximum) {
        return FimozBundleCapacity.maximumWeight(vanillaMaximum);
    }

    @Inject(method = "toImmutable", at = @At("RETURN"))
    private void govnoshevanie2$copyCapacityToImmutable(CallbackInfoReturnable<BundleContents> callback) {
        FimozBundleCapacity.carryCapacity((BundleContents.Mutable) (Object) this, callback.getReturnValue());
    }
}
