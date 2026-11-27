package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.ResonantCreeper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Creeper.class)
abstract class ResonantCreeperMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void gv2$tick(CallbackInfo result) {
        var creeper = (Creeper)(Object)this;
        if (creeper.level() instanceof net.minecraft.server.level.ServerLevel) ResonantCreeper.tick(creeper);
    }
    @Inject(method = "getSwellDir", at = @At("HEAD"), cancellable = true)
    private void gv2$noFuse(CallbackInfoReturnable<Integer> result) {
        if (ResonantCreeper.isResonant((Creeper)(Object)this)) result.setReturnValue(-1);
    }
    @Inject(method = "isIgnited", at = @At("HEAD"), cancellable = true)
    private void gv2$notIgnited(CallbackInfoReturnable<Boolean> result) {
        if (ResonantCreeper.isResonant((Creeper)(Object)this)) result.setReturnValue(false);
    }
    @Inject(method = {"ignite", "explodeCreeper"}, at = @At("HEAD"), cancellable = true)
    private void gv2$noExplosion(CallbackInfo result) {
        if (ResonantCreeper.isResonant((Creeper)(Object)this)) result.cancel();
    }
    @Inject(method = "mobInteract", at = @At("HEAD"), cancellable = true)
    private void gv2$noIgniter(Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> result) {
        if (ResonantCreeper.isResonant((Creeper)(Object)this)
                && player.getItemInHand(hand).is(net.minecraft.tags.ItemTags.CREEPER_IGNITERS))
            result.setReturnValue(InteractionResult.PASS);
    }
}
