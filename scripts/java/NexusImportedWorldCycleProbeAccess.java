package dev.govnoshevanie2.probe;

import dev.govnoshevanie2.NexusWorlds;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(NexusWorlds.class)
public interface NexusImportedWorldCycleProbeAccess {
    @Invoker("unloadIdle") void nexus$unloadIdle(long now);
    @Invoker("save") void nexus$save();
}
