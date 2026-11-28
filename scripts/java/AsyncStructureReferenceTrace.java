package dev.govnoshevanie2.asyncprobe.mixin;

import dev.govnoshevanie2.async.AsyncStructureReferenceState;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Isolated probe instrumentation for the server-thread structure reference handoff. */
@Mixin(StructureStart.class)
public abstract class AsyncStructureReferenceTrace {
    @Inject(method = "addReference", at = @At("HEAD"))
    private void gv2probe$recordReferenceThread(CallbackInfo ci) {
        AsyncStructureReferenceState.observe((StructureStart) (Object) this, false);
    }

    @Inject(method = "addReference", at = @At("RETURN"))
    private void gv2probe$recordReferenceCompletion(CallbackInfo ci) {
        AsyncStructureReferenceState.observe((StructureStart) (Object) this, true);
    }
}
