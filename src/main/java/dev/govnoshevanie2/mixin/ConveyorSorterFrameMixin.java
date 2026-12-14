package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.ConveyorSorterBlock;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ItemFrame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
abstract class ConveyorSorterFrameMixin {
    @Inject(method="setRemoved",at=@At("RETURN"))
    private void gv2$restoreSorterFilterFrame(Entity.RemovalReason reason,CallbackInfo ci){
        if((Object)this instanceof ItemFrame frame)ConveyorSorterBlock.frameRemoved(frame,reason);
    }
}
