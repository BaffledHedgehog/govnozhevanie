package dev.govnoshevanie2.probe.mixin;

import dev.govnoshevanie2.probe.PhantomSkySoundEvents;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SoundManager.class)
public abstract class PhantomSkySoundCaptureMixin {
    @Inject(method = "play", at = @At("HEAD"))
    private void gv2$captureSound(SoundInstance sound,
                                  CallbackInfoReturnable<net.minecraft.client.sounds.SoundEngine.PlayResult> info) {
        PhantomSkySoundEvents.record(sound.getIdentifier().toString());
    }
}
