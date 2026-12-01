package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.PolymerItem;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.maps.MapId;
import java.util.Objects;

/** Native in-hand map rendering/updating, with the bag's storage never sent to the client. */
public final class CartographerBagItem extends MapItem implements PolymerItem {
    public CartographerBagItem(Properties properties) { super(properties.stacksTo(1)); }
    @Override public boolean canFitInsideContainerItems() { return false; }
    @Override public Item getPolymerItem(ItemStack stack, PacketContext context) { return stack.has(DataComponents.MAP_ID) ? Items.FILLED_MAP : Items.PAPER; }
    @Override public Identifier getPolymerItemModel(ItemStack stack, PacketContext context, HolderLookup.Provider lookup) {
        return stack.has(DataComponents.MAP_ID) ? Identifier.withDefaultNamespace("filled_map") : Govnoshevanie2.id("cartographer_bag");
    }
    @Override public InteractionResult use(Level level, Player player, InteractionHand hand) { return CartographerBags.use(player, hand); }
    @Override public InteractionResult useOn(UseOnContext context) { return context.getPlayer() == null ? InteractionResult.PASS : CartographerBags.use(context.getPlayer(), context.getHand()); }
    @Override public void inventoryTick(ItemStack stack, ServerLevel level, Entity entity, EquipmentSlot slot) {
        MapId selected = null;
        if (entity instanceof ServerPlayer player) {
            var data = CartographerBags.carriedStorage(player, stack);
            if (slot != null && slot.getType() == EquipmentSlot.Type.HAND
                    && !(player.containerMenu instanceof CartographerBagMenu)) {
                var entry = data.at(player, CartographerBags.scale(stack));
                if (entry != null) selected = entry.stack().get(DataComponents.MAP_ID);
            }
        }
        if (!Objects.equals(selected, stack.get(DataComponents.MAP_ID))) {
            if (selected == null) stack.remove(DataComponents.MAP_ID); else stack.set(DataComponents.MAP_ID, selected);
        }
        // Keep native held-map tracking; shared background scheduling handles terrain drawing.
        super.inventoryTick(stack, level, entity, null);
    }
}
