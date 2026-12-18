package dev.govnoshevanie2.mixin;

import dev.vox.lss.common.processing.AbstractPlayerRequestState;
import dev.vox.lss.common.processing.LoadedColumnData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Invoker;

@Pseudo
@Mixin(targets = "dev.vox.lss.common.processing.OffThreadProcessor", remap = false)
public interface LssProcessorAccess {
    @Invoker("currentLoadedProbe")
    boolean gv2$currentLoadedProbe(LoadedColumnData data, String dimension, long position,
                                  AbstractPlayerRequestState<?> state);
}
