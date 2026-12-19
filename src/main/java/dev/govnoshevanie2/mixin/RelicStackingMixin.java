package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NexusArtifacts;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Preserve unused copies if a saved legacy overstacked relic breaks. */
@Mixin(ItemStack.class)
abstract class RelicStackingMixin {
    @Inject(method="applyDamage",at=@At("RETURN"))
    private void gv2$nextRelicAfterBreak(int damage,net.minecraft.server.level.ServerPlayer player,
            java.util.function.Consumer<ItemStack> onBreak,CallbackInfo callback){
        var stack=(ItemStack)(Object)this;
        // Native durability assumes a one-item stack; only the used relic breaks.
        if(NexusArtifacts.isArtifact(stack)&&stack.isBroken())stack.setDamageValue(0);
    }
}
