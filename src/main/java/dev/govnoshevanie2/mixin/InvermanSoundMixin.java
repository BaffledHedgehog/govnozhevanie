package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.InvermanSounds;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(Entity.class)
abstract class InvermanSoundMixin {
    @ModifyVariable(method="playSound(Lnet/minecraft/sounds/SoundEvent;FF)V",at=@At("HEAD"),argsOnly=true)
    private SoundEvent gv2$reverseEndermanSound(SoundEvent sound) {
        return InvermanSounds.replace((Entity)(Object)this,sound);
    }
}
