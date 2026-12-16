package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.ArtifactCombat;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Keeps evasion and all typed additions inside the same native incoming-hit pipeline. */
public final class ArtifactCombatMixins {
    private ArtifactCombatMixins() {}

    @Mixin(LivingEntity.class)
    public static abstract class Incoming {
        @WrapMethod(method = "hurtServer")
        private boolean gv2$evasionAndTypedDamage(ServerLevel level, DamageSource source, float amount, Operation<Boolean> original) {
            LivingEntity victim = (LivingEntity)(Object)this;
            if (ArtifactCombat.evade(victim, source)) return false;
            ArtifactCombat.Attack attack = ArtifactCombat.begin(victim, source, amount);
            if (attack == null) return original.call(level, source, amount);
            try {
                return original.call(level, source, (float)Math.min(Float.MAX_VALUE, attack.totalRaw()));
            } finally {
                ArtifactCombat.end(attack);
            }
        }
    }

    @Mixin(LivingEntity.class)
    public static abstract class TypedDamage {
        @WrapOperation(method = "actuallyHurt", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getDamageAfterArmorAbsorb(Lnet/minecraft/world/damagesource/DamageSource;F)F"))
        private float gv2$baseProtection(LivingEntity self, DamageSource source, float amount, Operation<Float> original) {
            return original.call(self, source, ArtifactCombat.baseArmor(self, source, amount));
        }

        @WrapOperation(method = "actuallyHurt", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getDamageAfterMagicAbsorb(Lnet/minecraft/world/damagesource/DamageSource;F)F"))
        private float gv2$typedProtection(LivingEntity self, DamageSource source, float baseAfterArmor, Operation<Float> original) {
            return ArtifactCombat.combineTyped(self, source, baseAfterArmor, original.call(self, source, baseAfterArmor));
        }
    }

    @Mixin(Player.class)
    public static abstract class PlayerTypedDamage {
        @WrapOperation(method = "actuallyHurt", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getDamageAfterArmorAbsorb(Lnet/minecraft/world/damagesource/DamageSource;F)F"))
        private float gv2$basePlayerProtection(Player self, DamageSource source, float amount, Operation<Float> original) {
            return original.call(self, source, ArtifactCombat.baseArmor(self, source, amount));
        }

        @WrapOperation(method = "actuallyHurt", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getDamageAfterMagicAbsorb(Lnet/minecraft/world/damagesource/DamageSource;F)F"))
        private float gv2$playerTypedProtection(Player self, DamageSource source, float baseAfterArmor, Operation<Float> original) {
            return ArtifactCombat.combineTyped(self, source, baseAfterArmor, original.call(self, source, baseAfterArmor));
        }
    }
}