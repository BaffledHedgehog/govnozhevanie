package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.govnoshevanie2.MobEquipmentScaling;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
abstract class LivingEquipmentExperienceMixin {
    @Unique private int govnoshevanie2$deathGearReward = -1;

    @Inject(method = "dropAllDeathLoot", at = @At("HEAD"))
    private void govnoshevanie2$captureGearBeforeDrop(ServerLevel level, DamageSource source, CallbackInfo callback) {
        if ((Object) this instanceof Mob mob) {
            int base = ((MobEquipmentExperienceMixin) mob).govnoshevanie2$baseExperience();
            int scaled = MobEquipmentScaling.scaleExperience(mob, base);
            govnoshevanie2$deathGearReward = scaled > base ? scaled : -1;
        }
    }

    @Inject(method = "dropAllDeathLoot", at = @At("RETURN"))
    private void govnoshevanie2$clearDeathGearReward(ServerLevel level, DamageSource source, CallbackInfo callback) {
        govnoshevanie2$deathGearReward = -1;
    }

    @ModifyExpressionValue(method = "getExperienceReward", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/entity/LivingEntity;getBaseExperienceReward(Lnet/minecraft/server/level/ServerLevel;)I"))
    private int govnoshevanie2$scaleSpeciesExperience(int nativeReward) {
        if (!((Object) this instanceof Mob mob)) return nativeReward;
        int base = ((MobEquipmentExperienceMixin) mob).govnoshevanie2$baseExperience();
        int scaled = govnoshevanie2$deathGearReward >= 0 ? govnoshevanie2$deathGearReward
                : MobEquipmentScaling.scaleExperience(mob, base);
        // Cover species overrides such as Piglin, preserving fixed variant rewards
        // and the native enchantment processing after this expression.
        return scaled > base ? Math.max(nativeReward, scaled) : nativeReward;
    }
}
