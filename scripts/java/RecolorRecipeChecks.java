package dev.govnoshevanie2;

import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.advancements.triggers.CriteriaTriggers;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Bounded runtime checks for the native shapeless recoloring recipe families. */
public final class RecolorRecipeChecks {
    private static final List<String> COLORS = List.of(
            "white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray",
            "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black");
    private static final List<Family> FAMILIES = List.of(
            new Family("terracotta", "terracotta", "terracotta", true),
            new Family("stained_glass", "stained_glass", "glass", true),
            new Family("stained_glass_pane", "stained_glass_pane", "glass_pane", true),
            new Family("candles", "candle", "candle", true),
            new Family("wool", "wool", null, true),
            new Family("beds", "bed", null, true),
            new Family("carpets", "carpet", null, true),
            new Family("cushions", "cushion", null, true),
            new Family("wool_slabs", "wool_slab", null, true),
            new Family("wool_stairs", "wool_stairs", null, true),
            new Family("concrete", "concrete", null, false),
            new Family("concrete_powder", "concrete_powder", null, false),
            new Family("glazed_terracotta", "glazed_terracotta", null, false));
    private static final int RECIPES_PER_FAMILY = COLORS.size() * 8;
    private static final int EXPECTED_RECIPES = FAMILIES.size() * RECIPES_PER_FAMILY;

    private RecolorRecipeChecks() { }

    /** Returns compact passing summaries; a failed assertion aborts the caller's fixture. */
    public static List<String> verify(MinecraftServer server, ServerLevel level, ServerPlayer realTestPlayer) {
        ArrayList<String> summaries = new ArrayList<>();
        Map<Family, AdvancementHolder> advancements = new HashMap<>();
        Map<Family, List<ResourceKey<Recipe<?>>>> rewards = new HashMap<>();
        Set<ResourceKey<Recipe<?>>> uniqueRecipes = new HashSet<>();
        List<RecipeHolder<?>> allHolders = new ArrayList<>();

        for (Family family : FAMILIES) {
            AdvancementHolder advancement = server.getAdvancements().get(id("recolor/" + family.name));
            require(advancement != null, "missing grouped recolor advancement " + family.name);
            advancements.put(family, advancement);
            List<ResourceKey<Recipe<?>>> familyRewards = advancement.value().rewards().recipes();
            require(familyRewards.size() == RECIPES_PER_FAMILY,
                    "wrong grouped reward count for " + family.name + ": " + familyRewards.size());
            Set<ResourceKey<Recipe<?>>> expectedRewards = expectedRewards(family);
            require(new HashSet<>(familyRewards).equals(expectedRewards),
                    "grouped advancement rewards do not cover the expected 128 recipes for " + family.name);
            rewards.put(family, familyRewards);
            for (ResourceKey<Recipe<?>> key : familyRewards) {
                require(uniqueRecipes.add(key), "duplicate recolor recipe reward " + key.identifier());
                RecipeHolder<?> holder = server.getRecipeManager().byKey(key).orElse(null);
                require(holder != null, "missing native recipe " + key.identifier());
                allHolders.add(holder);
            }
        }
        require(uniqueRecipes.size() == EXPECTED_RECIPES,
                "expected " + EXPECTED_RECIPES + " unique recolor recipe rewards, found " + uniqueRecipes.size());

        int directChecks = 0;
        for (Family family : FAMILIES) {
            List<String> familyItems = family.items();
            for (int colorIndex = 0; colorIndex < COLORS.size(); colorIndex++) {
                String color = COLORS.get(colorIndex);
                Item output = item(family.output(color));
                Item dye = item(color + "_dye");
                for (int count = 1; count <= 8; count++) {
                    ResourceKey<Recipe<?>> key = recipeKey(family, color, count);
                    RecipeHolder<?> holder = server.getRecipeManager().byKey(key).orElse(null);
                    require(holder != null, "missing recipe " + key.identifier());
                    require(holder.value() instanceof CraftingRecipe,
                            "recolor recipe is not a native crafting recipe: " + key.identifier());
                    CraftingRecipe recipe = (CraftingRecipe) holder.value();

                    List<Item> inputItems = mixedItems(familyItems, colorIndex, count);
                    CraftingInput packed = input(dye, inputItems, false);
                    require(recipe.matches(packed, level), "packed family input does not match " + key.identifier());
                    ItemStack result = recipe.assemble(packed);
                    require(result.is(output) && result.getCount() == count,
                            "wrong assembled output for " + key.identifier() + ": " + result);
                    CraftingInput scattered = input(dye, inputItems, true);
                    require(recipe.matches(scattered, level), "scattered shapeless input does not match " + key.identifier());
                    directChecks += 2;

                    if (count == 1) {
                        for (String previous : familyItems) {
                            CraftingInput priorColor = input(dye, List.of(item(previous)), true);
                            require(recipe.matches(priorColor, level),
                                    "recipe rejects existing family item " + previous + ": " + key.identifier());
                            ItemStack recolored = recipe.assemble(priorColor);
                            require(recolored.is(output) && recolored.getCount() == 1,
                                    "one-block recolor has wrong result for " + key.identifier());
                            directChecks++;
                        }
                    }
                }
            }
            summaries.add("recolor family " + family.name + ": 128 recipes resolve; mixed colors, counts 1–8, and scattered layouts match");
        }

        int recipeManagerChecks = 0;
        for (Family family : FAMILIES) {
            List<String> familyItems = family.items();
            Item redDye = item("red_dye");
            for (int count = 1; count <= 8; count++) {
                List<Item> blocks = mixedItems(familyItems, 5, count);
                CraftingInput sample = input(redDye, blocks, true);
                ResourceKey<Recipe<?>> expected = recipeKey(family, "red", count);
                RecipeHolder<CraftingRecipe> matched = server.getRecipeManager()
                        .getRecipeFor(RecipeType.CRAFTING, sample, level).orElse(null);
                require(matched != null && matched.id().equals(expected),
                        "recipe manager selected " + (matched == null ? "nothing" : matched.id().identifier())
                                + " instead of " + expected.identifier());
                recipeManagerChecks++;

                List<Item> wrongFamily = new ArrayList<>(blocks);
                wrongFamily.set(0, item(firstDifferentFamily(family).items().getFirst()));
                CraftingInput contaminated = input(redDye, wrongFamily, true);
                require(!((CraftingRecipe) server.getRecipeManager().byKey(expected).orElseThrow().value())
                                .matches(contaminated, level),
                        "" + family.name + " recipe consumes another family's block at count " + count);
            }
        }
        summaries.add("recipe manager conflict checks: " + recipeManagerChecks
                + " representative dye/family/count inputs selected the intended recipe; cross-family inputs rejected");

        checkRecipeDiscovery(server, realTestPlayer, advancements, rewards, allHolders);
        summaries.add("recipe discovery: all 13 family gates unlock exactly their 128 recipe rewards from a family item");
        summaries.add("recolor totals: " + uniqueRecipes.size() + " recipes, " + directChecks
                + " direct shape/assembly checks, " + recipeManagerChecks + " bounded recipe-manager conflict samples");
        return summaries;
    }

    private static void checkRecipeDiscovery(MinecraftServer server, ServerPlayer player,
                                             Map<Family, AdvancementHolder> advancements,
                                             Map<Family, List<ResourceKey<Recipe<?>>>> rewards,
                                             List<RecipeHolder<?>> allHolders) {
        List<ItemStack> originalInventory = new ArrayList<>();
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            originalInventory.add(player.getInventory().getItem(slot).copy());
        }
        Map<Family, Set<String>> completedCriteria = new HashMap<>();
        Map<ResourceKey<Recipe<?>>, Boolean> knownRecipes = new HashMap<>();
        for (Family family : FAMILIES) {
            AdvancementHolder advancement = advancements.get(family);
            AdvancementProgress progress = player.getAdvancements().getOrStartProgress(advancement);
            Set<String> completed = new HashSet<>();
            progress.getCompletedCriteria().forEach(completed::add);
            completedCriteria.put(family, completed);
            require(advancement.value().criteria().containsKey("has_family")
                            && advancement.value().criteria().containsKey("has_dye"),
                    "grouped family advancement lacks its inventory criteria: " + family.name);
            for (ResourceKey<Recipe<?>> key : rewards.get(family)) knownRecipes.putIfAbsent(key, player.getRecipeBook().contains(key));
        }

        try {
            for (var entry : advancements.entrySet()) {
                for (String criterion : entry.getValue().value().criteria().keySet()) {
                    player.getAdvancements().revoke(entry.getValue(), criterion);
                }
            }
            player.getRecipeBook().removeRecipes(allHolders, player);
            player.getInventory().clearContent();
            CriteriaTriggers.INVENTORY_CHANGED.trigger(player, player.getInventory(), ItemStack.EMPTY);

            for (Family family : FAMILIES) {
                ItemStack block = new ItemStack(item(family.items().getFirst()));
                ItemStack dummy = new ItemStack(Items.DIRT);
                player.getInventory().setItem(0, block);
                player.getInventory().setItem(1, dummy);
                CriteriaTriggers.INVENTORY_CHANGED.trigger(player, player.getInventory(), block);
                CriteriaTriggers.INVENTORY_CHANGED.trigger(player, player.getInventory(), dummy);
                AdvancementHolder advancement = advancements.get(family);
                require(player.getAdvancements().getOrStartProgress(advancement).isDone(),
                        "family block plus dummy did not complete " + family.name + " discovery gate");
                for (ResourceKey<Recipe<?>> key : rewards.get(family)) {
                    require(player.getRecipeBook().contains(key),
                            "family discovery did not unlock " + key.identifier());
                }
                for (Family other : FAMILIES) {
                    if (other != family) {
                        require(!player.getAdvancements().getOrStartProgress(advancements.get(other)).isDone(),
                                family.name + " block unlocked unrelated " + other.name + " discovery");
                    }
                }
                player.getAdvancements().revoke(advancement, "has_family");
                player.getAdvancements().revoke(advancement, "has_dye");
                List<RecipeHolder<?>> familyHolders = new ArrayList<>();
                for (var key : rewards.get(family)) familyHolders.add(server.getRecipeManager().byKey(key).orElseThrow());
                player.getRecipeBook().removeRecipes(familyHolders, player);
                player.getInventory().clearContent();
            }
        } finally {
            player.getInventory().clearContent();
            for (int slot = 0; slot < originalInventory.size(); slot++) {
                player.getInventory().setItem(slot, originalInventory.get(slot));
            }
            for (var entry : advancements.entrySet()) {
                AdvancementHolder advancement = entry.getValue();
                for (String criterion : advancement.value().criteria().keySet()) {
                    player.getAdvancements().revoke(advancement, criterion);
                }
                for (String criterion : completedCriteria.get(entry.getKey())) {
                    player.getAdvancements().award(advancement, criterion);
                }
            }
            List<RecipeHolder<?>> previouslyKnown = new ArrayList<>();
            for (var entry : knownRecipes.entrySet()) {
                if (entry.getValue()) previouslyKnown.add(server.getRecipeManager().byKey(entry.getKey()).orElseThrow());
            }
            player.getRecipeBook().removeRecipes(allHolders, player);
            player.getRecipeBook().addRecipes(previouslyKnown, player);
            player.inventoryMenu.broadcastChanges();
        }
    }

    private static Set<ResourceKey<Recipe<?>>> expectedRewards(Family family) {
        Set<ResourceKey<Recipe<?>>> expected = new HashSet<>();
        for (String color : COLORS) for (int count = 1; count <= 8; count++) {
            expected.add(recipeKey(family, color, count));
        }
        return expected;
    }

    private static List<Item> mixedItems(List<String> familyItems, int offset, int count) {
        ArrayList<Item> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) result.add(item(familyItems.get((offset + i) % familyItems.size())));
        return result;
    }

    private static CraftingInput input(Item dye, List<Item> blocks, boolean scattered) {
        ArrayList<ItemStack> slots = new ArrayList<>(List.of(
                ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY,
                ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY,
                ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY));
        int dyeSlot = scattered ? 8 : 0;
        slots.set(dyeSlot, new ItemStack(dye));
        int[] positions = scattered ? new int[]{0, 2, 4, 6, 1, 3, 5, 7} : new int[]{1, 2, 3, 4, 5, 6, 7, 8};
        for (int i = 0; i < blocks.size(); i++) slots.set(positions[i], new ItemStack(blocks.get(i)));
        return CraftingInput.of(3, 3, slots);
    }

    private static Family firstDifferentFamily(Family family) {
        return FAMILIES.stream().filter(candidate -> candidate != family).findFirst().orElseThrow();
    }

    private static Item item(String path) {
        Item item = BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(path));
        require(item != Items.AIR, "missing item minecraft:" + path);
        return item;
    }

    private static ResourceKey<Recipe<?>> recipeKey(Family family, String color, int count) {
        String nativePath = count == 1 ? family.nativeRecipe(color) : null;
        Identifier recipeId = nativePath == null
                ? Identifier.fromNamespaceAndPath("govnoshevanie2", "recolor/" + family.name + "/" + color + "_" + count)
                : Identifier.withDefaultNamespace(nativePath);
        return ResourceKey.create(Registries.RECIPE, recipeId);
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("govnoshevanie2", path);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private record Family(String name, String suffix, String baseItem, boolean hasNativeOneBlockRecipe) {
        private String output(String color) { return color + "_" + suffix; }
        private String nativeRecipe(String color) {
            if (!hasNativeOneBlockRecipe) return null;
            return switch (name) {
                case "terracotta", "stained_glass", "candles" -> output(color);
                case "stained_glass_pane" -> color + "_stained_glass_pane_from_glass_pane";
                case "wool", "beds", "carpets", "cushions", "wool_slabs", "wool_stairs" -> "dye_" + output(color);
                default -> null;
            };
        }
        private List<String> items() {
            ArrayList<String> result = new ArrayList<>();
            if (baseItem != null) result.add(baseItem);
            for (String color : COLORS) result.add(output(color));
            return result;
        }
    }
}
