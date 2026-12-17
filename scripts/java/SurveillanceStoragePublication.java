package dev.govnoshevanie2.fixture;

import dev.govnoshevanie2.SurveillanceStorageProbe;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerChunkCache.class)
public abstract class SurveillanceStoragePublication {
    @Inject(method="getChunkNow",at=@At("HEAD"))
    private void gv2$publishDuringLookup(int x,int z,CallbackInfoReturnable<LevelChunk> cir) {
        SurveillanceStorageProbe.lookup();
    }
}
