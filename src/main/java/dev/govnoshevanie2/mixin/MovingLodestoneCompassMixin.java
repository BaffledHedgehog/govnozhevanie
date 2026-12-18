package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.govnoshevanie2.MovingLodestones;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.CompassItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.LodestoneTracker;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CompassItem.class)
abstract class MovingLodestoneCompassMixin {
    @Inject(method = "inventoryTick", at = @At("HEAD"))
    private void gv2$followLodestone(ItemStack stack, ServerLevel level, Entity entity, EquipmentSlot slot,
                                    CallbackInfo ci) {
        MovingLodestones.refresh(level, stack);
    }

    @WrapOperation(method = "inventoryTick", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/item/component/LodestoneTracker;tick(Lnet/minecraft/server/level/ServerLevel;)Lnet/minecraft/world/item/component/LodestoneTracker;"))
    private LodestoneTracker gv2$keepMovingTarget(LodestoneTracker tracker, ServerLevel level,
                                                  Operation<LodestoneTracker> original) {
        return MovingLodestones.tick(tracker, level);
    }

    @WrapOperation(method = "useOn", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/item/ItemStack;set(Lnet/minecraft/core/component/DataComponentType;Ljava/lang/Object;)Ljava/lang/Object;"))
    private Object gv2$rememberBinding(ItemStack stack, DataComponentType<Object> type, Object value,
                                       Operation<Object> original, UseOnContext context) {
        Object previous = original.call(stack, type, value);
        if (context.getLevel() instanceof ServerLevel level) MovingLodestones.bind(level, stack);
        return previous;
    }
}
