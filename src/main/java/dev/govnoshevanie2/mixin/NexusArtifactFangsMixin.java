package dev.govnoshevanie2.mixin;
import dev.govnoshevanie2.NexusArtifactProjectiles;
import net.minecraft.world.entity.projectile.EvokerFangs;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
@Mixin(EvokerFangs.class)
public abstract class NexusArtifactFangsMixin {
    @ModifyArg(method="dealDamageTo",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;hurtServer(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;F)Z"),index=2)
    private float gv2$generatedDamage(float nativeDamage){return NexusArtifactProjectiles.fangDamage((EvokerFangs)(Object)this,nativeDamage);}
}
