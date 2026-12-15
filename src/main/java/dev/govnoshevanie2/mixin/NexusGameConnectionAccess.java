package dev.govnoshevanie2.mixin;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin(ServerGamePacketListenerImpl.class)
public interface NexusGameConnectionAccess {
    @Accessor("waitingForSwitchToConfig") boolean nexus$waitingForConfiguration();
}
