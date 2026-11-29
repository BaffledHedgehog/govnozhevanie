package dev.govnoshevanie2.frameprobe.mixin;

import dev.govnoshevanie2.UnloadingFrameProbe;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Exercises cancellation and synchronous spawn callbacks without production test hooks. */
@Mixin(ServerLevel.class)
abstract class UnloadingFrameRejectMixin {
    @Inject(method = "addFreshEntity", at = @At("HEAD"), cancellable = true)
    private void gv2$reject(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (!(entity instanceof ItemEntity)) return;
        if (UnloadingFrameProbe.rejectNextItem) {
            UnloadingFrameProbe.rejectNextItem = false;
            cir.setReturnValue(false);
        } else if (UnloadingFrameProbe.changeSourceOnSpawn != null) {
            UnloadingFrameProbe.changeSourceOnSpawn.removeItem(1, 1);
            UnloadingFrameProbe.changeSourceOnSpawn = null;
        }
    }
}
