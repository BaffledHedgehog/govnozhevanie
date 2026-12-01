package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.govnoshevanie2.PencilMarks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MapItem.class)
public abstract class PencilMapMixin {
    @Inject(method = "getSavedData(Lnet/minecraft/world/level/saveddata/maps/MapId;Lnet/minecraft/world/level/Level;)Lnet/minecraft/world/level/saveddata/maps/MapItemSavedData;", at = @At("RETURN"))
    private static void gv2$restorePencilMarks(MapId id, Level level, CallbackInfoReturnable<MapItemSavedData> cir) {
        PencilMarks.restore(id, level, cir.getReturnValue());
    }

    @WrapMethod(method = {"scaleMap", "lockMap"})
    private static void gv2$copyPencilMarks(ItemStack stack, ServerLevel level, Operation<Void> original) {
        MapId before = stack.get(DataComponents.MAP_ID);
        original.call(stack, level);
        PencilMarks.copy(level, before, stack.get(DataComponents.MAP_ID));
    }
}
