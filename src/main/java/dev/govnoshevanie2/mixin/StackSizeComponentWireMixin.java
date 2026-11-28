package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.StackAndStairs;
import dev.govnoshevanie2.StoryBookItem;
import dev.govnoshevanie2.StoryMapItem;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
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
    @Unique
    private static final int GOVNOSHEVANIE2_STACK_SIZE = 64;

    @Shadow @Final private PatchedDataComponentMap components;

    @Inject(method = "<init>(Lnet/minecraft/core/Holder;ILnet/minecraft/core/component/PatchedDataComponentMap;)V",
            at = @At("TAIL"))
    private void govnoshevanie2$writeStackLimit(Holder<Item> item, int count,
            PatchedDataComponentMap components, CallbackInfo callback) {
        if (govnoshevanie2$overridesStackSize(item)) {
            govnoshevanie2$forceWireStackLimit(components);
        }
    }

    @ModifyVariable(method = {"applyComponentsAndValidate",
            "applyComponents(Lnet/minecraft/core/component/DataComponentPatch;)V"},
            at = @At("HEAD"), argsOnly = true)
    private DataComponentPatch govnoshevanie2$preserveStackLimit(DataComponentPatch patch) {
        var stack = (ItemStack) (Object) this;
        if (!govnoshevanie2$overridesStackSize(stack.typeHolder())
                || Integer.valueOf(GOVNOSHEVANIE2_STACK_SIZE).equals(
                        patch.get(stack, DataComponents.MAX_STACK_SIZE))) {
            return patch;
        }

        var parts = patch.split();
        var normalized = DataComponentPatch.builder().set(parts.added());
        parts.removed().forEach(normalized::remove);
        return normalized.set(DataComponents.MAX_STACK_SIZE, GOVNOSHEVANIE2_STACK_SIZE).build();
    }

    @Inject(method = {"applyComponentsAndValidate",
            "applyComponents(Lnet/minecraft/core/component/DataComponentPatch;)V"},
            at = @At("TAIL"))
    private void govnoshevanie2$keepWireStackLimit(DataComponentPatch patch, CallbackInfo callback) {
        if (govnoshevanie2$overridesStackSize(((ItemStack) (Object) this).typeHolder())) {
            govnoshevanie2$forceWireStackLimit(components);
        }
    }

    @Unique
    private static void govnoshevanie2$forceWireStackLimit(PatchedDataComponentMap components) {
        var patch = components.asPatch();
        if (Integer.valueOf(GOVNOSHEVANIE2_STACK_SIZE).equals(
                patch.get(DataComponentMap.EMPTY, DataComponents.MAX_STACK_SIZE))) return;
        var parts = patch.split();
        var normalized = DataComponentPatch.builder().set(parts.added());
        parts.removed().forEach(normalized::remove);
        // restorePatch retains an explicit value even when it equals the server item's default.
        components.restorePatch(normalized.set(DataComponents.MAX_STACK_SIZE, GOVNOSHEVANIE2_STACK_SIZE).build());
    }

    @Unique
    private static boolean govnoshevanie2$overridesStackSize(Holder<Item> item) {
        return StackAndStairs.usesStackSize64(item.unwrapKey().orElse(null))
                || item.value() instanceof StoryBookItem || item.value() instanceof StoryMapItem;
    }
}
