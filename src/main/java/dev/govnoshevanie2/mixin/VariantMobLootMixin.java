package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.PhaseleonZombie;
import dev.govnoshevanie2.ResonantCreeper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Mob.class)
abstract class VariantMobLootMixin {
    @Inject(method = "dropFromLootTable", at = @At("TAIL"))
    private void gv2$crimsonHeart(ServerLevel level, DamageSource source, boolean playerKill, CallbackInfo result) {
        var mob = (Mob) (Object) this;
        if (dev.govnoshevanie2.CrimsonWitherSkeleton.isCrimson(mob))
            mob.dropFromLootTable(level, source, playerKill, dev.govnoshevanie2.CrimsonWitherSkeleton.LOOT);
    }
    @Inject(method = "getBaseExperienceReward", at = @At("HEAD"), cancellable = true)
    private void gv2$experience(ServerLevel level, CallbackInfoReturnable<Integer> result) {
        var mob = (Mob)(Object)this;
        if (ResonantCreeper.isResonant(mob)) result.setReturnValue(250);
        else if (PhaseleonZombie.isPhase(mob)) result.setReturnValue(100);
    }

    @Inject(method = "dropFromLootTable", at = @At("HEAD"), cancellable = true)
    private void gv2$loot(ServerLevel level, DamageSource source, boolean playerKill, CallbackInfo result) {
        var mob = (Mob)(Object)this;
        if (ResonantCreeper.isResonant(mob)) {
            mob.dropFromLootTable(level, source, playerKill, ResonantCreeper.LOOT);
            result.cancel();
        }
    }
}
