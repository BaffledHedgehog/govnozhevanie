package dev.govnoshevanie2.zerotickmixins;

import dev.govnoshevanie2.ZeroTickPistonClientProbe;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class ZeroTickPistonClientMixin {
    @Inject(method="handleBlockEvent",at=@At("HEAD"))
    private void event(ClientboundBlockEventPacket packet,CallbackInfo info){ZeroTickPistonClientProbe.event(packet);}
    @Inject(method="handleBlockEntityData",at=@At("RETURN"))
    private void tag(ClientboundBlockEntityDataPacket packet,CallbackInfo info){ZeroTickPistonClientProbe.tag(packet);}
}
