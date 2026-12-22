package dev.govnoshevanie2.mixin;
import dev.govnoshevanie2.AdvancedArmor;
import net.minecraft.server.level.*;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(LivingEntity.class)
abstract class AdvancedArmorDamageMixin {
    @Shadow protected float lastHurt;
    @Inject(method="hurtServer",at=@At("HEAD"),cancellable=true)
    private void gv2$transfer(ServerLevel world,DamageSource source,float damage,CallbackInfoReturnable<Boolean> cir){
        if(AdvancedArmor.transfer(world,(LivingEntity)(Object)this,source,damage,lastHurt))cir.setReturnValue(false);
    }
    @Inject(method="checkTotemDeathProtection",at=@At("RETURN"),cancellable=true)
    private void gv2$reincarnate(DamageSource source,CallbackInfoReturnable<Boolean> cir){
        if(!cir.getReturnValueZ() && (Object)this instanceof ServerPlayer player && AdvancedArmor.reincarnate(player))cir.setReturnValue(true);
    }
}
