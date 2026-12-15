package dev.govnoshevanie2;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;

/** Bootstrap defaults and explicit wire components for the requested item stack changes. */
public final class StackAndStairs {
    private static final int STACK_SIZE = 64;
    private static final java.util.Set<Item> STACKED = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private StackAndStairs() {}

    public static void initialize() {
        for (var entry : BuiltInRegistries.ITEM.entrySet()) {
            if (!usesStackSize64(entry.getKey()) && !(entry.getValue() instanceof StoryBookItem)
                    && !(entry.getValue() instanceof StoryMapItem)) continue;
            STACKED.add(entry.getValue());
            eu.pb4.polymer.core.api.item.PolymerItemUtils.syncDefaultComponent(entry.getValue(),
                    net.minecraft.core.component.DataComponents.MAX_STACK_SIZE);
        }
        eu.pb4.polymer.core.api.item.PolymerItemUtils.CONTEXT_ITEM_CHECK.register(
                (stack, context) -> STACKED.contains(stack.typeHolder().value()));
    }

    /** Creative clients optimistically retain their old local defaults unless the accepted slot is echoed. */
    public static void syncCreativeStack(net.minecraft.server.level.ServerPlayer player, int slot) {
        if (slot < 0 || slot >= player.inventoryMenu.slots.size()) return;
        var menuSlot = player.inventoryMenu.getSlot(slot);
        if (menuSlot.container != player.getInventory()) return;
        var stack = menuSlot.getItem();
        if (!STACKED.contains(stack.getItem()) && !EnchantmentLevels.hasHighLevels(stack)) return;
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket(
                menuSlot.getContainerSlot(), stack.copy()));
    }

    public static boolean usesStackSize64(ResourceKey<Item> key) {
        if (key == null) return false;
        var id = key.identifier();
        if (!id.getNamespace().equals("minecraft")) return id.toString().equals("govnoshevanie2:phantom_ender_pearl")
                || id.toString().equals("govnoshevanie2:obscene_ball")
                || id.toString().equals("govnoshevanie2:reacting_spyglass");
        String path = id.getPath();
        return switch (path) {
            case "ender_pearl", "snowball", "egg", "blue_egg", "brown_egg", "minecart", "chest_minecart",
                    "furnace_minecart", "tnt_minecart", "hopper_minecart", "command_block_minecart",
                    "bucket", "writable_book", "written_book", "goat_horn", "saddle", "totem_of_undying", "cake",
                    "potion", "splash_potion", "lingering_potion", "ominous_bottle",
                    "mushroom_stew", "rabbit_stew", "beetroot_soup", "suspicious_stew",
                    "enchanted_book", "hay_block", "spyglass", "beehive", "bee_nest" -> true;
            default -> path.startsWith("music_disc_") || path.endsWith("_boat") || path.endsWith("_chest_boat") || path.endsWith("_raft")
                    || path.endsWith("_bucket") || path.endsWith("_horse_armor")
                    || path.endsWith("_nautilus_armor") || path.endsWith("_harness")
                    || path.endsWith("_banner_pattern") || path.endsWith("_bed")
                    || path.endsWith("_sign") || path.endsWith("_hanging_sign")
                    || path.equals("cushion") || path.endsWith("_cushion")
                    || path.endsWith("_soup") || path.endsWith("_stew");
        };
    }

    /** Makes custom stack limits explicit in wire templates, whose vanilla client item defaults may differ. */
    public static DataComponentPatch explicitStackSize64Patch(Holder<Item> item, DataComponentPatch patch) {
        if(!overridesStackSize64(item))return patch;
        var data=patch.get(DataComponentMap.EMPTY,DataComponents.CUSTOM_DATA);
        if(data!=null&&data.copyTag().contains("gv2_nexus_artifact"))return patch;
        if (Integer.valueOf(STACK_SIZE).equals(patch.get(DataComponentMap.EMPTY, DataComponents.MAX_STACK_SIZE))) {
            return patch;
        }

        var parts = patch.split();
        var normalized = DataComponentPatch.builder().set(parts.added());
        parts.removed().forEach(normalized::remove);
        return normalized.set(DataComponents.MAX_STACK_SIZE, STACK_SIZE).build();
    }

    public static boolean overridesStackSize64(Holder<Item> item) {
        return usesStackSize64(item.unwrapKey().orElse(null))
                || item.value() instanceof StoryBookItem || item.value() instanceof StoryMapItem;
    }

}
