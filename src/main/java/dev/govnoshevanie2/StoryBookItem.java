package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.PolymerItem;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.WrittenBookItem;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.server.level.ServerPlayer;

/** One native written-book implementation for all translated story journals. */
public final class StoryBookItem extends WrittenBookItem implements PolymerItem {
    private final String journal;
    public StoryBookItem(String journal, Properties properties) { super(properties); this.journal = journal; }
    @Override public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer serverPlayer
                && StoryBooks.refresh(player.getItemInHand(hand), journal)) {
            // Sync the native book component before vanilla opens the reading screen.
            serverPlayer.containerMenu.broadcastChanges();
        }
        return super.use(level, player, hand);
    }
    @Override public Item getPolymerItem(ItemStack stack, PacketContext context) { return Items.WRITTEN_BOOK; }
    @Override public Identifier getPolymerItemModel(ItemStack stack, PacketContext context, HolderLookup.Provider lookup) {
        return Identifier.withDefaultNamespace("written_book");
    }
}
