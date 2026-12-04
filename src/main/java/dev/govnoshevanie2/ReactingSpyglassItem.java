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

/** Native use animation; recipient-only abilities adjust the camera FOV. */
public final class ReactingSpyglassItem extends SpyglassItem implements PolymerItem {
    public ReactingSpyglassItem(Item.Properties properties) {
        super(properties.component(net.minecraft.core.component.DataComponents.CONSUMABLE,
                net.minecraft.world.item.component.Consumable.builder().consumeSeconds(3600)
                        .animation(net.minecraft.world.item.ItemUseAnimation.SPYGLASS)
                        .sound(net.minecraft.core.Holder.direct(net.minecraft.sounds.SoundEvents.EMPTY))
                        .hasConsumeParticles(false).build()));
    }

    @Override public Item getPolymerItem(ItemStack stack, PacketContext context) { return Items.AMETHYST_SHARD; }

    @Override public void modifyBasePolymerItemStack(ItemStack out, ItemStack source, PacketContext context,
                                                       HolderLookup.Provider lookup) {
        var consumable = source.get(net.minecraft.core.component.DataComponents.CONSUMABLE);
        if (consumable != null) out.set(net.minecraft.core.component.DataComponents.CONSUMABLE, consumable);
    }

    @Override public int getUseDuration(ItemStack stack, LivingEntity entity) { return 72_000; }

    @Override public Identifier getPolymerItemModel(ItemStack stack, PacketContext context, HolderLookup.Provider lookup) {
        return Govnoshevanie2.id("reacting_spyglass");
    }

    @Override public InteractionResult use(Level level, Player player, InteractionHand hand) {
        // SpyglassItem.use plays its open event directly. Use its vanilla start-use
        // helper here to substitute the sound without playing both open events.
        player.awardStat(net.minecraft.stats.Stats.ITEM_USED.get(this));
        var result = net.minecraft.world.item.ItemUtils.startUsingInstantly(level, player, hand);
        if (player instanceof ServerPlayer serverPlayer && player.isUsingItem()) {
            SoundVibrations.entity(player,Content.SCOPE_OPEN);
            serverPlayer.connection.send(new net.minecraft.network.protocol.game.ClientboundSoundPacket(
                    net.minecraft.core.Holder.direct(Content.SCOPE_OPEN), net.minecraft.sounds.SoundSource.PLAYERS,
                    player.getX(), player.getY(), player.getZ(), 1, 1, level.getRandom().nextLong()));
            TelescopeVision.start(serverPlayer);
        }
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
