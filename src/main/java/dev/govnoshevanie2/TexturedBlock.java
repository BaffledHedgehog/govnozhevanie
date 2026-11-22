package dev.govnoshevanie2;

import eu.pb4.polymer.blocks.api.*;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import java.util.Objects;

/** One client state per model; optional vanilla random ticks, no entities or global ticker. */
public final class TexturedBlock extends Block implements PolymerTexturedBlock {
    private final BlockState clientState;
    private final TagKey<Block> movementHosts;
    public TexturedBlock(Properties properties, String model) {
        this(properties, model, null);
    }
    public TexturedBlock(Properties properties, String model, TagKey<Block> movementHosts) {
        super(properties);
        this.movementHosts = movementHosts;
        clientState = Objects.requireNonNull(PolymerBlockResourceUtils.requestBlock(BlockModelType.FULL_BLOCK,
                PolymerBlockModel.of(Govnoshevanie2.id("block/" + model))), "Polymer FULL_BLOCK palette exhausted");
    }
    @Override public BlockState getPolymerBlockState(BlockState state, PacketContext context) { return clientState; }
    @Override protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (movementHosts != null) OreMovement.randomTick(state, level, pos, random, movementHosts);
    }
}
