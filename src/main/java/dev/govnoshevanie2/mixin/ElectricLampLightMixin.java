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
    @Mixin(value = ClientboundLightUpdatePacketData.class, priority = 900)
    static abstract class Packets {
        @Inject(method = "<init>(Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/world/level/lighting/LevelLightEngine;Ljava/util/BitSet;Ljava/util/BitSet;)V", at = @At("RETURN"))
        private void gv2$lampLight(ChunkPos pos, LevelLightEngine engine, BitSet sky, BitSet block, CallbackInfo info) {
            ElectricLamps.mergePacket(engine, pos, sky, block, (ClientboundLightUpdatePacketData)(Object)this);
        }
    }
    @Mixin(net.minecraft.server.network.PlayerChunkSender.class)
    static abstract class ChunkSend {
        @Inject(method = "sendChunk", at = @At("RETURN"))
        private static void gv2$refreshExtendedLight(net.minecraft.server.network.ServerGamePacketListenerImpl connection,
                net.minecraft.server.level.ServerLevel level, net.minecraft.world.level.chunk.LevelChunk chunk, CallbackInfo info) {
            ElectricLamps.chunkSent(level, chunk.getPos());
        }
    }
    @Mixin(LevelLightEngine.class)
    static abstract class RawBrightness {
        @Inject(method = "getRawBrightness", at = @At("RETURN"), cancellable = true)
        private void gv2$lampRaw(BlockPos pos, int darkness, CallbackInfoReturnable<Integer> result) {
            var engine = (LevelLightEngine)(Object)this;
            int block = ElectricLamps.composed(engine, pos, LightLayer.BLOCK, engine.getLayerListener(LightLayer.BLOCK).getLightValue(pos));
            int sky = ElectricLamps.composed(engine, pos, LightLayer.SKY, engine.getLayerListener(LightLayer.SKY).getLightValue(pos));
            result.setReturnValue(Math.max(block, Math.max(0, sky - darkness)));
        }
    }
    @Mixin(BlockAndLightGetter.class)
    interface Brightness {
        @Inject(method = "getBrightness", at = @At("RETURN"), cancellable = true)
        private void gv2$lampBlockLight(LightLayer layer, BlockPos pos, CallbackInfoReturnable<Integer> result) {
            result.setReturnValue(ElectricLamps.composed(((BlockAndLightGetter)this).getLightEngine(), pos, layer, result.getReturnValue()));
        }
    }
}
