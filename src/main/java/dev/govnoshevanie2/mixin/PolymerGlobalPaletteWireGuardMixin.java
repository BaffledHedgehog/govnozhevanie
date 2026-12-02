package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.PolymerBlockStateWireMapper;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.GlobalPalette;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.util.BitStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Last wire-boundary check for vanilla-only clients receiving global block-state palettes. */
@Mixin(targets = "net.minecraft.world.level.chunk.PalettedContainer$Data", priority = 1200)
abstract class PolymerGlobalPaletteWireGuardMixin<T> {
    @Shadow public abstract Palette<T> palette();
    @Shadow public abstract BitStorage storage();

    @ModifyArg(
            method = "write",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/network/FriendlyByteBuf;writeFixedSizeLongArray([J)Lnet/minecraft/network/FriendlyByteBuf;"),
            index = 0
    )
    private long[] govnoshevanie2$repairClientUnsafeGlobalStates(long[] wireWords) {
        Palette<T> currentPalette = palette();
        if (!(currentPalette instanceof GlobalPalette<?>)) return wireWords;
        if (!(currentPalette.valueFor(0) instanceof BlockState)) return wireWords;

        BitStorage currentStorage = storage();
        if (currentStorage.getBits() != 16 || currentStorage.getSize() > 4096
                || wireWords.length != (currentStorage.getSize() + 3) / 4) {
            return wireWords;
        }

        PacketContext context = PacketContext.get();
        long[] repaired = null;
        int size = currentStorage.getSize();
        for (int index = 0; index < size; index++) {
            int wordIndex = index >>> 2;
            int shift = (index & 3) << 4;
            int serverId = (int) (wireWords[wordIndex] >>> shift) & 0xFFFF;
            int clientId = PolymerBlockStateWireMapper.toVanillaId(serverId, context,
                    PolymerBlockStateWireMapper.Source.NATIVE_PALETTE);
            if (clientId == serverId) continue;
            if (repaired == null) repaired = wireWords.clone();
            long mask = 0xFFFFL << shift;
            repaired[wordIndex] = (repaired[wordIndex] & ~mask) | ((long) clientId << shift);
        }

        return repaired == null ? wireWords : repaired;
    }
}
