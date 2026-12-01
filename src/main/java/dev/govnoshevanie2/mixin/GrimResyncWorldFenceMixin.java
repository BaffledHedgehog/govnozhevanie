package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.GrimPlayerDimensionState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Drops delayed Grim block resyncs captured from a world the player has left. */
@Pseudo
@Mixin(targets = "ac.grim.grimac.manager.player.handlers.DefaultResyncHandler", remap = false)
abstract class GrimResyncWorldFenceMixin {
    @Inject(method = "lambda$resyncPositions$1(Lac/grim/grimac/player/GrimPlayer;Lac/grim/grimac/platform/api/world/PlatformWorld;IIIIII)V",
            at = @At("HEAD"), cancellable = true, remap = false)
    private static void govnoshevanie2$cancelOldWorldRegion(
            @Coerce Object player, @Coerce Object capturedWorld,
            int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
            CallbackInfo ci) {
        if (!GrimPlayerDimensionState.isCurrentWorld(player, capturedWorld)) ci.cancel();
    }

    @WrapOperation(method = "lambda$resyncPositions$1(Lac/grim/grimac/player/GrimPlayer;Lac/grim/grimac/platform/api/world/PlatformWorld;IIIIII)V",
            at = @At(value = "INVOKE", target = "Lac/grim/grimac/player/GrimPlayer;runSafely(Ljava/lang/Runnable;)V"),
            remap = false)
    private static void govnoshevanie2$guardDelayedRegionSend(
            @Coerce Object player, Runnable send, Operation<Void> original,
            @Coerce Object enclosingPlayer, @Coerce Object capturedWorld,
            int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        original.call(player, (Runnable) () -> {
            if (GrimPlayerDimensionState.isCurrentWorld(player, capturedWorld)) send.run();
        });
    }

    @Inject(method = "lambda$resyncPosition$3(Lac/grim/grimac/player/GrimPlayer;IIILac/grim/grimac/platform/api/world/PlatformWorld;III)V",
            at = @At("HEAD"), cancellable = true, remap = false)
    private static void govnoshevanie2$cancelOldWorldBlock(
            @Coerce Object player, int x, int y, int z, @Coerce Object capturedWorld,
            int chunkX, int chunkZ, int sequence, CallbackInfo ci) {
        if (!GrimPlayerDimensionState.isCurrentWorld(player, capturedWorld)) ci.cancel();
    }

    @WrapOperation(method = "lambda$resyncPosition$3(Lac/grim/grimac/player/GrimPlayer;IIILac/grim/grimac/platform/api/world/PlatformWorld;III)V",
            at = @At(value = "INVOKE", target = "Lac/grim/grimac/player/GrimPlayer;runSafely(Ljava/lang/Runnable;)V"),
            remap = false)
    private static void govnoshevanie2$guardDelayedBlockSend(
            @Coerce Object player, Runnable send, Operation<Void> original,
            @Coerce Object enclosingPlayer, int x, int y, int z,
            @Coerce Object capturedWorld, int chunkX, int chunkZ, int sequence) {
        original.call(player, (Runnable) () -> {
            if (GrimPlayerDimensionState.isCurrentWorld(player, capturedWorld)) send.run();
        });
    }
}
