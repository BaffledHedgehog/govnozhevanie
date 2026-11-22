package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.PhaseleonZombie;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
public abstract class PlayerHurtSoundMixin {
    @Inject(method = "getHurtSound", at = @At("HEAD"), cancellable = true)
    private void phaseleonSilentHit(DamageSource source, CallbackInfoReturnable<SoundEvent> result) {
        // Suppress before emission too, rather than letting an audio thread race the stop packet.
        if (source.getEntity() != null && source.is(DamageTypes.MOB_ATTACK)
                && PhaseleonZombie.isPhase(source.getEntity())) result.setReturnValue(null);
    }
}
