package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.StonecutterRecipe;
import net.minecraft.world.level.block.StairBlock;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Bounded runtime check of bootstrap item components and loaded crafting recipe results. */
public final class MechanicsDefaultsProbe implements ModInitializer {
    private static final Path RESULT = Path.of(System.getProperty("gv2.mechanicsDefaultsOutput", "../.tools/mechanics-defaults-result.json"));
    private static final List<String> EXPLICIT_ITEMS = List.of(
            "minecraft:snowball", "minecraft:bamboo_raft", "minecraft:bamboo_chest_raft",
            "minecraft:bucket", "minecraft:water_bucket", "minecraft:lava_bucket",
            "minecraft:potion", "minecraft:splash_potion", "minecraft:lingering_potion",
            "minecraft:iron_horse_armor", "minecraft:diamond_horse_armor",
            "minecraft:iron_nautilus_armor", "minecraft:golden_nautilus_armor",
            "minecraft:diamond_nautilus_armor", "govnoshevanie2:phantom_ender_pearl");

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> inspect(server)));
    }

    private static void inspect(MinecraftServer server) {
        List<String> failures = new ArrayList<>();
        List<String> stack64Items = new ArrayList<>();
        Map<String, Item> itemsById = new LinkedHashMap<>();
        for (var entry : BuiltInRegistries.ITEM.entrySet()) {
            String id = entry.getKey().identifier().toString();
            Item item = entry.getValue();
            itemsById.put(id, item);
            if (StackAndStairs.usesStackSize64(entry.getKey())) {
                stack64Items.add(id);
                if (item.getDefaultMaxStackSize() != 64) {
                    failures.add(id + " expected max stack 64, got " + item.getDefaultMaxStackSize());
                }
            }
        }

        for (String id : EXPLICIT_ITEMS) {
            Item item = itemsById.get(id);
            if (item == null) {
                failures.add("missing expected registry item " + id);
            } else if (item.getDefaultMaxStackSize() != 64) {
                failures.add(id + " expected max stack 64, got " + item.getDefaultMaxStackSize());
            }
        }

        Item wolfArmor = itemsById.get("minecraft:wolf_armor");
        int wolfMaxStack = wolfArmor == null ? -1 : wolfArmor.getDefaultMaxStackSize();
        int wolfMaxDamage = wolfArmor == null ? -1 : wolfArmor.components().getOrDefault(DataComponents.MAX_DAMAGE, 0);
        if (wolfArmor == null) {
            failures.add("missing minecraft:wolf_armor");
        } else {
            if (wolfMaxStack != 1) failures.add("wolf armor should remain max stack 1, got " + wolfMaxStack);
            if (wolfMaxDamage <= 0) failures.add("wolf armor lost native durability: " + wolfMaxDamage);
            if (StackAndStairs.usesStackSize64(wolfArmor.builtInRegistryHolder().key())) {
                failures.add("wolf armor unexpectedly selected for stack size 64");
            }
        }

        List<String> craftingStairResults = new ArrayList<>();
        List<String> craftingSlabResults = new ArrayList<>();
        ItemStack copper = new ItemStack(itemsById.get("minecraft:cut_copper"));
        checkCopperCraft(server, "cut_copper_slab", CraftingInput.of(3, 1,
                List.of(copper.copy(), copper.copy(), copper.copy())),
                itemsById.get("minecraft:cut_copper_slab"), 6, failures);
        checkCopperCraft(server, "cut_copper_stairs", CraftingInput.of(3, 3,
                List.of(copper.copy(), ItemStack.EMPTY, ItemStack.EMPTY,
                        copper.copy(), copper.copy(), ItemStack.EMPTY,
                        copper.copy(), copper.copy(), copper.copy())),
                itemsById.get("minecraft:cut_copper_stairs"), 8, failures);
        int shapedShapelessChecked = 0;
        int stairEightResults = 0;
        for (RecipeHolder<?> holder : server.getRecipeManager().getRecipes()) {
            Recipe<?> recipe = holder.value();
            if (!(recipe instanceof ShapedRecipe || recipe instanceof ShapelessRecipe)) continue;
            shapedShapelessChecked++;
            ItemStack result = ((Recipe) recipe).assemble(CraftingInput.EMPTY);
            if (result.getItem() instanceof BlockItem blockItem
                    && blockItem.getBlock() instanceof net.minecraft.world.level.block.SlabBlock) {
                craftingSlabResults.add(holder.id().identifier() + "=" + result.getCount());
                if (result.getCount() != 6 && result.getCount() != 1)
                    failures.add(holder.id().identifier() + " slab crafting output changed to " + result.getCount());
            }
            if (!isStairs(result)) continue;
            String id = holder.id().identifier().toString();
            craftingStairResults.add(id + "=" + result.getCount());
            if (result.getCount() == 8) {
                stairEightResults++;
            } else if (result.getCount() != 1) {
                failures.add(id + " crafting stairs assemble to unexpected count " + result.getCount());
            }
        }

        List<String> stonecutterStairResults = new ArrayList<>();
        int stonecutterRecipesChecked = 0;
        for (var entry : server.getRecipeManager().stonecutterRecipes().entries()) {
            RecipeHolder<StonecutterRecipe> holder = entry.recipe().recipe().orElse(null);
            if (holder == null) continue;
            Holder<Item> input = entry.input().items().findFirst().orElse(null);
            if (input == null) continue;
            stonecutterRecipesChecked++;
            ItemStack result = holder.value().assemble(new SingleRecipeInput(new ItemStack(input)));
            if (isStairs(result)) {
                stonecutterStairResults.add(holder.id().identifier() + "=" + result.getCount());
                if (result.getCount() != 1 && result.getCount() != 4) {
                    failures.add(holder.id().identifier() + " stonecutter stairs assemble to unexpected count "
                            + result.getCount());
                }
            }
        }

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("status", failures.isEmpty() ? "PASS" : "FAIL");
        report.put("registeredItemsWithStack64", stack64Items.size());
        report.put("stack64Items", stack64Items);
        report.put("explicitItemsChecked", EXPLICIT_ITEMS);
        report.put("wolfArmorMaxStack", wolfMaxStack);
        report.put("wolfArmorMaxDamage", wolfMaxDamage);
        report.put("shapedAndShapelessRecipesChecked", shapedShapelessChecked);
        report.put("craftingStairRecipesAssemblingEight", stairEightResults);
        report.put("craftingStairResults", craftingStairResults);
        report.put("stonecutterRecipesChecked", stonecutterRecipesChecked);
        report.put("stonecutterStairResults", stonecutterStairResults);
        report.put("craftingSlabResults", craftingSlabResults);
        report.put("failures", failures);

        try {
            Files.createDirectories(RESULT.getParent());
            Files.writeString(RESULT, new Gson().toJson(report) + System.lineSeparator());
        } catch (Exception exception) {
            failures.add("could not write " + RESULT + ": " + exception);
        }
        System.out.println("GV2_MECHANICS_DEFAULTS_PROBE " + new Gson().toJson(report));
        if (!failures.isEmpty()) {
            System.err.println("GV2_MECHANICS_DEFAULTS_PROBE failed with " + failures.size() + " check(s)");
        }
    }

    private static boolean isStairs(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof BlockItem blockItem
                && blockItem.getBlock() instanceof StairBlock;
    }

    private static void checkCopperCraft(MinecraftServer server, String id, CraftingInput input,
                                        Item expected, int count, List<String> failures) {
        var key = net.minecraft.resources.ResourceKey.<Recipe<?>>create(
                net.minecraft.core.registries.Registries.RECIPE,
                net.minecraft.resources.Identifier.withDefaultNamespace(id));
        var holder = server.overworld().recipeAccess().byKey(key).orElseThrow();
        var recipe = (ShapedRecipe) holder.value();
        ItemStack result = recipe.assemble(input);
        if (!recipe.matches(input, server.overworld()) || !result.is(expected) || result.getCount() != count)
            failures.add(id + " native ingredients/result mismatch: " + result);
    }
}
