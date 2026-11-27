package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.RecipeDisplays;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = SlotDisplay.class, priority = 1100)
public interface RecipeSlotDisplayMixin {
    @ModifyExpressionValue(method = "<clinit>", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/codec/StreamCodec;dispatch(Ljava/util/function/Function;Ljava/util/function/Function;)Lnet/minecraft/network/codec/StreamCodec;"))
    private static StreamCodec<RegistryFriendlyByteBuf, SlotDisplay> govnoshevanie2$polymerizeRecipeDisplays(
            StreamCodec<RegistryFriendlyByteBuf, SlotDisplay> original) {
        return RecipeDisplays.wrap(original);
    }
}
