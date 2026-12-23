package dev.govnoshevanie2.probe;

import dev.govnoshevanie2.NexusWorlds;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;
import java.util.LinkedHashMap;

@Mixin(NexusWorlds.class)
public interface NexusWorldsPersistenceAccess {
    @Invoker("save") void nexus$save();
    @Accessor("nextId") void nexus$nextId(long next);
    @Accessor("nextId") long nexus$nextId();
    @Accessor("loaded") LinkedHashMap<Long, NexusWorlds.World> nexus$loaded();
}
