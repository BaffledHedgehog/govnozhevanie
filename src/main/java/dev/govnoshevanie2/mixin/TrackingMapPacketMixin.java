package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.TrackingMapArrows;
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.network.protocol.Packet;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MapItemSavedData.class)
abstract class TrackingMapPacketMixin {
    @Inject(method = "getUpdatePacket(Lnet/minecraft/world/level/saveddata/maps/MapId;Lnet/minecraft/world/entity/player/Player;)Lnet/minecraft/network/protocol/Packet;",
            at = @At("RETURN"), cancellable = true)
    private void gv2$addViewerTrackingArrows(MapId id, Player player, CallbackInfoReturnable<Packet<?>> cir) {
        if (!(player instanceof ServerPlayer viewer)
                || !(cir.getReturnValue() instanceof ClientboundMapItemDataPacket packet)) return;
        cir.setReturnValue(TrackingMapArrows.decoratePacket(viewer, (MapItemSavedData) (Object) this, packet));
    }
}
