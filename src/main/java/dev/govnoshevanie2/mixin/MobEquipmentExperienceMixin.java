package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.MobEquipmentScaling;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Mob.class)
abstract class MobEquipmentExperienceMixin {
    @Shadow protected int xpReward;
    @Inject(method = "getBaseExperienceReward(Lnet/minecraft/server/level/ServerLevel;)I", at = @At("RETURN"), cancellable = true)
    private void gv2$gearExperience(ServerLevel level, CallbackInfoReturnable<Integer> cir) {
        int scaled = MobEquipmentScaling.scaleExperience((Mob)(Object)this, xpReward);
        // Vanilla already adds a random equipment bonus; replace it with the requested
        // gear multiplier rather than multiplying that bonus a second time.
        if (scaled > xpReward) cir.setReturnValue(scaled);
    }
}
