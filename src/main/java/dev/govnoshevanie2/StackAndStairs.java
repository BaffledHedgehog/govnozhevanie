package dev.govnoshevanie2;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.StairBlock;

/** Bootstrap defaults and recipe result adjustment for the requested stack and stair changes. */
public final class StackAndStairs {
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
                || id.toString().equals("govnoshevanie2:obscene_ball");
        String path = id.getPath();
        return switch (path) {
            case "ender_pearl", "snowball", "egg", "blue_egg", "brown_egg", "minecart", "chest_minecart",
                    "furnace_minecart", "tnt_minecart", "hopper_minecart", "command_block_minecart",
                    "bucket", "writable_book", "written_book", "goat_horn", "saddle", "totem_of_undying", "cake",
                    "potion", "splash_potion", "lingering_potion", "ominous_bottle",
                    "mushroom_stew", "rabbit_stew", "beetroot_soup", "suspicious_stew",
                    "enchanted_book", "hay_block" -> true;
            default -> path.startsWith("music_disc_") || path.endsWith("_boat") || path.endsWith("_chest_boat") || path.endsWith("_raft")
                    || path.endsWith("_bucket") || path.endsWith("_horse_armor")
                    || path.endsWith("_nautilus_armor") || path.endsWith("_harness")
                    || path.endsWith("_banner_pattern") || path.endsWith("_bed")
                    || path.endsWith("_sign") || path.endsWith("_hanging_sign")
                    || path.equals("cushion") || path.endsWith("_cushion")
                    || path.endsWith("_soup") || path.endsWith("_stew");
        };
    }

    public static ItemStackTemplate stairsCraftingResult(ItemStackTemplate result) {
        if (result == null || result.count() != 4) return result;
        Item item = result.item().value();
        if (item instanceof BlockItem blockItem && blockItem.getBlock() instanceof StairBlock) {
            return result.withCount(8);
        }
        return result;
    }
}
