package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.EndDragonMechanics;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;

@Mixin(EnderDragon.class)
abstract class EnderDragonRepeatRewardsMixin {
    @ModifyExpressionValue(method = "tickDeath", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/dimension/end/EnderDragonFight;hasPreviouslyKilledDragon()Z"))
    private boolean gv2$giveFullExperienceOnEveryFightKill(boolean previouslyKilled) {
        EnderDragon dragon = (EnderDragon) (Object) this;
        return dragon.getDragonFight() != null && !EndDragonMechanics.isPhantom(dragon)
                ? false : previouslyKilled;
    }

}
