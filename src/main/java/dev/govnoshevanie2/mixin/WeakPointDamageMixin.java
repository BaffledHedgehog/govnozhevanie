package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.govnoshevanie2.WeakPoints;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(LivingEntity.class)
abstract class WeakPointDamageMixin {
    @WrapMethod(method = "hurtServer")
    private boolean gv2$weakPoint(ServerLevel world, DamageSource source, float damage, Operation<Boolean> original) {
        var hit = damage > 0 ? WeakPoints.hit((LivingEntity) (Object) this, source) : null;
        boolean accepted = original.call(world, source, hit == null ? damage : damage * hit.multiplier());
        if (accepted && hit != null) WeakPoints.consume(hit);
        return accepted;
    }
}
