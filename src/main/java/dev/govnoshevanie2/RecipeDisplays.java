package dev.govnoshevanie2;

import eu.pb4.polymer.common.api.PolymerCommonUtils;
import eu.pb4.polymer.core.api.item.PolymerItem;
import eu.pb4.polymer.core.api.item.PolymerItemUtils;
import eu.pb4.polymer.core.api.utils.PolymerSyncedObject;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.crafting.display.SlotDisplay;

import java.util.ArrayList;
import java.util.List;

/** Sends Polymer recipe ingredients as explicit client stacks instead of broad fallback tags. */
public final class RecipeDisplays {
    private RecipeDisplays() {}

    public static StreamCodec<RegistryFriendlyByteBuf, SlotDisplay> wrap(
            StreamCodec<RegistryFriendlyByteBuf, SlotDisplay> delegate) {
        return new StreamCodec<>() {
            @Override public SlotDisplay decode(RegistryFriendlyByteBuf buffer) {
                return delegate.decode(buffer);
            }

            @Override public void encode(RegistryFriendlyByteBuf buffer, SlotDisplay display) {
                if (PolymerCommonUtils.isServerNetworkingThread()) {
                    display = forClient(display, PacketContext.get(), buffer);
                }
                delegate.encode(buffer, display);
            }
        };
    }

    private static SlotDisplay forClient(SlotDisplay display, PacketContext context,
                                        RegistryFriendlyByteBuf buffer) {
        if (display instanceof SlotDisplay.ItemSlotDisplay item) {
            Item value = item.item().value();
            return isCustom(value, context)
                    ? asClientStack(new ItemStack(value), context, buffer)
                    : display;
        }
        if (display instanceof SlotDisplay.ItemStackSlotDisplay item) {
            ItemStack source = item.stack().create();
            return isCustom(source.getItem(), context)
                    ? asClientStack(source, context, buffer)
                    : display;
        }
        if (display instanceof SlotDisplay.TagSlotDisplay tag) {
            var vanilla = new ArrayList<Holder<Item>>();
            var converted = new ArrayList<SlotDisplay>();
            for (Holder<Item> holder : tag.tag()) {
                Item item = holder.value();
                if (isCustom(item, context)) {
                    converted.add(asClientStack(new ItemStack(item), context, buffer));
                } else {
                    vanilla.add(holder);
                }
            }
            if (converted.isEmpty()) return display;
            if (!vanilla.isEmpty()) converted.addFirst(new SlotDisplay.TagSlotDisplay(HolderSet.direct(vanilla)));
            return converted.size() == 1 ? converted.getFirst() : new SlotDisplay.Composite(converted);
        }
        if (display instanceof SlotDisplay.Composite composite) {
            var changed = false;
            var children = new ArrayList<SlotDisplay>(composite.contents().size());
            for (SlotDisplay child : composite.contents()) {
                SlotDisplay replacement = forClient(child, context, buffer);
                changed |= replacement != child;
                children.add(replacement);
            }
            if (!changed) return display;
            var unique = new java.util.LinkedHashSet<>(children);
            return unique.size() == 1 ? unique.iterator().next() : new SlotDisplay.Composite(List.copyOf(unique));
        }
        return display;
    }

    private static boolean isCustom(Item item, PacketContext context) {
        return !PolymerSyncedObject.canSyncRawToClient(BuiltInRegistries.ITEM, item, context)
                && PolymerSyncedObject.getSyncedObject(BuiltInRegistries.ITEM, item) instanceof PolymerItem;
    }

    private static SlotDisplay asClientStack(ItemStack stack, PacketContext context,
                                             RegistryFriendlyByteBuf buffer) {
        ItemStack client = PolymerItemUtils.getPolymerItemStack(stack, context, buffer.registryAccess());
        return new SlotDisplay.ItemStackSlotDisplay(ItemStackTemplate.fromNonEmptyStack(client));
    }
}
