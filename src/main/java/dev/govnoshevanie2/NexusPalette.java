package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import java.util.List;
import java.util.ArrayList;
import java.util.SplittableRandom;

/** The running 26.3 registry supplies the vanilla palette; mod terrain uses an explicit small whitelist. */
final class NexusPalette {
    private NexusPalette() {}
    static List<BlockState> solids() {
        var states=new ArrayList<BlockState>();
        for(var block:BuiltInRegistries.BLOCK) {
            if(!BuiltInRegistries.BLOCK.getKey(block).getNamespace().equals("minecraft"))continue;
            var state=block.defaultBlockState();
            if(state.hasBlockEntity() || state.isAir() || !state.getFluidState().isEmpty()
                    || state.isSignalSource() || block instanceof net.minecraft.world.level.block.TntBlock
                    || block instanceof net.minecraft.world.level.block.FallingBlock
                    || state.isRandomlyTicking() || state.getDestroySpeed(EmptyBlockGetter.INSTANCE,BlockPos.ZERO)<0)continue;
            if(state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE,BlockPos.ZERO))states.add(state);
        }
        states.add(Content.STEEL_BLOCK.defaultBlockState());
        states.add(Content.ORE.defaultBlockState());
        states.add(Content.UNREACHABLE_SHALE.defaultBlockState());
        states.add(Content.DAY_SKY_BLOCK.defaultBlockState());
        states.add(Content.NIGHT_SKY_BLOCK.defaultBlockState());
        states.add(Content.END_SKY_BLOCK.defaultBlockState());
        states.add(Content.SKY_BLOCK.defaultBlockState());
        return List.copyOf(states);
    }
    static BlockState choose(List<BlockState> palette,SplittableRandom r) { return palette.get(r.nextInt(palette.size())); }
}
