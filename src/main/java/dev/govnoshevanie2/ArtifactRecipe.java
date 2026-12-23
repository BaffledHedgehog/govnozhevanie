package dev.govnoshevanie2;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.item.crafting.display.*;
import net.minecraft.world.level.Level;
import java.util.*;

/** A native data-loaded recipe; all nine slots must contain marked relics. */
public final class ArtifactRecipe extends CustomRecipe {
    private PlacementInfo placement;
    private static final ArtifactRecipe INSTANCE = new ArtifactRecipe();
    public static final RecipeSerializer<ArtifactRecipe> SERIALIZER = new RecipeSerializer<>(MapCodec.unit(INSTANCE), StreamCodec.unit(INSTANCE));
    @Override public RecipeSerializer<ArtifactRecipe> getSerializer() { return Content.ARTIFACT_RECIPE; }
    @Override public boolean isSpecial() { return false; }
    @Override public boolean showNotification() { return true; }
    @Override public PlacementInfo placementInfo() {
        if (placement == null) {
            var marker = new net.minecraft.nbt.CompoundTag();
            marker.put("gv2_nexus_artifact", new net.minecraft.nbt.CompoundTag());
            var allItems = Ingredient.of(BuiltInRegistries.ITEM.stream().filter(item -> item != Items.AIR));
            var relic = net.fabricmc.fabric.api.recipe.v1.ingredient.DefaultCustomIngredients.customData(allItems, marker);
            placement = PlacementInfo.create(Collections.nCopies(9, relic));
        }
        return placement;
    }
    @Override public boolean matches(CraftingInput input, Level level) {
        if (input.size() != 9 || input.ingredientCount() != 9) return false;
        for (var stack : input.items()) if (!NexusArtifacts.isArtifact(stack)) return false;
        return true;
    }
    @Override public ItemStack assemble(CraftingInput input) {
        if (!matches(input, null)) return ItemStack.EMPTY;
        java.math.BigDecimal summedQuality = java.math.BigDecimal.ZERO;
        List<String> signatures = new ArrayList<>();
        for (var stack : input.items()) {
            double quality = NexusArtifacts.effectiveQuality(stack);
            if (!Double.isFinite(quality)) return ItemStack.EMPTY;
            summedQuality = summedQuality.add(java.math.BigDecimal.valueOf(Math.max(0, quality))
                    .setScale(3, java.math.RoundingMode.HALF_UP));
            signatures.add(BuiltInRegistries.ITEM.getKey(stack.getItem()) + ":" + stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompoundOrEmpty("gv2_nexus_artifact"));
        }
        // Sorting prevents slot permutations or renaming from rerolling previews.
        long seed = ArtifactProgression.craftingSeed(signatures);
        double value = summedQuality.min(java.math.BigDecimal.valueOf(Double.MAX_VALUE)).doubleValue();
        return ArtifactItems.craftingPreview(ArtifactProgression.initialValue(value, seed), seed);
    }
    @Override public NonNullList<ItemStack> getRemainingItems(CraftingInput input) { return NonNullList.withSize(input.size(), ItemStack.EMPTY); }
    @Override public List<RecipeDisplay> display() {
        ItemStack sample = new ItemStack(Items.AMETHYST_SHARD);
        sample.set(DataComponents.ITEM_NAME, net.minecraft.network.chat.Component.translatable("artifact.recipe.relic"));
        SlotDisplay relic = new SlotDisplay.ItemStackSlotDisplay(ItemStackTemplate.fromNonEmptyStack(sample));
        return List.of(new ShapelessCraftingRecipeDisplay(Collections.nCopies(9, relic), new SlotDisplay.ItemSlotDisplay(Content.NEXUS_ARTIFACT), new SlotDisplay.ItemSlotDisplay(Items.CRAFTING_TABLE)));
    }
}
