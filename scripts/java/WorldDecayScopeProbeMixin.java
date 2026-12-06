package dev.govnoshevanie2.probe.mixin;
import dev.govnoshevanie2.WorldDecay;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(WorldDecay.class)
abstract class WorldDecayScopeProbeMixin {
    @Inject(method="applies",at=@At("HEAD"),cancellable=true)
    private static void gv2$fixture(Level level,CallbackInfoReturnable<Boolean> ci){
        if(level.dimension().identifier().toString().equals("gv2_probe:decay"))ci.setReturnValue(true);
    }
}
