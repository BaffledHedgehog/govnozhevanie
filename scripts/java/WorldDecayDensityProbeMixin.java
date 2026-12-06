package dev.govnoshevanie2.probe.mixin;
import dev.govnoshevanie2.WorldDecayRules;
import dev.govnoshevanie2.WorldDecayProbe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(WorldDecayRules.class)
abstract class WorldDecayDensityProbeMixin {
    @Inject(method="terrainDensity",at=@At("HEAD"))
    private static void gv2$input(long seed,int x,int y,int z,double distance,int minY,int maxY,int seaLevel,double vanilla,CallbackInfoReturnable<Double> cir){WorldDecayProbe.recordInput(y,vanilla);}
}
