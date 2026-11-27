package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.PolymerItemUtils;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.fabricmc.fabric.api.networking.v1.context.PacketContextProvider;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplay.ItemStackSlotDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplay.ItemSlotDisplay;
import net.minecraft.server.level.ServerLevel;
import io.netty.buffer.Unpooled;

import java.util.ArrayList;
import java.util.List;

/** Temporary server-side recipe and Polymer wire-display checks. */
public final class RecipePearlChecks {
    private RecipePearlChecks() {}

    public static List<String> run(ServerLevel level, FakePlayer player) {
        var checks = new ArrayList<String>();
        var provider = (PacketContextProvider) new Connection(PacketFlow.SERVERBOUND);
        var context = provider.getPacketContext();

        ItemStack pearl = PolymerItemUtils.getPolymerItemStack(new ItemStack(Items.ENDER_PEARL), context,
                player.registryAccess());
        var lore = pearl.get(net.minecraft.core.component.DataComponents.LORE);
        require(lore != null && lore.lines().stream().anyMatch(line ->
                line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents translated
                        && translated.getKey().equals("item.minecraft.ender_pearl.description")
                        && line.getStyle().getColor() != null && line.getStyle().getColor().getValue() == 0xFFFFFF
                        && Boolean.FALSE.equals(line.getStyle().isItalic())), "pearl Polymer overlay lore/style");
        checks.add("pearl overlay lore");

        ResourceKey<net.minecraft.world.item.crafting.Recipe<?>> key = ResourceKey.create(Registries.RECIPE,
                Govnoshevanie2.id("living_drill"));
        RecipeHolder<?> holder = level.getServer().getRecipeManager().byKey(key).orElse(null);
        require(holder != null && holder.value() instanceof ShapedRecipe, "living drill recipe missing");
        ShapedRecipe recipe = (ShapedRecipe) holder.value();
        var ingredients = new ArrayList<ItemStack>(List.of(
                new ItemStack(Items.COBBLESTONE), new ItemStack(Content.ORB), new ItemStack(Items.COBBLESTONE),
                new ItemStack(Items.COBBLESTONE), new ItemStack(Content.MINER_CORE_ITEM), new ItemStack(Items.COBBLESTONE),
                new ItemStack(Items.IRON_INGOT), new ItemStack(Content.PHANTOM_ENDER_PEARL), new ItemStack(Items.IRON_INGOT)));
        require(recipe.matches(CraftingInput.of(3, 3, ingredients), level), "custom living drill ingredients rejected");
        ingredients.set(4, new ItemStack(Items.NOTE_BLOCK));
        require(!recipe.matches(CraftingInput.of(3, 3, ingredients), level), "vanilla note block matched custom core");
        checks.add("exact custom recipe ingredients");

        RecipeDisplay raw = recipe.display().stream().filter(ShapedCraftingRecipeDisplay.class::isInstance)
                .findFirst().orElseThrow(() -> new IllegalStateException("shaped recipe display missing"));
        var shaped = (ShapedCraftingRecipeDisplay) raw;
        for (Item custom : List.of(Content.ORB, Content.MINER_CORE_ITEM, Content.PHANTOM_ENDER_PEARL)) {
            SlotDisplay rawIngredient = shaped.ingredients().stream()
                    .filter(display -> containsItem(display, custom)).findFirst()
                    .orElseThrow(() -> new IllegalStateException("recipe display omitted " + custom));
            ItemStack expected = PolymerItemUtils.getPolymerItemStack(new ItemStack(custom), context,
                    player.registryAccess());
            SlotDisplay wire = encodeDecode(rawIngredient, level, provider);
            require(wire instanceof ItemStackSlotDisplay,
                    "exact custom ingredient still advertises a broad vanilla fallback tag: " + wire);
            ItemStack displayed = findMatchingStack(wire, expected);
            require(displayed != null, "Polymer wire display omitted converted custom ingredient: " + custom + " in " + wire);
            require(ItemStack.matches(expected, displayed), "recipe display fallback/components mismatch for " + custom
                    + ": expected " + expected + " got " + displayed);
            require(displayed.getItem() != custom, "custom registry item leaked into vanilla recipe display: " + custom);
            if (custom == Content.MINER_CORE_ITEM) {
                require(displayed.getItem() == Items.NOTE_BLOCK
                                && displayed.get(net.minecraft.core.component.DataComponents.BLOCK_STATE) != null,
                        "core recipe icon lost its allocated Polymer block model state");
            } else {
                require(displayed.get(net.minecraft.core.component.DataComponents.ITEM_MODEL) != null,
                        "custom recipe icon lost its Polymer ITEM_MODEL: " + custom);
            }
            checks.add("serialized display " + custom);
        }
        return List.copyOf(checks);
    }

    private static SlotDisplay encodeDecode(SlotDisplay display, ServerLevel level, PacketContextProvider provider) {
        var buffer = RegistryFriendlyByteBuf.decorator(level.registryAccess()).apply(Unpooled.buffer());
        try {
            PacketContext.runWithContext(provider, () -> SlotDisplay.STREAM_CODEC.encode(buffer, display));
            buffer.readerIndex(0);
            SlotDisplay[] decoded = new SlotDisplay[1];
            // Decode as a vanilla client: the server-side Polymer context would unwrap the
            // $polymer:stack marker back to the custom registry item during this round trip.
            PacketContext.runWithoutContext(() -> decoded[0] = SlotDisplay.STREAM_CODEC.decode(buffer));
            return decoded[0];
        } finally {
            buffer.release();
        }
    }

    private static boolean containsItem(SlotDisplay display, Item item) {
        if (display instanceof ItemSlotDisplay single) return single.item().value() == item;
        if (display instanceof SlotDisplay.Composite composite) {
            return composite.contents().stream().anyMatch(child -> containsItem(child, item));
        }
        if (display instanceof SlotDisplay.TagSlotDisplay tag) {
            return tag.tag().stream().anyMatch(holder -> holder.value() == item);
        }
        return false;
    }

    private static ItemStack findMatchingStack(SlotDisplay display, ItemStack expected) {
        if (display instanceof ItemStackSlotDisplay stackDisplay) {
            var candidate = stackDisplay.stack().create();
            if (ItemStack.matches(expected, candidate)) return candidate;
        }
        if (display instanceof SlotDisplay.Composite composite) {
            for (var child : composite.contents()) {
                var result = findMatchingStack(child, expected);
                if (result != null) return result;
            }
        }
        return null;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException("RecipePearlChecks: " + message);
    }
}
