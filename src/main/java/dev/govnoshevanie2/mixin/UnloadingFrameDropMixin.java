package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.Content;
import dev.govnoshevanie2.UnloadingFrames;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ItemFrame.class)
abstract class UnloadingFrameDropMixin {
    @Inject(method = "hurtServer", at = @At("HEAD"), cancellable = true)
    private void gv2$explosionProof(net.minecraft.server.level.ServerLevel level,
            net.minecraft.world.damagesource.DamageSource source, float amount,
            CallbackInfoReturnable<Boolean> cir) {
        if (source.is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION)
                && UnloadingFrames.isUnloading((ItemFrame)(Object)this)) cir.setReturnValue(false);
    }

    @Inject(method = "getFrameItemStack", at = @At("HEAD"), cancellable = true)
    private void gv2$keepFrameVariant(CallbackInfoReturnable<ItemStack> cir) {
        ItemFrame frame = (ItemFrame) (Object) this;
        if (UnloadingFrames.isUnloading(frame))
            cir.setReturnValue(new ItemStack(UnloadingFrames.isSlow(frame)
                    ? Content.SLOW_UNLOADING_FRAME : Content.UNLOADING_FRAME));
    }

    /** Skip the entire explosion interaction, including knockback that can break hanging entities. */
    @Mixin(net.minecraft.world.entity.Entity.class)
    static abstract class Explosion {
        @Inject(method = "ignoreExplosion", at = @At("HEAD"), cancellable = true)
        private void gv2$ignoreBlast(net.minecraft.world.level.Explosion explosion,
                CallbackInfoReturnable<Boolean> cir) {
            if ((Object)this instanceof ItemFrame frame && UnloadingFrames.isUnloading(frame))
                cir.setReturnValue(true);
        }
    }
}
