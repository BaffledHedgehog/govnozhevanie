package dev.govnoshevanie2.mixin;
import dev.govnoshevanie2.ArmorConfigurator;
import dev.govnoshevanie2.SurveillanceCameras;
import net.minecraft.network.protocol.common.ServerboundCustomClickActionPacket;
import net.minecraft.server.network.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(ServerCommonPacketListenerImpl.class)
abstract class ArmorConfiguratorClickMixin {
    @Inject(method="handleCustomClickAction",at=@At("HEAD"),cancellable=true)
    private void gv2$configure(ServerboundCustomClickActionPacket packet,CallbackInfo ci){
        if(packet.id().equals(ArmorConfigurator.ACTION) && (Object)this instanceof ServerGamePacketListenerImpl listener){
            listener.player.level().getServer().execute(()->ArmorConfigurator.handle(listener.player,packet.payload()));ci.cancel();
        }else if(packet.id().equals(SurveillanceCameras.ACTION) && (Object)this instanceof ServerGamePacketListenerImpl listener){
            listener.player.level().getServer().execute(()->SurveillanceCameras.handle(listener.player,packet.payload()));ci.cancel();
        }
    }
}
