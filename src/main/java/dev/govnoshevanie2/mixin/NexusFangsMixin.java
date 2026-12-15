package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.AdvancedEnchantmentResistance;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.EvokerFangs;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Native evoker fangs remain unchanged; only enchantment-created fangs are resisted. */
@Mixin(EvokerFangs.class)
abstract class NexusFangsMixin {
    @WrapOperation(method="dealDamageTo",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;hurtServer(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;F)Z"))
    private boolean nexus$resistFangs(LivingEntity victim,ServerLevel level,DamageSource source,float damage,Operation<Boolean> original){
        if(((EvokerFangs)(Object)this).entityTags().contains("gv2.nexus_enchantment"))damage=AdvancedEnchantmentResistance.scaleEnchantmentOnly(victim,damage);
        return damage>0&&original.call(victim,level,source,damage);
    }
}
