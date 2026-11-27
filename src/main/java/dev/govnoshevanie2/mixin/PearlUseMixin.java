package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.PhantomPearls;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.EnderpearlItem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EnderpearlItem.class)
abstract class PearlUseMixin {
    @Inject(method = "use", at = @At("RETURN"))
    private void govnoshevanie2$successfulThrow(Level level, Player player, InteractionHand hand,
            CallbackInfoReturnable<InteractionResult> ci) {
        if (player instanceof ServerPlayer serverPlayer && ci.getReturnValue() instanceof InteractionResult.Success)
            PhantomPearls.used(serverPlayer, hand);
    }
}
