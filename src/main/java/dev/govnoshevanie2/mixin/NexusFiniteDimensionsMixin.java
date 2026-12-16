package dev.govnoshevanie2.mixin;

import net.minecraft.world.entity.EntityDimensions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

/** Preserve finite float geometry when a rare large scale overflows multiplication. */
@Mixin(EntityDimensions.class)
abstract class NexusFiniteDimensionsMixin {
    @ModifyArgs(method="scale(FF)Lnet/minecraft/world/entity/EntityDimensions;",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/entity/EntityDimensions;<init>(FFFLnet/minecraft/world/entity/EntityAttachments;Z)V"))
    private void gv2$finiteDimensions(Args args) {
        for(int i=0;i<3;i++) {
            float value=args.get(i);
            if(value==Float.POSITIVE_INFINITY)args.set(i,Float.MAX_VALUE);
        }
    }
}
