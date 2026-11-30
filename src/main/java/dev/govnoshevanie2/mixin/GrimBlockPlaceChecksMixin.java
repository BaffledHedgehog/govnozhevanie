package dev.govnoshevanie2.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Placement is validated by the native server; Grim must not undo predicted blocks. */
@Pseudo
@Mixin(targets = "ac.grim.grimac.manager.CheckManager", remap = false)
abstract class GrimBlockPlaceChecksMixin {
    @Inject(method = {
            "onBlockPlace(Lac/grim/grimac/utils/anticheat/update/BlockPlace;)V",
            "onPostFlyingBlockPlace(Lac/grim/grimac/utils/anticheat/update/BlockPlace;)V"
    }, at = @At("HEAD"), cancellable = true, remap = false)
    private void govnoshevanie2$nativePlacementOnly(CallbackInfo ci) {
        ci.cancel();
    }
}
