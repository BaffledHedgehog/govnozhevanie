package dev.govnoshevanie2.mixin;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;
import java.util.Optional;

@Mixin(MerchantOffer.class)
public interface StoryOfferFactory {
    @Mutable @Accessor("priceMultiplier") void gv2$setPriceMultiplier(float multiplier);
    @Accessor("priceMultiplier") float gv2$getPriceMultiplier();

    @Invoker("<init>")
    static MerchantOffer govnoshevanie2$offer(ItemCost first, Optional<ItemCost> second, ItemStack result,
                                             int uses, int maxUses, boolean rewardExp, int specialPrice,
                                             int demand, float priceMultiplier, int xp) {
        throw new AssertionError();
    }

}
