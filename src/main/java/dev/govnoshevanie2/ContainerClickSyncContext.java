package dev.govnoshevanie2;

import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.server.level.ServerPlayer;

/** Carries the accepted click across the menu's synchronous remote-state publication. */
public interface ContainerClickSyncContext {
    void govnoshevanie2$publishClick(ServerPlayer player, ServerboundContainerClickPacket packet, Runnable broadcast);
}
