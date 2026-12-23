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
    private static final Map<Item, Hints> REGISTERED = new IdentityHashMap<>();
    private static final class Hints {
        final List<BiConsumer<ItemStack, ItemStack>> prepare = new ArrayList<>();
        final List<Component> lines = new ArrayList<>();
    }
    private VanillaItemHints() {}
    static void register(Item item, String... keys) { register(item, ignored -> {}, keys); }
    static void register(Item item, Consumer<ItemStack> prepare, String... keys) {
        register(item, (client, original) -> prepare.accept(client), keys);
    }
    static void register(Item item, BiConsumer<ItemStack, ItemStack> prepare, String... keys) {
        Hints hints = REGISTERED.computeIfAbsent(item, ignored -> new Hints());
        hints.prepare.add(prepare);
        Arrays.stream(keys).map(Content::description).forEach(line -> {
            if (!hints.lines.contains(line)) hints.lines.add(line);
        });
        PolymerSyncedObject.setPlainSyncedObject(BuiltInRegistries.ITEM, item, new PolymerItem() {
            @Override public Item getPolymerItem(ItemStack stack, PacketContext context) { return item; }
            @Override public void modifyBasePolymerItemStack(ItemStack client, ItemStack original,
                    PacketContext context, HolderLookup.Provider registries) {
                hints.prepare.forEach(action -> action.accept(client, original));
                var originalLore = client.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines();
                if (originalLore.containsAll(hints.lines)) return;
                var lines = new ArrayList<>(originalLore);
                for (var hint : hints.lines) if (!lines.contains(hint)) lines.add(hint);
                client.set(DataComponents.LORE, new ItemLore(lines));
            }
        });
    }
}
