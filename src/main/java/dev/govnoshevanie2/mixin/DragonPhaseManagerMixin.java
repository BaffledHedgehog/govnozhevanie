package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.govnoshevanie2.EndDragonMechanics;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.*;
import org.spongepowered.asm.mixin.*;

@Mixin(EnderDragonPhaseManager.class)
abstract class DragonPhaseManagerMixin {
    @Shadow @Final private EnderDragon dragon;
    @Shadow private DragonPhaseInstance currentPhase;
    @WrapMethod(method = "setPhase")
    private void gv2$phase(EnderDragonPhase<?> requested, Operation<Void> original) {
        var previous = currentPhase;
        original.call(EndDragonMechanics.allowedPhase(dragon, requested));
        if (currentPhase != previous) EndDragonMechanics.phaseChanged(dragon, previous, currentPhase);
    }
}
