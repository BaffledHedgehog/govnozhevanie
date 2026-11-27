package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.StackAndStairs;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Item.class)
public abstract class ItemStackDefaultsMixin {
    @Inject(method = "<init>", at = @At("HEAD"))
    private static void govnoshevanie2$setRequestedStackComponent(Item.Properties properties, CallbackInfo ci) {
        var accessor = (ItemPropertiesAccessor) (Object) properties;
        if (StackAndStairs.usesStackSize64(accessor.govnoshevanie2$getItemId())) {
            properties.component(DataComponents.MAX_STACK_SIZE, 64);
        }
    }
}
