package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.CookingBookCategory;
import net.minecraft.world.item.crafting.Recipe;

import java.util.ArrayList;
import java.util.List;

/** Disposable runtime checks for stack-limit codec preservation and component-aware stacking. */
public final class StackComponentsProbe implements ModInitializer {
    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> {
            try {
                ServerLevel level = server.overworld();
                var ops = RegistryOps.create(NbtOps.INSTANCE, level.registryAccess());
                List<String> tested = new ArrayList<>();
                for (var entry : BuiltInRegistries.ITEM.entrySet()) {
                    if (!StackAndStairs.usesStackSize64(entry.getKey())
                            && !(entry.getValue() instanceof StoryBookItem)
                            && !(entry.getValue() instanceof StoryMapItem)) continue;
                    ItemStack original = entry.getValue().getDefaultInstance();
                    require(original.getMaxStackSize() == 64,
                            "server max stack size is not 64 for " + entry.getKey().identifier());
                    original.setCount(64);
                    require(original.getCount() == 64, "cannot hold 64 for " + entry.getKey().identifier());
                    var encoded = ItemStack.OPTIONAL_CODEC.encodeStart(ops, original).getOrThrow();
                    ItemStack decoded = ItemStack.OPTIONAL_CODEC.parse(ops, encoded).getOrThrow();
                    require(decoded.getItem() == entry.getValue() && decoded.getCount() == 64
                                    && decoded.getMaxStackSize() == 64
                                    && Integer.valueOf(64).equals(decoded.get(DataComponents.MAX_STACK_SIZE)),
                            "ItemStack codec lost count/max-stack component for " + entry.getKey().identifier());
                    tested.add(entry.getKey().identifier().toString());
                }
                require(!tested.isEmpty(), "no stack-size items were selected");
                checkDistinctComponents();
                checkRecipeCategories(level);
                var lodestoneKey = ResourceKey.<Recipe<?>>create(Registries.RECIPE,
                        net.minecraft.resources.Identifier.withDefaultNamespace("lodestone"));
                var lodestone = (ShapedRecipe)level.recipeAccess().byKey(lodestoneKey).orElseThrow().value();
                require(lodestone.getIngredients().get(4).orElseThrow().test(new ItemStack(Items.NETHERITE_INGOT))
                        && !lodestone.getIngredients().get(4).orElseThrow().test(new ItemStack(Items.IRON_INGOT)),
                        "lodestone center must require netherite instead of iron");
                System.out.println("GV2_STACK_COMPONENTS_PROBE PASS items=" + tested.size() + " ids=" + tested);
            } catch (Throwable failure) {
                failure.printStackTrace();
                System.out.println("GV2_STACK_COMPONENTS_PROBE FAIL " + failure);
            }
        }));
    }

    private static void checkDistinctComponents() {
        ItemStack water = new ItemStack(Items.POTION, 64);
        water.set(DataComponents.POTION_CONTENTS, new PotionContents(Potions.WATER));
        ItemStack strong = new ItemStack(Items.POTION, 64);
        strong.set(DataComponents.POTION_CONTENTS, new PotionContents(Potions.STRONG_SWIFTNESS));
        require(!ItemStack.isSameItemSameComponents(water, strong), "different potion contents merged");

        ItemStack bookA = new ItemStack(Content.ALCHEMIST_JOURNAL, 64);
        ItemStack bookB = bookA.copy();
        WrittenBookContent alternate = Content.ENGINEER_NOTES.getDefaultInstance()
                .get(DataComponents.WRITTEN_BOOK_CONTENT);
        bookB.set(DataComponents.WRITTEN_BOOK_CONTENT, alternate);
        require(!ItemStack.isSameItemSameComponents(bookA, bookB), "different custom book contents merged");

        ItemStack mapA = new ItemStack(Content.MAGNETIC_GENERATOR_INSTRUCTION, 64);
        ItemStack mapB = mapA.copy();
        mapA.set(DataComponents.MAP_ID, new MapId(1001));
        mapB.set(DataComponents.MAP_ID, new MapId(1002));
        require(!ItemStack.isSameItemSameComponents(mapA, mapB), "different custom map IDs merged");
        require(bookA.getMaxStackSize() == 64 && mapA.getMaxStackSize() == 64,
                "custom book or custom map lost its 64 stack limit");
    }

    private static void checkRecipeCategories(ServerLevel level) {
        assertCraftingCategory(level, "mechanism_heart", CraftingBookCategory.REDSTONE);
        assertCraftingCategory(level, "miner_core", CraftingBookCategory.REDSTONE);
        assertCraftingCategory(level, "living_drill", CraftingBookCategory.REDSTONE);
        assertCraftingCategory(level, "reacting_spyglass", CraftingBookCategory.EQUIPMENT);
        assertCraftingCategory(level, "serenotenous_orb_from_shards", CraftingBookCategory.MISC);
        Recipe<?> smelting = recipe(level, "serenotenous_ore_smelting");
        require(smelting instanceof AbstractCookingRecipe cooking && cooking.category() == CookingBookCategory.MISC,
                "ore smelting recipe category is not misc");
    }

    private static void assertCraftingCategory(ServerLevel level, String path, CraftingBookCategory expected) {
        Recipe<?> recipe = recipe(level, path);
        CraftingBookCategory category = recipe instanceof ShapedRecipe shaped ? shaped.category()
                : recipe instanceof ShapelessRecipe shapeless ? shapeless.category() : null;
        require(category == expected, path + " recipe category expected " + expected + " got " + category);
    }

    private static Recipe<?> recipe(ServerLevel level, String path) {
        ResourceKey<Recipe<?>> key = ResourceKey.create(Registries.RECIPE, Govnoshevanie2.id(path));
        return level.recipeAccess().byKey(key).orElseThrow(() -> new AssertionError("missing recipe " + path)).value();
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
