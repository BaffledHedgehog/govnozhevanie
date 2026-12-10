package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.ElectricLamps;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData;
import net.minecraft.world.level.BlockAndLightGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.BitSet;

public final class ElectricLampLightMixin {
    private ElectricLampLightMixin() {}
    @Mixin(ClientboundLightUpdatePacketData.class)
    static abstract class Packets {
        @Inject(method = "<init>(Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/world/level/lighting/LevelLightEngine;Ljava/util/BitSet;Ljava/util/BitSet;)V", at = @At("RETURN"))
        private void gv2$lampLight(ChunkPos pos, LevelLightEngine engine, BitSet sky, BitSet block, CallbackInfo info) {
            ElectricLamps.mergePacket(engine, pos, block, (ClientboundLightUpdatePacketData)(Object)this);
        }
    }
    @Mixin(LevelLightEngine.class)
    static abstract class RawBrightness {
        @Inject(method = "getRawBrightness", at = @At("RETURN"), cancellable = true)
        private void gv2$lampRaw(BlockPos pos, int darkness, CallbackInfoReturnable<Integer> result) {
            result.setReturnValue(Math.max(result.getReturnValue(), ElectricLamps.light((LevelLightEngine)(Object)this, pos)));
        }
    }
    @Mixin(BlockAndLightGetter.class)
    interface Brightness {
        @Inject(method = "getBrightness", at = @At("RETURN"), cancellable = true)
        private void gv2$lampBlockLight(LightLayer layer, BlockPos pos, CallbackInfoReturnable<Integer> result) {
            if (layer == LightLayer.BLOCK)
                result.setReturnValue(Math.max(result.getReturnValue(), ElectricLamps.light(((BlockAndLightGetter)this).getLightEngine(), pos)));
        }
    }
}
