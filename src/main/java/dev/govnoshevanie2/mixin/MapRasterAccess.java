package dev.govnoshevanie2.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(MapItem.class)
public interface MapRasterAccess {
    @Invoker("getCorrectStateForFluidBlock")
    BlockState gv2$fluidSurface(Level level, BlockState state, BlockPos pos);
}
