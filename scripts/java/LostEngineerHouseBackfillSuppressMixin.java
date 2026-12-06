package dev.govnoshevanie2.probe.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps prepare mode equivalent to the previous mod version for house placement only. */
@Mixin(targets = "dev.govnoshevanie2.LostEngineerHouse")
public abstract class LostEngineerHouseBackfillSuppressMixin {
    @Inject(method = "placeCandidate", at = @At("HEAD"), cancellable = true)
    private static void gv2$suppressVisitPlacement(ServerLevel level, ChunkPos chunk, CallbackInfo ci) {
        if (Boolean.getBoolean("gv2.houseBackfillPrepare")) ci.cancel();
    }

    @Inject(method = "startBackfill", at = @At("HEAD"), cancellable = true)
    private static void gv2$suppressStartupBackfill(ServerLevel level, CallbackInfo ci) {
        if (Boolean.getBoolean("gv2.houseBackfillPrepare")) ci.cancel();
    }
}