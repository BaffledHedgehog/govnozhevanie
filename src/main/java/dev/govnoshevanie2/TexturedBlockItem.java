package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.PolymerBlockItem;
import eu.pb4.polymer.core.api.block.PolymerBlockUtils;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/** Predict the allocated cube state; the server supplies the correct custom-block sound. */
public final class TexturedBlockItem extends PolymerBlockItem {
    private final BlockItemStateProperties prediction;
    public TexturedBlockItem(Block block, Item.Properties properties) {
        super(block, properties, PolymerBlockUtils.getPolymerBlockState(block.defaultBlockState(), null).getBlock().asItem(), true);
        var state = PolymerBlockUtils.getPolymerBlockState(block.defaultBlockState(), null);
        var value = BlockItemStateProperties.EMPTY;
        for (var property : state.getProperties()) value = value.with(property, state);
        prediction = value;
    }

    @Override public void modifyBasePolymerItemStack(ItemStack out, ItemStack source, PacketContext context,
                                                     HolderLookup.Provider lookup) {
        out.set(DataComponents.BLOCK_STATE, prediction);
        out.set(DataComponents.TOOLTIP_DISPLAY, out.getOrDefault(DataComponents.TOOLTIP_DISPLAY,
                TooltipDisplay.DEFAULT).withHidden(DataComponents.BLOCK_STATE, true));
    }

    @Override public boolean isIgnoringBlockInteractionPlaySoundExceptedEntity(BlockState state,
            ServerPlayer player, InteractionHand hand, ItemStack stack, ServerLevel level, BlockHitResult hit) {
        // The predicted carrier's wood event is silenced by Polymer Sound Patcher;
        // include the placer in the server's actual block-sound packet.
        return true;
    }
}
