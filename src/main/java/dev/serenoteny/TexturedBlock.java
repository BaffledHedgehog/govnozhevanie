package dev.serenoteny;

import eu.pb4.polymer.blocks.api.*;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import java.util.Objects;

/** One client blockstate per model; no block entity, display entity or tick callback. */
public final class TexturedBlock extends Block implements PolymerTexturedBlock {
    private final BlockState clientState;
    public TexturedBlock(Properties properties, String model) {
        super(properties);
        clientState = Objects.requireNonNull(PolymerBlockResourceUtils.requestBlock(BlockModelType.FULL_BLOCK,
                PolymerBlockModel.of(Serenoteny.id("block/" + model))), "Polymer FULL_BLOCK palette exhausted");
    }
    @Override public BlockState getPolymerBlockState(BlockState state, PacketContext context) { return clientState; }
}
