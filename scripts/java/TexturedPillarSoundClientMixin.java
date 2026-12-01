package dev.govnoshevanie2.pillarsync.mixin;

import dev.govnoshevanie2.TexturedPillarClientProbe;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundEngine.PlayResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SoundEngine.class)
abstract class TexturedPillarSoundClientMixin {
    @Inject(method = "play", at = @At("RETURN"))
    private void gv2$recordStartedSound(SoundInstance sound, CallbackInfoReturnable<PlayResult> callback) {
        TexturedPillarClientProbe.recordAudioStart(sound.getIdentifier().toString(),
                callback.getReturnValue().name(), sound.getSource().name(),
                sound.getX(), sound.getY(), sound.getZ());
    }
}
