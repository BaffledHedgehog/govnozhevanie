package dev.govnoshevanie2.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Native Minecraft validates gliders in every equipment slot; Grim assumes a chest elytra. */
@Pseudo
@Mixin(targets = "ac.grim.grimac.events.packets.PacketEntityAction", remap = false)
abstract class GrimGlidingPacketMixin {
    @Inject(method = "onPacketReceive(Lcom/github/retrooper/packetevents/event/PacketReceiveEvent;)V",
            at = @At(value = "FIELD", target = "Lac/grim/grimac/events/packets/PacketEntityAction;SERVER_SUPPORTS_GLIDING:Z"),
            cancellable = true, remap = false)
    private void govnoshevanie2$allowNativeGliderValidation(@Coerce Object event, CallbackInfo ci) {
        ci.cancel();
    }
}
