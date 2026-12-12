package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.NetherRoofMobs;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
abstract class NetherRoofMobNameMixin {
    @Inject(method="getName",at=@At("HEAD"),cancellable=true)
    private void gv2$roofTypeName(CallbackInfoReturnable<Component> result) {
        Entity entity=(Entity)(Object)this;
        if(entity.getCustomName()!=null)return;
        Component name=NetherRoofMobs.defaultName(entity);
        if(name!=null)result.setReturnValue(name);
    }
}
