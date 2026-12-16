package dev.govnoshevanie2.mixin;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
@Mixin(LivingEntity.class)
public interface ArtifactDamageAccess {
    @Invoker("getDamageAfterMagicAbsorb") float gv2$magicAbsorb(DamageSource source,float amount);
    @Invoker("hurtArmor") void gv2$hurtArmor(DamageSource source,float amount);
}
