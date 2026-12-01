package dev.govnoshevanie2.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** PacketEvents' internal global block palette must hold 26.3's 16-bit state IDs. */
@Pseudo
@Mixin(targets = "com.github.retrooper.packetevents.protocol.world.chunk.palette.GlobalPalette", remap = false)
abstract class GrimGlobalPaletteMixin {
    @ModifyConstant(method = "getBits", constant = @Constant(intValue = 15), remap = false)
    private int gv2$allow26_3BlockStates(int bits) {
        return 16;
    }
}
