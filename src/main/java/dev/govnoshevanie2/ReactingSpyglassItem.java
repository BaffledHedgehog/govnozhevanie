package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.PolymerItem;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpyglassItem;
import net.minecraft.world.level.Level;

/** Retain vanilla zoom, use animation, sounds and duration; Polymer supplies the custom model. */
public final class ReactingSpyglassItem extends SpyglassItem implements PolymerItem {
    public ReactingSpyglassItem(Item.Properties properties) { super(properties); }

    @Override public Item getPolymerItem(ItemStack stack, PacketContext context) { return Items.SPYGLASS; }

    @Override public Identifier getPolymerItemModel(ItemStack stack, PacketContext context, HolderLookup.Provider lookup) {
        return Govnoshevanie2.id("reacting_spyglass");
    }

    @Override public InteractionResult use(Level level, Player player, InteractionHand hand) {
        // SpyglassItem.use plays its open event directly. Use its vanilla start-use
        // helper here to substitute the sound without playing both open events.
        player.playSound(Content.SCOPE_OPEN, 1, 1);
        player.awardStat(net.minecraft.stats.Stats.ITEM_USED.get(this));
        var result = net.minecraft.world.item.ItemUtils.startUsingInstantly(level, player, hand);
        if (player instanceof ServerPlayer serverPlayer && player.isUsingItem()) TelescopeVision.start(serverPlayer);
        return result;
    }

    @Override public boolean releaseUsing(ItemStack stack, Level level, LivingEntity entity, int remaining) {
        if (entity instanceof ServerPlayer player) TelescopeVision.stop(player, true);
        return super.releaseUsing(stack, level, entity, remaining);
    }

    @Override public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (entity instanceof ServerPlayer player) TelescopeVision.stop(player, true);
        return super.finishUsingItem(stack, level, entity);
    }
}
