package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.govnoshevanie2.PistonChunkGuard;

import dev.govnoshevanie2.CopperNetworks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.SignalGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Intercept the shared vanilla power queries, including diode side inputs. */
@Mixin(SignalGetter.class)
public interface CopperSignalMixin {
    /** Ignore circuit power throughout native strong-power forwarding as well as direct inputs. */
    @WrapMethod(method = "hasNeighborSignal")
    private boolean gv2$passiveCopperActuator(BlockPos pos, Operation<Boolean> original) {
        if ((Object)this instanceof ServerLevel level && CopperNetworks.passiveActuator(level, pos)) {
            CopperNetworks.beginVanillaSignal();
            try { return original.call(pos); }
            finally { CopperNetworks.endVanillaSignal(); }
        }
        return original.call(pos);
    }
    @Inject(method = {"getSignal", "getDirectSignal"}, at = @At("HEAD"), cancellable = true)
    private void gv2$signal(BlockPos pos, Direction direction, CallbackInfoReturnable<Integer> result) {
        if ((Object)this instanceof ServerLevel level) {
            int signal = PistonChunkGuard.isLoaded(level, pos) ? CopperNetworks.signal(level,pos,direction) : 0;
            if (signal >= 0) result.setReturnValue(signal);
        }
    }
    @Inject(method = "getControlInputSignal", at = @At("HEAD"), cancellable = true)
    private void gv2$controlSignal(BlockPos pos, Direction direction, boolean requireDiode, CallbackInfoReturnable<Integer> result) {
        if ((Object)this instanceof ServerLevel level) {
            int signal = PistonChunkGuard.isLoaded(level, pos) ? CopperNetworks.signal(level,pos,direction) : 0;
            if (signal >= 0) result.setReturnValue(signal);
        }
    }
}
