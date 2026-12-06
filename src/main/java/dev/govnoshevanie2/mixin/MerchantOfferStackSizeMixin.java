package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.StackAndStairs;
import net.minecraft.core.component.DataComponentExactPredicate;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Optional;

/** Puts server stack-size overrides into the client display cost without changing server trade matching. */
@Mixin(MerchantOffer.class)
public abstract class MerchantOfferStackSizeMixin {
    @WrapOperation(method="writeToStream",at=@At(value="INVOKE",
            target="Lnet/minecraft/network/codec/StreamCodec;encode(Ljava/lang/Object;Ljava/lang/Object;)V"))
    private static void govnoshevanie2$encodeMerchantCost(StreamCodec codec,Object buffer,Object value,Operation<Void> original) {
        if(value instanceof ItemCost cost)value=gv2$clientStackCost(cost);
        else if(value instanceof Optional<?> optional)value=optional.map(cost->cost instanceof ItemCost itemCost?gv2$clientStackCost(itemCost):cost);
        original.call(codec,buffer,value);
    }

    @Unique
    private static ItemCost gv2$clientStackCost(ItemCost cost) {
        if(!StackAndStairs.overridesStackSize64(cost.item()))return cost;
        var existing=cost.components().asPatch().forget(type->type==DataComponents.MAX_STACK_SIZE).split().added();
        var requested=DataComponentMap.builder().set(DataComponents.MAX_STACK_SIZE,64).build();
        var display=DataComponentExactPredicate.allOf(DataComponentMap.composite(existing,requested));
        return new ItemCost(cost.item(),cost.count(),display);
    }
}
