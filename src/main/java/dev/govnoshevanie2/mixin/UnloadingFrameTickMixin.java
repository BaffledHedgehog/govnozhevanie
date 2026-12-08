package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.UnloadingFrames;
import dev.govnoshevanie2.TrackingMapArrows;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import net.minecraft.world.entity.decoration.ItemFrame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockAttachedEntity.class)
abstract class UnloadingFrameTickMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void gv2$unload(CallbackInfo ci) {
        if ((Object) this instanceof ItemFrame frame) {
            UnloadingFrames.tick(frame);
            TrackingMapArrows.updateFrame(frame);
        }
    }
}
