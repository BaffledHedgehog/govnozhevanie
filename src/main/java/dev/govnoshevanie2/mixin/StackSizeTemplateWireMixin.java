package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.StackAndStairs;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStackTemplate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Keeps overridden stack limits explicit when Polymer rebuilds nested item templates for clients. */
@Mixin(ItemStackTemplate.class)
abstract class StackSizeTemplateWireMixin {
    @ModifyVariable(method = "<init>(Lnet/minecraft/core/Holder;ILnet/minecraft/core/component/DataComponentPatch;)V",
            at = @At("HEAD"), argsOnly = true)
    private static DataComponentPatch govnoshevanie2$preserveTemplateStackLimit(DataComponentPatch patch,
            @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) Holder<Item> item) {
        return StackAndStairs.explicitStackSize64Patch(item, patch);
    }
}
