package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.StoryLoot;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Taking a journal onto the cursor counts even before putting it into an inventory slot. */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class StoryCursorMixin {
    @Shadow public ServerPlayer player;
    @Inject(method = "handleContainerClick", at = @At("RETURN"))
    private void gv2JournalOnCursor(ServerboundContainerClickPacket packet, CallbackInfo callback) {
        StoryLoot.inventoryItem(player, player.containerMenu.getCarried());
    }
}
