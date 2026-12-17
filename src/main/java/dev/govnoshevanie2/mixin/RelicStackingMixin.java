package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NexusArtifacts;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Identical damaged relics can merge; ordinary damageable equipment keeps vanilla rules. */
@Mixin(ItemStack.class)
abstract class RelicStackingMixin {
    @Inject(method="isStackable",at=@At("HEAD"),cancellable=true)
    private void gv2$stackRelics(CallbackInfoReturnable<Boolean> callback){
        if(NexusArtifacts.isArtifact((ItemStack)(Object)this))callback.setReturnValue(true);
    }
    @Inject(method="applyDamage",at=@At("RETURN"))
    private void gv2$nextRelicAfterBreak(int damage,net.minecraft.server.level.ServerPlayer player,
            java.util.function.Consumer<ItemStack> onBreak,CallbackInfo callback){
        var stack=(ItemStack)(Object)this;
        // Native durability assumes a one-item stack; only the used relic breaks.
        if(NexusArtifacts.isArtifact(stack)&&stack.isBroken())stack.setDamageValue(0);
    }
}
