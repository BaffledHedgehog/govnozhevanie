package dev.govnoshevanie2.mixin;
import dev.govnoshevanie2.ExplosionAbsorption;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerExplosion.class)
abstract class ExplosionCaptureMixin {
    @Inject(method = "explode", at = @At("HEAD"))
    private void govnoshevanie2$captureExplosion(CallbackInfoReturnable<Integer> ci) {
        var explosion = (ServerExplosion)(Object)this;
        ExplosionAbsorption.capture(explosion.level(), explosion.center(), explosion.radius());
    }
}
