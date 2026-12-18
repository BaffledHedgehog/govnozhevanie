package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.LssAsyncColumns;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.vox.lss.common.processing.*;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import java.util.UUID;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "dev.vox.lss.common.processing.IncomingRequestRouter", remap = false)
abstract class LssIncomingRouterMixin {
    @Shadow @Final private OffThreadProcessor<?> processor;

    @WrapOperation(method = "processIncomingRequests", at = @At(value = "INVOKE", target =
            "Ldev/vox/lss/common/processing/IncomingRequestRouter;sendQueueFull(Ldev/vox/lss/common/processing/AbstractPlayerRequestState;Ldev/vox/lss/common/processing/TickSnapshot;)Z"))
    private boolean gv2$awaitLoadedSnapshot(@Coerce Object router, AbstractPlayerRequestState<?> state,
            TickSnapshot snapshot, Operation<Boolean> original, @Local IncomingRequest request) {
        return LssAsyncColumns.mustWait(processor, state, snapshot, request)
                || original.call(router, state, snapshot);
    }

    @Inject(method = "resolvedFromLoadedProbe", at = @At("RETURN"))
    private void gv2$consumeLoadedSnapshot(AbstractPlayerRequestState<?> state, UUID player,
            IncomingRequest request, long position, Long2ObjectMap<LoadedColumnData> probes, String dimension,
            CallbackInfoReturnable<Boolean> ci) {
        if (ci.getReturnValue()) LssAsyncColumns.consumed(processor, state, position);
    }
}
