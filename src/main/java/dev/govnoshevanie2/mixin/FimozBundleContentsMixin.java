package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.FimozBundleCapacity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import java.util.stream.Stream;

@Mixin(BundleContents.class)
abstract class FimozBundleContentsMixin implements FimozBundleCapacity.Access {
    @Unique private int govnoshevanie2$capacity = FimozBundleCapacity.VANILLA_CAPACITY;

    @Override
    public int govnoshevanie2$getCapacity() {
        return govnoshevanie2$capacity;
    }

    @Override
    public void govnoshevanie2$setCapacity(int capacity) {
        govnoshevanie2$capacity = Math.max(FimozBundleCapacity.VANILLA_CAPACITY, capacity);
    }

    @Inject(method = "asMutable", at = @At("RETURN"))
    private void govnoshevanie2$copyCapacityToMutable(CallbackInfoReturnable<BundleContents.Mutable> callback) {
        FimozBundleCapacity.carryCapacity((BundleContents) (Object) this, callback.getReturnValue());
    }

    @Inject(method = "copyWithContents(Ljava/util/stream/Stream;)Lnet/minecraft/world/item/component/BundleContents;",
            at = @At("RETURN"))
    private void govnoshevanie2$copyContentsCapacity(Stream<ItemStack> contents,
            CallbackInfoReturnable<BundleContents> callback) {
        FimozBundleCapacity.carryCapacity((BundleContents) (Object) this, callback.getReturnValue());
    }

    @WrapMethod(method = "copyWithContents(Ljava/util/stream/Stream;)Lnet/minecraft/world/item/component/BundleContents;")
    private BundleContents govnoshevanie2$copyWithinCapacity(Stream<ItemStack> contents,
            Operation<BundleContents> original) {
        int capacity = govnoshevanie2$capacity;
        return FimozBundleCapacity.withCopyCapacity(capacity, () -> original.call(contents));
    }
}
