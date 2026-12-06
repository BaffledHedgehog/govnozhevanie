package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.AdvancedEnchantmentResistance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Reduces the Sweeping Edge ratio bonus against each secondary victim individually. */
@Mixin(Player.class)
abstract class AdvancedSweepingEdgeResistanceMixin {
    @WrapOperation(method = "doSweepAttack", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/entity/player/Player;getEnchantedDamage(Lnet/minecraft/world/entity/Entity;FLnet/minecraft/world/damagesource/DamageSource;)F"))
    private float gv2$resistSweepingEdge(Player attacker, Entity victim, float nativeDamageInput,
                                         DamageSource source, Operation<Float> original, Entity primaryTarget,
                                         float attackBase, DamageSource attackSource, float attackStrength) {
        float resistedInput = AdvancedEnchantmentResistance.scale(victim) == 1 ? nativeDamageInput
                : AdvancedEnchantmentResistance.sweepingDamageInput(attacker, victim, attackBase);
        return original.call(attacker, victim, resistedInput, source);
    }
}
