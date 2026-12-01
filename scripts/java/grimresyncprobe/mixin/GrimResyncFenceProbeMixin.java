package dev.govnoshevanie2.grimprobe.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.GrimResyncWorldFenceProbe;
import dev.govnoshevanie2.GrimResyncWorldFenceProbeTasks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Probe-only scheduler gates that hold actual Grim resync callbacks over a level change. */
@Pseudo
@Mixin(targets = "ac.grim.grimac.manager.player.handlers.DefaultResyncHandler", remap = false)
abstract class GrimResyncFenceProbeMixin {
    @WrapOperation(method = "resyncPositions(Lac/grim/grimac/player/GrimPlayer;IIIIII)V",
            at = @At(value = "INVOKE", target = "Lac/grim/grimac/platform/api/scheduler/RegionScheduler;execute(Lac/grim/grimac/api/plugin/GrimPlugin;Lac/grim/grimac/platform/api/world/PlatformWorld;IILjava/lang/Runnable;)V"),
            remap = false)
    private static void govnoshevanie2$holdRegionCallback(
            @Coerce Object scheduler, @Coerce Object plugin, @Coerce Object world,
            int chunkX, int chunkZ, Runnable task, Operation<Void> original) {
        if (GrimResyncWorldFenceProbe.captureRegionTask(task)) return;
        original.call(scheduler, plugin, world, chunkX, chunkZ, task);
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "lambda$resyncPositions$0(Lac/grim/grimac/player/GrimPlayer;Lcom/github/retrooper/packetevents/wrapper/play/server/WrapperPlayServerMultiBlockChange;)V",
            at = @At("HEAD"), remap = false)
    private static void govnoshevanie2$countRegionSend(@Coerce Object player, @Coerce Object packet, CallbackInfo ci) {
        GrimResyncWorldFenceProbe.recordResyncSend(player);
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "lambda$resyncPosition$2(Lac/grim/grimac/player/GrimPlayer;IIIII)V",
            at = @At("HEAD"), remap = false)
    private static void govnoshevanie2$countSingleSend(@Coerce Object player, int x, int y, int z,
                                                        int blockState, int sequence, CallbackInfo ci) {
        GrimResyncWorldFenceProbe.recordResyncSend(player);
    }
}
