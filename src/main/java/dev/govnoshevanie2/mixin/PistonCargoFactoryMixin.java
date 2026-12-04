package dev.govnoshevanie2.mixin;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import dev.govnoshevanie2.PistonBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
@Mixin(value=LevelChunk.class,priority=1100)
abstract class PistonCargoFactoryMixin {
    @Shadow @Final private Level level;
    @WrapOperation(method={"setBlockState","createBlockEntity"},at=@At(value="INVOKE",target="Lnet/minecraft/world/level/block/EntityBlock;newBlockEntity(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/level/block/entity/BlockEntity;"))
    private BlockEntity gv2$restoreBeforeRegistration(EntityBlock block,BlockPos pos,BlockState state,Operation<BlockEntity> original){
        return PistonBlockEntities.create(level,pos,state,()->original.call(block,pos,state));
    }
    // Carpet's optional atomic-placement path has its own factory call. Use the
    // same ownership handoff when that rule is enabled, without a Carpet dependency.
    @WrapOperation(method="setBlockStateWithBlockEntity",remap=false,require=0,at=@At(value="INVOKE",target="Lnet/minecraft/world/level/block/EntityBlock;newBlockEntity(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/level/block/entity/BlockEntity;"))
    private BlockEntity gv2$carpetRestore(EntityBlock block,BlockPos pos,BlockState state,Operation<BlockEntity> original){
        return PistonBlockEntities.create(level,pos,state,()->original.call(block,pos,state));
    }
    @WrapOperation(method="setBlockState",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/block/entity/BlockEntity;preRemoveSideEffects(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V"))
    private void gv2$doNotBreakArrivingEntity(BlockEntity entity,BlockPos pos,BlockState oldState,Operation<Void> original){
        if(!PistonBlockEntities.arriving(entity,pos))original.call(entity,pos,oldState);
    }
}
