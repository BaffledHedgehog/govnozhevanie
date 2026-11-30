package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.EndDragonMechanics;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
abstract class PhantomDragonDeathMixin {
    @Inject(method = "die", at = @At("HEAD"), cancellable = true)
    private void gv2$noDeathAnimationOrLoot(DamageSource source, CallbackInfo ci) {
        if ((Object)this instanceof EnderDragon dragon && EndDragonMechanics.isPhantom(dragon)) {
            dragon.discard(); ci.cancel();
        }
    }
}
