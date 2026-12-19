package dev.govnoshevanie2.barrelrefreshprobe.mixin;

import dev.govnoshevanie2.LinkedBarrelRefreshProbe;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunk.class)
abstract class LinkedBarrelRefreshPublication {
    @Inject(method="getBlockEntity(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/chunk/LevelChunk$EntityCreationType;)Lnet/minecraft/world/level/block/entity/BlockEntity;",at=@At("HEAD"))
    private void publish(BlockPos pos,LevelChunk.EntityCreationType type,CallbackInfoReturnable<BlockEntity> cir) {
        LinkedBarrelRefreshProbe.lookup(pos);
    }
}
