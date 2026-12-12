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
    @Inject(method = "getBaseExperienceReward", at = @At("HEAD"), cancellable = true)
    private void gv2$experience(ServerLevel level, CallbackInfoReturnable<Integer> result) {
        var mob = (Mob)(Object)this;
        if (ResonantCreeper.isResonant(mob)) result.setReturnValue(250);
        else if (PhaseleonZombie.isPhase(mob)) result.setReturnValue(100);
        else if (dev.govnoshevanie2.CrimsonWitherSkeleton.isCrimson(mob)) result.setReturnValue(500);
        else if (dev.govnoshevanie2.Ronin.isRonin(mob) && !dev.govnoshevanie2.Ronin.isClone(mob)) result.setReturnValue(2000);
    }

    @Inject(method = "dropFromLootTable", at = @At("HEAD"), cancellable = true)
    private void gv2$loot(ServerLevel level, DamageSource source, boolean playerKill, CallbackInfo result) {
        var mob = (Mob)(Object)this;
        if (dev.govnoshevanie2.BedrockZombifiedPiglin.isBedrock(mob)) {
            mob.dropFromLootTable(level, source, playerKill, dev.govnoshevanie2.BedrockZombifiedPiglin.LOOT);
            result.cancel();
        } else if (dev.govnoshevanie2.HellTower.isTower(mob)) {
            mob.dropFromLootTable(level, source, playerKill, dev.govnoshevanie2.HellTower.LOOT);
            result.cancel();
        } else if (dev.govnoshevanie2.Darkst.isDarkst(mob)) {
            mob.dropFromLootTable(level, source, playerKill, dev.govnoshevanie2.Darkst.LOOT);
            result.cancel();
        } else if (dev.govnoshevanie2.Inverman.isInverman(mob)) {
            mob.dropFromLootTable(level, source, playerKill, net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.LOOT_TABLE, dev.govnoshevanie2.Govnoshevanie2.id("entities/inverman")));
            result.cancel();
        } else if (ResonantCreeper.isResonant(mob)) {
            mob.dropFromLootTable(level, source, playerKill, ResonantCreeper.LOOT);
            result.cancel();
        } else if (dev.govnoshevanie2.CrimsonWitherSkeleton.isCrimson(mob)) {
            mob.dropFromLootTable(level, source, playerKill, dev.govnoshevanie2.CrimsonWitherSkeleton.LOOT);
            result.cancel();
        } else if (dev.govnoshevanie2.Ronin.isRonin(mob)) {
            if (!dev.govnoshevanie2.Ronin.isClone(mob))
                mob.dropFromLootTable(level, source, playerKill, dev.govnoshevanie2.Ronin.LOOT);
            result.cancel();
        }
    }
}
