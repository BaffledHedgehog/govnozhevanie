package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.StackAndStairs;
import dev.govnoshevanie2.NexusArtifacts;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.PatchedDataComponentMap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps overridden stack limits explicit in the ItemStack component patch sent to vanilla clients. */
@Mixin(ItemStack.class)
abstract class StackSizeComponentWireMixin {
    @Shadow @Final private PatchedDataComponentMap components;

    @Inject(method = "<init>(Lnet/minecraft/core/Holder;ILnet/minecraft/core/component/PatchedDataComponentMap;)V",
            at = @At("TAIL"))
    private void govnoshevanie2$writeStackLimit(Holder<Item> item, int count,
            PatchedDataComponentMap components, CallbackInfo callback) {
        if (StackAndStairs.overridesStackSize64(item)) {
            govnoshevanie2$forceWireStackLimit(item, components);
        }
    }

    @ModifyVariable(method = {"applyComponentsAndValidate",
            "applyComponents(Lnet/minecraft/core/component/DataComponentPatch;)V"},
            at = @At("HEAD"), argsOnly = true)
    private DataComponentPatch govnoshevanie2$preserveStackLimit(DataComponentPatch patch) {
        var stack = (ItemStack) (Object) this;
        if(StackAndStairs.overridesStackSize64(stack.typeHolder())&&NexusArtifacts.isArtifact(stack))return patch;
        return StackAndStairs.explicitStackSize64Patch(stack.typeHolder(), patch);
    }

    @Inject(method = {"applyComponentsAndValidate",
            "applyComponents(Lnet/minecraft/core/component/DataComponentPatch;)V"},
            at = @At("TAIL"))
    private void govnoshevanie2$keepWireStackLimit(DataComponentPatch patch, CallbackInfo callback) {
        var item = ((ItemStack) (Object) this).typeHolder();
        if (StackAndStairs.overridesStackSize64(item)) govnoshevanie2$forceWireStackLimit(item, components);
    }

    @Unique
    private static void govnoshevanie2$forceWireStackLimit(Holder<Item> item, PatchedDataComponentMap components) {
        var patch = components.asPatch();
        var normalized = StackAndStairs.explicitStackSize64Patch(item, patch);
        if (normalized == patch) return;
        // restorePatch retains an explicit value even when it equals the server item's default.
        components.restorePatch(normalized);
    }

}
