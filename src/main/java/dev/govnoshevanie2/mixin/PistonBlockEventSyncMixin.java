package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.PistonMotion;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
abstract class PistonBlockEventSyncMixin {
    // END_LEVEL_TICK is too late for zero-tick circuits: their next block event can
    // finalTick the previous mover before its client reconstruction has been sent.
    @Inject(method = "runBlockEvents", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/players/PlayerList;broadcast(Lnet/minecraft/world/entity/player/Player;DDDDLnet/minecraft/resources/ResourceKey;Lnet/minecraft/network/protocol/Packet;)V",
            shift = At.Shift.AFTER))
    private void gv2$repairAfterEachEvent(CallbackInfo info) {
        PistonMotion.afterBlockEvent((ServerLevel)(Object)this);
    }
}
