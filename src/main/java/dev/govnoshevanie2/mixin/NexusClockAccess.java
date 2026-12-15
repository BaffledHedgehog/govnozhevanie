package dev.govnoshevanie2.mixin;

import net.minecraft.core.Holder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.clock.PackedClockStates;
import net.minecraft.world.clock.ServerClockManager;
import net.minecraft.world.clock.WorldClock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.Map;

@Mixin(ServerClockManager.class)
public interface NexusClockAccess {
    @Invoker("<init>")
    static ServerClockManager nexus$create(PackedClockStates packedStates) {
        throw new AssertionError();
    }

    @Accessor("server")
    void nexus$setServer(MinecraftServer server);

    @Accessor("server")
    MinecraftServer nexus$getServer();

    @Accessor("clocks")
    Map<Holder<WorldClock>, ServerClockManager.ServerClockInstance> nexus$getClocks();
}
