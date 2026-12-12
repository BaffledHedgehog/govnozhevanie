package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.SurveillanceCameras;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Captures every server-side entity removal so tracking bugs cannot be lost. */
@Mixin(Entity.class)
public abstract class TrackingBugEntityRemovalMixin {
    @Inject(method = "setRemoved", at = @At("RETURN"))
    private void govnoshevanie2$releaseTrackingBug(Entity.RemovalReason reason, CallbackInfo ci) {
        Entity entity = (Entity) (Object) this;
        if (!entity.level().isClientSide()) SurveillanceCameras.onEntityRemoved(entity);
    }
}
