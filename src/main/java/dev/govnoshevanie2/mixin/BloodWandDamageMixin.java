package dev.govnoshevanie2.mixin;
import dev.govnoshevanie2.BloodWandItem;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
@Mixin(LivingEntity.class)
abstract class BloodWandDamageMixin {
    @ModifyVariable(method="hurtServer",at=@At("HEAD"),argsOnly=true)
    private float gv2$wandVulnerability(float amount){return amount*BloodWandItem.incomingMultiplier((LivingEntity)(Object)this);}
}
