package dev.govnoshevanie2.mixin;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.llamalad7.mixinextras.sugar.Local;
import dev.govnoshevanie2.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.piston.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.*;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import java.util.List;
@Mixin(MovingPistonBlock.class)
abstract class PistonCargoDropsMixin {
    @WrapOperation(method="getDrops",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/block/state/BlockState;getDrops(Lnet/minecraft/world/level/storage/loot/LootParams$Builder;)Ljava/util/List;"))
    private List<ItemStack> gv2$nativeLootData(BlockState state,LootParams.Builder builder,Operation<List<ItemStack>> original,@Local PistonMovingBlockEntity moving){
        var carrier=(PistonCargo)moving;var cargo=carrier.gv2$cargo();
        if(cargo==null || !(moving.getLevel() instanceof ServerLevel world))return original.call(state,builder);
        var entity=PistonBlockEntities.decode(world,moving.getBlockPos(),state,cargo);
        var drops=original.call(state,builder.withOptionalParameter(LootContextParams.BLOCK_ENTITY,entity));
        cargo.put("data",entity.saveWithFullMetadata(world.registryAccess()));return drops;
    }
}
