package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.govnoshevanie2.BrainFood;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;

/** Gives native player-head stacks their food components before server-side use. */
@Mixin(ItemStack.class)
abstract class BrainFoodMixin {
    @WrapMethod(method = "use")
    private InteractionResult gv2$prepareBrainFood(Level level, Player player, InteractionHand hand,
                                                    Operation<InteractionResult> original) {
        ItemStack stack = (ItemStack)(Object)this;
        if (BrainFood.isBrain(stack)) BrainFood.prepare(stack);
        return original.call(level, player, hand);
    }

    @WrapMethod(method = "finishUsingItem")
    private ItemStack gv2$finishBrainFood(Level level, LivingEntity entity, Operation<ItemStack> original) {
        ItemStack stack = (ItemStack)(Object)this;
        return BrainFood.finish(stack, level, entity, () -> original.call(level, entity));
    }
}
