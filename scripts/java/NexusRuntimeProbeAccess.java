package dev.govnoshevanie2.probe;
import dev.govnoshevanie2.NexusWorlds;
import dev.govnoshevanie2.NexusServerLevel;
import net.minecraft.server.MinecraftServer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.*;
import java.util.*;
@Mixin(NexusWorlds.class)
public interface NexusRuntimeProbeAccess {
    @Accessor("SERVERS") static Map<MinecraftServer,NexusWorlds> nexus$servers(){throw new AssertionError();}
    @Accessor("worlds") LinkedHashMap<Long,NexusWorlds.World> nexus$worlds();
    @Accessor("registryOnly") com.google.gson.JsonArray nexus$registryOnly();
    @Accessor("entrances") Map<Long,?> nexus$entrances();
    @Accessor("routes") Map<?,Long> nexus$routes();
    @Invoker("open") NexusServerLevel nexus$open(NexusWorlds.World world);
    @Invoker("reserve") NexusWorlds.World nexus$reserve(ResourceKey<Level> dimension,BlockPos center);
}
