package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.CartographerBags;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class CartographerBagSwingMixin {
    @Shadow public ServerPlayer player;
    @Inject(method = "handlePunch", at = @At("TAIL"))
    private void gv2$previewMapGrid(ServerboundPunchPacket packet, CallbackInfo ci) {
        CartographerBags.swing(player, InteractionHand.MAIN_HAND);
    }
}
