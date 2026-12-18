package dev.govnoshevanie2.mixin;

import dev.vox.lss.common.processing.AbstractPlayerRequestState;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "dev.vox.lss.common.processing.AbstractPlayerRequestState", remap = false)
abstract class LssPlayerStateMixin {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void gv2$holdUntilMainThreadDiscovery(CallbackInfo ci) {
        ((AbstractPlayerRequestState<?>)(Object)this).requireProbeHandoff();
    }
}
