package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NexusProjectileSpawns;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractArrow.class)
abstract class NexusArrowLifetimeMixin {
    @Shadow protected abstract boolean isInGround();
    @Unique private int gv2$nexusEmbeddedTicks;

    @Inject(method = "tick", at = @At("TAIL"))
    private void gv2$expireEmbedded(CallbackInfo ci) {
        AbstractArrow arrow = (AbstractArrow) (Object) this;
        if (arrow.level().isClientSide() || !arrow.entityTags().contains(NexusProjectileSpawns.PROJECTILE_TAG)) return;
        if (!isInGround()) { gv2$nexusEmbeddedTicks = 0; return; }
        if (++gv2$nexusEmbeddedTicks >= 100) arrow.discard();
    }
}
