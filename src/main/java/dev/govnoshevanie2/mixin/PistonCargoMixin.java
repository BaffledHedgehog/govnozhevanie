package dev.govnoshevanie2.mixin;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.llamalad7.mixinextras.sugar.Local;
import dev.govnoshevanie2.*;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(PistonMovingBlockEntity.class)
abstract class PistonCargoMixin implements PistonCargo {
    @Unique private CompoundTag gv2$payload;
    @Override public CompoundTag gv2$cargo(){return gv2$payload;}
    @Override public void gv2$cargo(CompoundTag cargo){gv2$payload=cargo;}
    @Inject(method="loadAdditional",at=@At("TAIL"))
    private void gv2$load(ValueInput input,CallbackInfo ci){gv2$payload=input.read(PistonBlockEntities.KEY,CompoundTag.CODEC).orElse(null);}
    @Inject(method="saveAdditional",at=@At("TAIL"))
    private void gv2$save(ValueOutput output,CallbackInfo ci){if(gv2$payload!=null)output.store(PistonBlockEntities.KEY,CompoundTag.CODEC,gv2$payload);}
    @ModifyReturnValue(method="getUpdateTag",at=@At("RETURN"))
    private CompoundTag gv2$privateCargo(CompoundTag tag){tag.remove(PistonBlockEntities.KEY);return tag;}
    @WrapOperation(method="tick",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"))
    private static boolean gv2$finish(Level level,BlockPos pos,BlockState state,int flags,Operation<Boolean> original,@Local(argsOnly=true)PistonMovingBlockEntity moving){
        return PistonBlockEntities.place(moving,state,()->original.call(level,pos,state,flags));
    }
    @WrapOperation(method="finalTick",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean gv2$forceFinish(Level level,BlockPos pos,BlockState state,Operation<Boolean> original){
        return PistonBlockEntities.place((PistonMovingBlockEntity)(Object)this,state,()->original.call(level,pos,state));
    }
    @Inject(method="preRemoveSideEffects",at=@At("HEAD"),cancellable=true)
    private void gv2$breakOnce(BlockPos pos,BlockState replacement,CallbackInfo ci){if(PistonBlockEntities.removed((PistonMovingBlockEntity)(Object)this,pos,replacement))ci.cancel();}
}
