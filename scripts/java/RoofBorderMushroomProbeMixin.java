package dev.govnoshevanie2.roofborder.mixin;

import dev.govnoshevanie2.RoofBorderMushroomProbe;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Masks one already-loaded neighbor from production loaded-chunk probes. */
@Mixin(ServerChunkCache.class)
public abstract class RoofBorderMushroomProbeMixin {
    @Shadow @Final private ServerLevel level;

    @Inject(method="getChunkNow(II)Lnet/minecraft/world/level/chunk/LevelChunk;",at=@At("HEAD"),cancellable=true)
    private void gv2$hideNeighborFromLoadedChecks(int x,int z,CallbackInfoReturnable<LevelChunk> cir){
        if(RoofBorderMushroomProbe.MASK_ENABLED&&level==RoofBorderMushroomProbe.MASK_LEVEL
                &&x==RoofBorderMushroomProbe.MASK_X&&z==RoofBorderMushroomProbe.MASK_Z){
            RoofBorderMushroomProbe.HIDDEN_GET_NOW.incrementAndGet();cir.setReturnValue(null);
        }
    }

    @Inject(method="getChunk(IILnet/minecraft/world/level/chunk/status/ChunkStatus;Z)Lnet/minecraft/world/level/chunk/ChunkAccess;",at=@At("HEAD"),cancellable=true)
    private void gv2$countNeighborChunkRequests(int x,int z,ChunkStatus status,boolean create,CallbackInfoReturnable<ChunkAccess> cir){
        if(RoofBorderMushroomProbe.MASK_ENABLED&&level==RoofBorderMushroomProbe.MASK_LEVEL
                &&x==RoofBorderMushroomProbe.MASK_X&&z==RoofBorderMushroomProbe.MASK_Z){
            RoofBorderMushroomProbe.recordHiddenGetChunk(create);
            if(!create)cir.setReturnValue(null);
        }
    }
}
