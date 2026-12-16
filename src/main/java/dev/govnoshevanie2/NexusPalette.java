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
    /** Broad feature-only palette. Shape, gravity, light, fluid and material are independent choices. */
    static List<BlockState> featureMaterials() { return FeatureMaterials.STATES; }
    private static final class FeatureMaterials {
        // Class initialization safely publishes one immutable pool to concurrent chunk workers.
        private static final List<BlockState> STATES=create();
        private static List<BlockState> create(){
            var states=new ArrayList<BlockState>();
            for(var block:BuiltInRegistries.BLOCK){
                if(!BuiltInRegistries.BLOCK.getKey(block).getNamespace().equals("minecraft"))continue;
                var state=block.defaultBlockState();
                if(!state.hasBlockEntity()&&!state.isAir()
                        &&(state.getRenderShape()==net.minecraft.world.level.block.RenderShape.MODEL
                        ||!state.getFluidState().isEmpty()))states.add(state);
            }
            // Same explicit mod terrain allowance as solids(); no machines/containers.
            for(Block block:List.of(Content.STEEL_BLOCK,Content.ORE,Content.UNREACHABLE_SHALE,
                    Content.DAY_SKY_BLOCK,Content.NIGHT_SKY_BLOCK,Content.END_SKY_BLOCK,Content.SKY_BLOCK))
                states.add(block.defaultBlockState());
            return List.copyOf(states);
        }
    }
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
