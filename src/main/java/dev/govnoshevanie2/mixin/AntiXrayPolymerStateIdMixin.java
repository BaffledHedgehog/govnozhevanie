package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.PolymerBlockStateWireMapper;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Keeps AntiXray's post-serialization palette rewrites vanilla-safe for Polymer blocks. */
@Pseudo
@Mixin(targets = "me.drex.antixray.common.util.controller.ChunkPacketBlockControllerAntiXray", remap = false)
abstract class AntiXrayPolymerStateIdMixin {
    @ModifyArg(
            method = "obfuscateLayer",
            at = @At(value = "INVOKE", target = "Lme/drex/antixray/common/util/BitStorageWriter;write(I)V", remap = false),
            index = 0,
            remap = false
    )
    private int govnoshevanie2$mapAntixrayReplacementState(int serverStateId) {
        return PolymerBlockStateWireMapper.toVanillaId(serverStateId, PacketContext.get(),
                PolymerBlockStateWireMapper.Source.ANTIXRAY);
    }
}
