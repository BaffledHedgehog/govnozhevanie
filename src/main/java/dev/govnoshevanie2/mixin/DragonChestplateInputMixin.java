package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.DragonChestplate;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class DragonChestplateInputMixin {
    @Shadow public ServerPlayer player;

    @Inject(method = "handlePlayerInput", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/server/level/ServerPlayer;setLastClientInput(Lnet/minecraft/world/entity/player/Input;)V"))
    private void govnoshevanie2$dragonChestplateInput(ServerboundPlayerInputPacket packet, CallbackInfo ci) {
        DragonChestplate.input(this.player, packet.input().jump(), this.player.getLastClientInput().jump());
    }
}
