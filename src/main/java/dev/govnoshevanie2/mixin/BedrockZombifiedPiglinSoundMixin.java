package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.BedrockZombifiedPiglin;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Mob.class)
abstract class BedrockZombifiedPiglinSoundMixin {
    @Inject(method="playAmbientSound",at=@At("HEAD"),cancellable=true)
    private void gv2$bedrockIdle(CallbackInfo callback) {
        if(BedrockZombifiedPiglin.playIdle((Mob)(Object)this))callback.cancel();
    }
}
