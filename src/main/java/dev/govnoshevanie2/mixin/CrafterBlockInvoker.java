package dev.govnoshevanie2.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.CrafterBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Reuses vanilla recipe, output, remainder and slot-consumption logic for conveyor automation. */
@Mixin(CrafterBlock.class)
public interface CrafterBlockInvoker {
    @Invoker("dispenseFrom")
    void govnoshevanie2$dispenseFrom(BlockState state, ServerLevel level, BlockPos pos);
}
