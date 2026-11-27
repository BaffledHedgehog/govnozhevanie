package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.StoryTrades;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.item.trading.MerchantOffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractVillager.class)
public abstract class StoryTradeSuccessMixin {
    @Inject(method = "notifyTrade", at = @At("TAIL"))
    private void govnoshevanie2$storyTradeSucceeded(MerchantOffer offer, CallbackInfo ci) {
        StoryTrades.traded((AbstractVillager) (Object) this, offer);
    }
}
