package dev.govnoshevanie2.probe.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(DispenserBlock.class)
public interface OrbRecycleDispenserAccess {
    @Invoker("dispenseFrom") void gv2$dispenseFrom(ServerLevel level, BlockState state, BlockPos pos);
}
