package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.ShoeCoversItem;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.phys.EntityHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractArrow.class)
abstract class ShoeCoversArrowMixin {
    @Inject(method = "onHitEntity", at = @At("HEAD"), cancellable = true)
    private void gv2$equipPair(EntityHitResult hit, CallbackInfo ci) {
        if (ShoeCoversItem.hit((AbstractArrow) (Object) this, hit.getEntity())) ci.cancel();
    }
}
