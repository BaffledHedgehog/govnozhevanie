package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.EndDragonMechanics;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonHoldingPatternPhase;
import net.minecraft.world.entity.boss.enderdragon.phases.AbstractDragonPhaseInstance;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(DragonHoldingPatternPhase.class)
abstract class PhantomDragonFlightMixin extends AbstractDragonPhaseInstance {
    protected PhantomDragonFlightMixin(EnderDragon dragon) { super(dragon); }
    @Shadow private Vec3 targetLocation;
    @Inject(method = "findNewTarget", at = @At("HEAD"), cancellable = true)
    private void gv2$flyWithoutLandingOrFiring(ServerLevel level, CallbackInfo ci) {
        if (EndDragonMechanics.isPhantom(dragon)) {
            targetLocation = EndDragonMechanics.phantomFlightTarget(dragon, level);
            ci.cancel();
        }
    }
}
