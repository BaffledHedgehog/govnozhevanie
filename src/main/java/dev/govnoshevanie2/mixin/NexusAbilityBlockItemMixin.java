package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NexusAbilityTriggers;
import dev.govnoshevanie2.Content;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockItem.class)
abstract class NexusAbilityBlockItemMixin {
    @Unique private ItemStack gv2$placedItem;
    @Inject(method = "place", at = @At("HEAD"))
    private void gv2$beforePlace(BlockPlaceContext context, CallbackInfoReturnable<InteractionResult> cir) {
        ItemStack stack = context.getItemInHand();
        gv2$placedItem = stack.has(Content.NEXUS_ABILITY) ? stack.copy() : stack;
    }
    @Inject(method = "place", at = @At("RETURN"))
    private void gv2$placed(BlockPlaceContext context, CallbackInfoReturnable<InteractionResult> cir) {
        ItemStack before = gv2$placedItem; gv2$placedItem = null;
        if (context.getPlayer() != null && before != null && cir.getReturnValue().consumesAction())
            NexusAbilityTriggers.fire("block_place", context.getPlayer(), null, Vec3.atCenterOf(context.getClickedPos()), context.getItemInHand().isEmpty() ? before : context.getItemInHand());
    }
}
