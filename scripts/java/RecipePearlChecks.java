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
                        && line.getStyle().getColor() != null && line.getStyle().getColor().getValue() == 0x55FFFF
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
            // Compare two native wire representations; template decoding restores vanilla defaults.
            ItemStack expected = stackWire(new ItemStack(custom), level, provider);
            SlotDisplay wire = encodeDecode(rawIngredient, level, provider);
            require(wire instanceof ItemStackSlotDisplay,
                    "exact custom ingredient still advertises a broad vanilla fallback tag: " + wire);
            ItemStack displayed = findMatchingStack(wire, expected);
            require(displayed != null, "Polymer wire display omitted converted custom ingredient: " + custom + " in " + wire);
            require(ItemStack.matches(expected, displayed), "recipe display fallback/components mismatch for " + custom
                    + ": expected " + expected + " got " + displayed);
            require(displayed.getItem() != custom, "custom registry item leaked into vanilla recipe display: " + custom);
            if (custom == Content.MINER_CORE_ITEM) {
                require(displayed.getItem() instanceof net.minecraft.world.item.BlockItem
                                && displayed.get(net.minecraft.core.component.DataComponents.BLOCK_STATE) != null,
                        "core recipe icon lost its allocated Polymer block model state");
            } else {
                require(displayed.get(net.minecraft.core.component.DataComponents.ITEM_MODEL) != null,
                        "custom recipe icon lost its Polymer ITEM_MODEL: " + custom);
            }
            checks.add("serialized display " + custom);
        }
        craftability(level, provider, checks);
        pistonHints(level, provider, checks);
        return List.copyOf(checks);
    }

    private static void pistonHints(ServerLevel level, PacketContextProvider provider, List<String> checks) {
        for (var item : List.of(Items.PISTON, Items.STICKY_PISTON, Items.FURNACE, Items.LODESTONE,
                Items.PLAYER_HEAD, Items.CRAFTER, Items.CHEST)) {
            var original = new ItemStack(item);
            var before = original.copy();
            var client = stackWire(original, level, provider);
            require(ItemStack.matches(original, before),
                    "piston hints never modify saved server components for " + item);
            require(client.is(item), "vanilla piston-hint item identity is preserved for " + item);
            boolean movable = item == Items.FURNACE || item == Items.LODESTONE
                    || item == Items.PLAYER_HEAD || item == Items.CRAFTER;
            require(hasHint(client, "item.minecraft.piston.movable") == movable,
                    "wire movable hint accurately describes " + item);
            if (item == Items.PISTON || item == Items.STICKY_PISTON) {
                var line = client.get(net.minecraft.core.component.DataComponents.LORE).lines().stream()
                        .map(value -> hint(value, "item.minecraft.piston.description"))
                        .filter(java.util.Objects::nonNull).findFirst().orElseThrow();
                var translated = (net.minecraft.network.chat.contents.TranslatableContents)line.getContents();
                require(translated.getArgs().length == 1 && translated.getArgs()[0] instanceof Number limit
                                && limit.intValue() == 256
                                && line.getStyle().getColor() != null && line.getStyle().getColor().getValue() == 0x55FFFF
                                && Boolean.FALSE.equals(line.getStyle().isItalic()),
                        "both native piston wire tooltips show aqua nonitalic limit 256");
            }
            if (item == Items.CRAFTER) require(hasHint(client, "item.minecraft.crafter.description")
                            && hasHint(client, "item.minecraft.crafter.description.2"),
                    "movable hint composes with both existing crafter hints");
        }
        var brainHead = new ItemStack(Items.PLAYER_HEAD);
        brainHead.set(net.minecraft.core.component.DataComponents.PROFILE,
                new ItemStack(Content.BRAIN_BLOCK).get(net.minecraft.core.component.DataComponents.PROFILE));
        var originalBrain = brainHead.copy();
        var projectedBrain = stackWire(brainHead, level, provider);
        require(ItemStack.matches(brainHead, originalBrain),
                "brain presentation and movable hint leave the original native head untouched");
        require(hasHint(projectedBrain, "item.minecraft.piston.movable"), "brain profile head retains movable hint");
        require(projectedBrain.has(net.minecraft.core.component.DataComponents.FOOD)
                        && projectedBrain.has(net.minecraft.core.component.DataComponents.CONSUMABLE),
                "brain profile head retains edible projection");
        var projectedProfile = projectedBrain.get(net.minecraft.core.component.DataComponents.PROFILE);
        require(projectedProfile != null && projectedProfile.skinPatch().equals(
                        brainHead.get(net.minecraft.core.component.DataComponents.PROFILE).skinPatch()),
                "brain head retains the explicit brain skin after native profile decoding");
        var canonicalBrain = stackWire(new ItemStack(Content.BRAIN_BLOCK), level, provider);
        require(projectedBrain.getHoverName().getString().equals(canonicalBrain.getHoverName().getString()),
                "native brain-profile head has the same displayed name as a fresh brain: "
                        + projectedBrain.getHoverName() + " vs " + canonicalBrain.getHoverName());
        checks.add("native wire piston limit 256 and movable-block hints compose with crafter/brain projection without changing saved stacks");
    }

    private static boolean hasHint(ItemStack stack, String key) {
        var lore = stack.get(net.minecraft.core.component.DataComponents.LORE);
        return lore != null && lore.lines().stream().anyMatch(line -> hint(line, key) != null);
    }

    private static net.minecraft.network.chat.Component hint(net.minecraft.network.chat.Component line, String key) {
        if (line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents text
                && text.getKey().equals(key)) return line;
        for (var child : line.getSiblings()) {
            var found = hint(child, key);
            if (found != null) return found;
        }
        return null;
    }

    private static ItemStack stackWire(ItemStack original, ServerLevel level, PacketContextProvider provider) {
        var buffer = RegistryFriendlyByteBuf.decorator(level.registryAccess()).apply(Unpooled.buffer());
        try {
            PacketContext.runWithContext(provider, () -> ItemStack.STREAM_CODEC.encode(buffer, original));
            buffer.readerIndex(0);
            var decoded = new ItemStack[1];
            PacketContext.runWithoutContext(() -> decoded[0] = ItemStack.STREAM_CODEC.decode(buffer));
            require(buffer.readableBytes() == 0, "native tooltip wire value is fully decoded");
            return decoded[0];
        } finally { buffer.release(); }
    }

    private static void craftability(ServerLevel level, PacketContextProvider provider, List<String> checks) {
        var manager = level.getServer().getRecipeManager();
        var key = ResourceKey.<net.minecraft.world.item.crafting.Recipe<?>>create(Registries.RECIPE,
                Govnoshevanie2.id("nexus_key"));
        var recipe = manager.byKey(key).orElseThrow().value();
        var displays = new ArrayList<net.minecraft.world.item.crafting.display.RecipeDisplayEntry>();
        manager.listDisplaysForRecipe(key, displays::add);
        var entry = displays.getFirst();
        var cases = List.of(
                List.of(new ItemStack(Items.AMETHYST_SHARD, 64), new ItemStack(Items.LAPIS_LAZULI, 64),
                        new ItemStack(Items.QUARTZ, 64), new ItemStack(Items.IRON_INGOT, 64)),
                List.of(new ItemStack(Content.ETERNAL_SOURCE)),
                List.of(new ItemStack(Content.ETERNAL_SOURCE), new ItemStack(Content.DISTORTED_EYE)),
                List.of(new ItemStack(Content.DISTORTED_EYE)),
                List.of(new ItemStack(Content.ETERNAL_SOURCE, 2)));
        boolean[] expected = {false, false, true, false, false};
        for (int index = 0; index < cases.size(); index++) {
            var sources = cases.get(index);
            boolean available = RecipeBookCraftability.canCraft(recipe, sources);
            require(available == expected[index], "exact Nexus key inventory availability case " + index);
            var encoded = RecipeBookCraftability.requirements(entry, available);
            var buffer = RegistryFriendlyByteBuf.decorator(level.registryAccess()).apply(Unpooled.buffer());
            try {
                PacketContext.runWithContext(provider, () ->
                        net.minecraft.world.item.crafting.display.RecipeDisplayEntry.STREAM_CODEC.encode(buffer, encoded));
                buffer.readerIndex(0);
                var decoded = new net.minecraft.world.item.crafting.display.RecipeDisplayEntry[1];
                PacketContext.runWithoutContext(() -> decoded[0] =
                        net.minecraft.world.item.crafting.display.RecipeDisplayEntry.STREAM_CODEC.decode(buffer));
                var clientInventory = new net.minecraft.world.entity.player.StackedItemContents();
                for (var source : sources) clientInventory.accountStack(PolymerItemUtils.getPolymerItemStack(
                        source, provider.getPacketContext(), level.registryAccess()));
                require(decoded[0].canCraft(clientInventory) == expected[index],
                        "vanilla full wire RecipeDisplayEntry.canCraft case " + index);
                require(decoded[0].id().equals(entry.id()) && decoded[0].group().equals(entry.group())
                                && decoded[0].category() == entry.category(),
                        "craftability updates preserve recipe-book identity and grouping");
            } finally { buffer.release(); }
        }
        var eternal = net.minecraft.world.item.crafting.Ingredient.of(Content.ETERNAL_SOURCE);
        var either = net.minecraft.world.item.crafting.Ingredient.of(Content.ETERNAL_SOURCE, Content.DISTORTED_EYE);
        require(RecipeBookCraftability.canCraft(List.of(either, eternal),
                        List.of(new ItemStack(Content.ETERNAL_SOURCE), new ItemStack(Content.DISTORTED_EYE))),
                "overlapping ingredients reassign the flexible slot without stealing the required custom item");
        require(!RecipeBookCraftability.canCraft(List.of(eternal, eternal), List.of(new ItemStack(Content.ETERNAL_SOURCE)))
                        && RecipeBookCraftability.canCraft(List.of(eternal, eternal), List.of(new ItemStack(Content.ETERNAL_SOURCE, 2))),
                "one item cannot satisfy two ingredient slots and stack counts remain available");
        var artifactKey = ResourceKey.<net.minecraft.world.item.crafting.Recipe<?>>create(Registries.RECIPE,
                Govnoshevanie2.id("nexus_artifact"));
        var artifact = manager.byKey(artifactKey).orElseThrow().value();
        var marker = new net.minecraft.nbt.CompoundTag();
        marker.put("gv2_nexus_artifact", new net.minecraft.nbt.CompoundTag());
        var relic = new ItemStack(Items.AMETHYST_SHARD);
        relic.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                net.minecraft.world.item.component.CustomData.of(marker));
        require(!RecipeBookCraftability.canCraft(artifact, List.of(new ItemStack(Items.AMETHYST_SHARD, 64)))
                        && RecipeBookCraftability.canCraft(artifact, java.util.Collections.nCopies(9, relic)),
                "nine component-marked relics are required instead of ordinary matching carrier items");
        checks.add("recipe-book full wire craftability rejects carriers and tracks exact custom ingredients, counts and relic components");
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
