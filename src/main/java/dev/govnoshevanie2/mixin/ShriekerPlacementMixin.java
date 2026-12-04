package dev.govnoshevanie2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Old silk-touch drops must not restore natural shrieker summoning through item components. */
@Mixin(BlockItem.class)
abstract class ShriekerPlacementMixin {
    @ModifyExpressionValue(method = "updateBlockStateFromTag", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/item/component/BlockItemStateProperties;apply(Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private static BlockState govnoshevanie2$placedShriekerIsArtificial(BlockState state) {
        return state.is(Blocks.SCULK_SHRIEKER) ? state.setValue(BlockStateProperties.CAN_SUMMON, false) : state;
    }
}
