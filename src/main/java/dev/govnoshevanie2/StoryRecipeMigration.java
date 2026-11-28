package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** One-time removal of the two recipes that older versions granted to every player. */
public final class StoryRecipeMigration {
    private static final AttachmentType<Boolean> MIGRATED = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("story_recipe_migration"), Codec.BOOL);
    private static final List<ResourceKey<Recipe<?>>> GATED_RECIPES = List.of(
            ResourceKey.create(Registries.RECIPE, Govnoshevanie2.id("mechanism_heart")),
            ResourceKey.create(Registries.RECIPE, Govnoshevanie2.id("miner_core")));

    private StoryRecipeMigration() {}

    public static void initialize() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            migrateOnce(handler.player);
        });
    }

    static void migrateOnce(net.minecraft.server.level.ServerPlayer player) {
        AttachmentTarget target = (AttachmentTarget) player;
        if (Boolean.TRUE.equals(target.getAttached(MIGRATED))) return;
        Collection<RecipeHolder<?>> recipes = GATED_RECIPES.stream()
                .map(player.level().recipeAccess()::byKey)
                .flatMap(Optional::stream)
                .toList();
        player.getRecipeBook().removeRecipes(recipes, player);
        target.setAttached(MIGRATED, true);
    }

    public static boolean isBookGated(ResourceKey<Recipe<?>> recipe) {
        return GATED_RECIPES.contains(recipe);
    }

    public static boolean mayCraft(net.minecraft.server.level.ServerPlayer player, RecipeHolder<?> recipe) {
        return !isBookGated(recipe.id()) || player.getRecipeBook().contains(recipe.id());
    }
}
