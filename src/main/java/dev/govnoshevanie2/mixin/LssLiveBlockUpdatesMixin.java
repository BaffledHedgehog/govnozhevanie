package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.LssLiveUpdates;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** One stamp on the chunk itself: no global chunk history, scan, capture, or work queue. */
@Mixin(LevelChunk.class)
abstract class LssLiveBlockUpdatesMixin {
    @Unique private static final boolean gv2$lssPresent=FabricLoader.getInstance().isModLoaded("lss");
    @Unique private long gv2$lssDirtyTick=Long.MIN_VALUE;

    @Inject(method="setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Lnet/minecraft/world/level/block/state/BlockState;",at=@At("RETURN"))
    private void gv2$changed(BlockPos pos,BlockState state,int flags,CallbackInfoReturnable<BlockState> ci){
        if(!gv2$lssPresent||ci.getReturnValue()==null||ci.getReturnValue()==state)return;
        var chunk=(LevelChunk)(Object)this;
        if(!(chunk.getLevel() instanceof ServerLevel level)||!level.getServer().isSameThread())return;
        long tick=level.getServer().getTickCount();
        if(gv2$lssDirtyTick!=tick&&LssLiveUpdates.changed(level,chunk))gv2$lssDirtyTick=tick;
    }
}
