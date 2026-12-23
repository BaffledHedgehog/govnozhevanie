package dev.govnoshevanie2.probe;
import dev.govnoshevanie2.NexusWorlds;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
@Mixin(NexusWorlds.class)
public interface NexusTargetedRegistryAccess {
    @Invoker("travel") void nexus$travel(ServerPlayer player,NexusWorlds.World world);
}
