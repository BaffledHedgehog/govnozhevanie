package dev.govnoshevanie2.mixin;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin(ServerCommonPacketListenerImpl.class)
public interface NexusCommonAccess {
    @Accessor("server") MinecraftServer nexus$server();
    @Accessor("connection") net.minecraft.network.Connection nexus$connection();
}
