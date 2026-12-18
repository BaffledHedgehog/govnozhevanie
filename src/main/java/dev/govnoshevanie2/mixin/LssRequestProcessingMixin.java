package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.LssAsyncColumns;
import dev.vox.lss.common.processing.LoadedColumnData;
import dev.vox.lss.common.processing.IncomingBatch;
import dev.vox.lss.common.processing.AbstractPlayerRequestState.HeldIncomingBatch;
import dev.vox.lss.networking.server.FabricOffThreadProcessor;
import dev.vox.lss.networking.server.PlayerRequestState;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Pseudo
@Mixin(targets = "dev.vox.lss.networking.server.RequestProcessingService", remap = false)
abstract class LssRequestProcessingMixin {
    @Shadow @Final private MinecraftServer server;
    @Shadow @Final private FabricOffThreadProcessor offThreadProcessor;
    @Unique private LssAsyncColumns gv2$columns;
    @Unique private HeldIncomingBatch gv2$held;

    @Inject(method = "probeLoadedChunks", at = @At("HEAD"), cancellable = true)
    private void gv2$copyLoadedColumns(PlayerRequestState state, ServerLevel level, LongOpenHashSet skipped,
            int budget, CallbackInfoReturnable<Long2ObjectMap<LoadedColumnData>> ci) {
        if (gv2$columns == null) gv2$columns = new LssAsyncColumns(server, offThreadProcessor);
        gv2$held = state.takeFreshIncomingBatchForProbe();
        var probes = gv2$columns.probe(state, level, skipped, budget, gv2$held == null ? null : gv2$held.batch());
        if (probes != null) {
            gv2$release(state, probes);
            ci.setReturnValue(probes);
        }
    }

    @Redirect(method = "probeLoadedChunks", at = @At(value = "INVOKE", target =
            "Ldev/vox/lss/networking/server/PlayerRequestState;peekIncomingBatch()Ldev/vox/lss/common/processing/IncomingBatch;"))
    private IncomingBatch gv2$heldFallbackBatch(PlayerRequestState state) {
        return gv2$held == null ? state.peekIncomingBatch() : gv2$held.batch();
    }

    @Inject(method = "probeLoadedChunks", at = @At("RETURN"))
    private void gv2$linkFallbackRows(PlayerRequestState state, ServerLevel level, LongOpenHashSet skipped,
            int budget, CallbackInfoReturnable<Long2ObjectMap<LoadedColumnData>> ci) {
        if (gv2$columns != null) gv2$columns.fallbackRows(state, ci.getReturnValue());
        gv2$release(state, ci.getReturnValue());
    }

    @Unique private void gv2$release(PlayerRequestState state, Long2ObjectMap<LoadedColumnData> rows) {
        if (gv2$held != null) {
            state.republishHeldBatch(gv2$held.batch(), gv2$held.offerGeneration(), rows.isEmpty() ? null : rows);
            gv2$held = null;
        }
    }

    @Inject(method = "shutdown", at = @At("RETURN"))
    private void gv2$stopColumns(CallbackInfo ci) {
        if (gv2$columns != null) gv2$columns.close();
    }
}
