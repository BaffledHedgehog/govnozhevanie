package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NexusArtifacts;
import net.minecraft.world.item.ItemInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Non-damageable relics keep their stack/bundle limit; equipment uses native singletons. */
@Mixin(ItemInstance.class)
public interface RelicStackLimitMixin {
    @Inject(method="getMaxStackSize",at=@At("HEAD"),cancellable=true)
    private void gv2$relicLimit(CallbackInfoReturnable<Integer> callback){
        var item=(ItemInstance)(Object)this;
        if(NexusArtifacts.isRelic(item)&&item.get(net.minecraft.core.component.DataComponents.MAX_DAMAGE)==null)callback.setReturnValue(64);
    }
}
