package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.StackAndStairs;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class CreativeStackSyncMixin {
    @Inject(method = "handleSetCreativeModeSlot", at = @At("TAIL"))
    private void govnoshevanie2$syncCreativeStack(ServerboundSetCreativeModeSlotPacket packet, CallbackInfo ci) {
        StackAndStairs.syncCreativeStack(((ServerGamePacketListenerImpl) (Object) this).player, packet.slotNum());
    }
}
