package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.Content;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Explosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keep the thrown item as the physical source and its thrower as the responsible actor. */
@Mixin(Explosion.class)
public interface ItemExplosionOwnerMixin {
    @Inject(method="getIndirectSourceEntity",at=@At("HEAD"),cancellable=true)
    private static void govnoshevanie2$itemOwner(Entity source, CallbackInfoReturnable<LivingEntity> result) {
        if(source instanceof ItemEntity item && item.getItem().is(Content.OBSCENE_BALL)
                && item.getOwner() instanceof LivingEntity owner) result.setReturnValue(owner);
    }
}
