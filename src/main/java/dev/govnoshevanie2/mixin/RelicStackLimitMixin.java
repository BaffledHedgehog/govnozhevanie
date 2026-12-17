package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NexusArtifacts;
import net.minecraft.world.item.ItemInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Retain codec-valid native durability while giving relic stacks/templates bundle weight 1/64. */
@Mixin(ItemInstance.class)
public interface RelicStackLimitMixin {
    @Inject(method="getMaxStackSize",at=@At("HEAD"),cancellable=true)
    private void gv2$relicLimit(CallbackInfoReturnable<Integer> callback){
        if(NexusArtifacts.isRelic((ItemInstance)(Object)this))callback.setReturnValue(64);
    }
}
