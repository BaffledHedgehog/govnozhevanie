package dev.govnoshevanie2.probe;
import dev.govnoshevanie2.NexusWorlds;
import dev.govnoshevanie2.NexusServerLevel;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.*;
import java.util.*;
@Mixin(NexusWorlds.class)
public interface NexusRuntimeProbeAccess {
    @Accessor("SERVERS") static Map<MinecraftServer,NexusWorlds> nexus$servers(){throw new AssertionError();}
    @Accessor("worlds") LinkedHashMap<Long,NexusWorlds.World> nexus$worlds();
    @Invoker("open") NexusServerLevel nexus$open(NexusWorlds.World world);
}
