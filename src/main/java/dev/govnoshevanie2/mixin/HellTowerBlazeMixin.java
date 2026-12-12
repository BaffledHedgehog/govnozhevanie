package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.HellTower;
import net.minecraft.world.entity.monster.Blaze;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Blaze.class)
abstract class HellTowerBlazeMixin {
    @Inject(method = "aiStep", at = @At("TAIL"))
    private void gv2$hellTower(CallbackInfo ci) { HellTower.tick((Blaze)(Object)this); }
}
