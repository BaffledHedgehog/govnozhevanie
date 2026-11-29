package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.PhantomPearls;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.EnderpearlItem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(EnderpearlItem.class)
abstract class PearlUseMixin {
    @WrapMethod(method = "use")
    private InteractionResult govnoshevanie2$successfulThrow(Level level, Player player, InteractionHand hand,
            Operation<InteractionResult> original) {
        var stack = player.getItemInHand(hand);
        var result = original.call(level, player, hand);
        if (player instanceof ServerPlayer serverPlayer && result instanceof InteractionResult.Success)
            PhantomPearls.used(serverPlayer, hand, stack);
        return result;
    }
}
