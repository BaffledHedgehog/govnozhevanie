package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.govnoshevanie2.StackAndStairs;
import net.minecraft.core.component.DataComponentExactPredicate;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.trading.ItemCost;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Adds the display stack limit after Polymer projects ItemCosts to a vanilla client. */
@Mixin(value = ItemCost.class, priority = 1100)
public abstract class ItemCostDisplayStackSizeMixin {
    @ModifyExpressionValue(method = "<clinit>", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/codec/StreamCodec;composite(Lnet/minecraft/network/codec/StreamCodec;Ljava/util/function/Function;Lnet/minecraft/network/codec/StreamCodec;Ljava/util/function/Function;Lnet/minecraft/network/codec/StreamCodec;Ljava/util/function/Function;Lcom/mojang/datafixers/util/Function3;)Lnet/minecraft/network/codec/StreamCodec;"))
    private static StreamCodec<RegistryFriendlyByteBuf, ItemCost> govnoshevanie2$preserveDisplayMaxStackSize(
            StreamCodec<RegistryFriendlyByteBuf, ItemCost> codec) {
        return new StreamCodec<>() {
            @Override
            public ItemCost decode(RegistryFriendlyByteBuf buffer) {
                return codec.decode(buffer);
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buffer, ItemCost cost) {
                codec.encode(buffer, govnoshevanie2$displayCost(cost));
            }
        };
    }

    @Unique
    private static ItemCost govnoshevanie2$displayCost(ItemCost cost) {
        if (!StackAndStairs.overridesStackSize64(cost.item())) return cost;
        var existing = cost.components().asPatch().forget(type -> type == DataComponents.MAX_STACK_SIZE)
                .split().added();
        var requested = DataComponentMap.builder().set(DataComponents.MAX_STACK_SIZE, 64).build();
        var components = DataComponentExactPredicate.allOf(DataComponentMap.composite(existing, requested));
        return new ItemCost(cost.item(), cost.count(), components);
    }
}
