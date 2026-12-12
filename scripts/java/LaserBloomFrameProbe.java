package dev.govnoshevanie2.beamprobe.mixin;

import dev.govnoshevanie2.beamprobe.LaserBloomRegressionClient;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observes each real render frame, without changing production rendering. */
@Mixin(GameRenderer.class)
public abstract class LaserBloomFrameProbe {
    @Inject(method="render",at=@At("HEAD"))
    private void sample(CallbackInfo ci) {
        var mc=Minecraft.getInstance();
        LaserBloomRegressionClient.sampleFrame(mc,mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
    }
}
