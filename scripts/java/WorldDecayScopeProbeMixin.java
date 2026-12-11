package dev.govnoshevanie2.probe.mixin;
import dev.govnoshevanie2.WorldDecay;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(WorldDecay.class)
abstract class WorldDecayScopeProbeMixin {
    @Inject(method="context",at=@At("RETURN"),cancellable=true)
    private static void gv2$fixtureContext(net.minecraft.world.level.LevelAccessor access,CallbackInfoReturnable<WorldDecay.Context> ci){
        var level=access instanceof net.minecraft.server.level.ServerLevel server?server
                :access instanceof net.minecraft.server.level.WorldGenRegion region?region.getLevel():null;
        if(level!=null && level.dimension().identifier().toString().equals("gv2_probe:decay")){
            var value=ci.getReturnValue();
            ci.setReturnValue(new WorldDecay.Context(true,value.seed(),value.originX(),value.originZ(),value.minY(),value.maxY(),value.seaLevel()));
        }
    }
    @Inject(method="applies",at=@At("HEAD"),cancellable=true)
    private static void gv2$fixture(Level level,CallbackInfoReturnable<Boolean> ci){
        if(level.dimension().identifier().toString().equals("gv2_probe:decay"))ci.setReturnValue(true);
    }
}
