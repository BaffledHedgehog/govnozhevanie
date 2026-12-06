package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.FimozBundleCapacity;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.component.PatchedDataComponentMap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ItemStack.class)
abstract class FimozItemStackMixin {
    @Shadow @Final private PatchedDataComponentMap components;

    @Inject(method = "<init>(Lnet/minecraft/core/Holder;ILnet/minecraft/core/component/PatchedDataComponentMap;)V",
            at = @At("TAIL"))
    private void govnoshevanie2$normalizeFimozContents(Holder<Item> item, int count,
            PatchedDataComponentMap source, CallbackInfo callback) {
        FimozBundleCapacity.normalize(item, components);
    }

    @Inject(method = "set(Lnet/minecraft/core/component/DataComponentType;Ljava/lang/Object;)Ljava/lang/Object;",
            at = @At("TAIL"))
    private void govnoshevanie2$normalizeSetContents(net.minecraft.core.component.DataComponentType<?> type, Object value,
            CallbackInfoReturnable<Object> callback) {
        if (type == DataComponents.BUNDLE_CONTENTS) {
            FimozBundleCapacity.normalize(((ItemStack) (Object) this).typeHolder(), components);
        }
    }

    @Inject(method = {"applyComponentsAndValidate",
            "applyComponents(Lnet/minecraft/core/component/DataComponentPatch;)V"}, at = @At("TAIL"))
    private void govnoshevanie2$normalizeAppliedPatch(DataComponentPatch patch, CallbackInfo callback) {
        FimozBundleCapacity.normalize(((ItemStack) (Object) this).typeHolder(), components);
    }

    @Inject(method = "applyComponents(Lnet/minecraft/core/component/DataComponentMap;)V", at = @At("TAIL"))
    private void govnoshevanie2$normalizeAppliedComponentMap(
            net.minecraft.core.component.DataComponentMap componentMap, CallbackInfo callback) {
        FimozBundleCapacity.normalize(((ItemStack) (Object) this).typeHolder(), components);
    }
}
