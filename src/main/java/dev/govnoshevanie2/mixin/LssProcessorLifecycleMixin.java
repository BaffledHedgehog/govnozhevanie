package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.LssAsyncColumns;
import dev.vox.lss.common.processing.OffThreadProcessor;
import dev.vox.lss.common.processing.RequestRegistration;
import java.util.UUID;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "dev.vox.lss.common.processing.OffThreadProcessor", remap = false)
abstract class LssProcessorLifecycleMixin {
    @Inject(method = "notifyPlayerRemoved", at = @At("RETURN"))
    private void gv2$releaseColumns(UUID player, RequestRegistration registration, CallbackInfo ci) {
        LssAsyncColumns.playerRemoved((OffThreadProcessor<?>)(Object)this, registration);
    }
}
