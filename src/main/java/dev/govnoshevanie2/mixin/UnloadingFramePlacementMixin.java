package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.govnoshevanie2.Content;
import dev.govnoshevanie2.UnloadingFrames;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.HangingEntityItem;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(HangingEntityItem.class)
abstract class UnloadingFramePlacementMixin {
    @Inject(method = "useOn", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/decoration/HangingEntity;survives()Z"))
    private void gv2$markFrame(UseOnContext context, CallbackInfoReturnable<InteractionResult> cir,
                              @Local HangingEntity entity) {
        if (context.getLevel() instanceof ServerLevel
                && (context.getItemInHand().is(Content.UNLOADING_FRAME)
                || context.getItemInHand().is(Content.SLOW_UNLOADING_FRAME))
                && entity instanceof ItemFrame frame)
            UnloadingFrames.mark(frame, context.getItemInHand().is(Content.SLOW_UNLOADING_FRAME));
    }
}
