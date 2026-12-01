package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.EndDragonMechanics;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Endermite;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Mob.class)
abstract class EndermanDragonMiteTargetMixin {
    @Inject(method = "canAttack", at = @At("HEAD"), cancellable = true)
    private void gv2$ignoreDragonMites(LivingEntity target, CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof net.minecraft.world.entity.monster.Enderman
                && target instanceof Endermite mite && EndDragonMechanics.isDragonMite(mite)) {
            cir.setReturnValue(false);
        }
    }
}
