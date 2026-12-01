package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.PolymerItem;
import eu.pb4.polymer.core.api.utils.PolymerSyncedObject;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.ItemLore;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.BiConsumer;

/** Add translated hints without replacing native item identity or interaction behavior. */
final class VanillaItemHints {
    private VanillaItemHints() {}
    static void register(Item item, String... keys) { register(item, ignored -> {}, keys); }
    static void register(Item item, Consumer<ItemStack> prepare, String... keys) {
        register(item, (client, original) -> prepare.accept(client), keys);
    }
    static void register(Item item, BiConsumer<ItemStack, ItemStack> prepare, String... keys) {
        List<Component> hints = Arrays.stream(keys).map(Content::description).map(c -> (Component)c).toList();
        PolymerSyncedObject.setPlainSyncedObject(BuiltInRegistries.ITEM, item, new PolymerItem() {
            @Override public Item getPolymerItem(ItemStack stack, PacketContext context) { return item; }
            @Override public void modifyBasePolymerItemStack(ItemStack client, ItemStack original,
                    PacketContext context, HolderLookup.Provider registries) {
                prepare.accept(client, original);
                var originalLore = client.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines();
                if (originalLore.containsAll(hints)) return;
                var lines = new ArrayList<>(originalLore);
                for (var hint : hints) if (!lines.contains(hint)) lines.add(hint);
                client.set(DataComponents.LORE, new ItemLore(lines));
            }
        });
    }
}
