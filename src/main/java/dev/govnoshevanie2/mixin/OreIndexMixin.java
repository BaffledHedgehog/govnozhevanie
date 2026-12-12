package dev.govnoshevanie2.mixin;

import dev.govnoshevanie2.OreIndex;
import dev.govnoshevanie2.DrillProductionData;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunk.class)
abstract class OreIndexMixin {
    @Inject(method = "setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At("RETURN"))
    private void govnoshevanie2$updateOreIndex(BlockPos pos, BlockState state, int flags,
                                                CallbackInfoReturnable<BlockState> cir) {
        dev.govnoshevanie2.FactoryStructure.changed((LevelChunk)(Object)this, pos, cir.getReturnValue(), state);
        OreIndex.changed((LevelChunk) (Object) this, pos, cir.getReturnValue(), state);
        DrillProductionData.changed((LevelChunk)(Object)this, pos, cir.getReturnValue(), state);
        dev.govnoshevanie2.MiningDamage.changed((LevelChunk)(Object)this, pos, cir.getReturnValue(), state);
        dev.govnoshevanie2.CopperNetworks.changed((LevelChunk)(Object)this, pos, cir.getReturnValue(), state);
        dev.govnoshevanie2.WirelessRedstone.changed((LevelChunk)(Object)this, pos, cir.getReturnValue(), state);
        dev.govnoshevanie2.RailwayCharging.changed((LevelChunk)(Object)this, pos, cir.getReturnValue(), state);
        dev.govnoshevanie2.ElectricLamps.changed((LevelChunk)(Object)this, pos, cir.getReturnValue(), state);
    }
}
