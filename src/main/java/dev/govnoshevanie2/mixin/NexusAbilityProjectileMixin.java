package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NexusAbilityTriggers;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Projectile.class)
abstract class NexusAbilityProjectileMixin {
    @Unique private boolean gv2$launched;
    @Inject(method = "shoot", at = @At("RETURN"))
    private void gv2$launch(double x, double y, double z, float speed, float deviation, CallbackInfo ci) {
        Projectile self = (Projectile)(Object)this;
        if (!gv2$launched && self.getOwner() instanceof LivingEntity owner) {
            gv2$launched = true;
            NexusAbilityTriggers.fire("projectile_launch", owner, self, self.position(), null);
        }
    }
    @Inject(method = "onHit", at = @At("HEAD"))
    private void gv2$impact(HitResult hit, CallbackInfo ci) {
        Projectile self = (Projectile)(Object)this;
        if (!(self.getOwner() instanceof LivingEntity owner)) return;
        var target = hit instanceof EntityHitResult entityHit ? entityHit.getEntity() : null;
        NexusAbilityTriggers.fire("projectile_hit", owner, target, hit.getLocation(), null);
        if (hit instanceof EntityHitResult) NexusAbilityTriggers.fire("projectile_hit_entity", owner, target, hit.getLocation(), null);
        else if (hit instanceof BlockHitResult) NexusAbilityTriggers.fire("projectile_hit_block", owner, null, hit.getLocation(), null);
    }
}
