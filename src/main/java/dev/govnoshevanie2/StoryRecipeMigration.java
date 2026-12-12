package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** One-time removal of the two recipes that older versions granted to every player. */
public final class StoryRecipeMigration {
    static final AttachmentType<Boolean> MIGRATED = AttachmentRegistry.create(
            Govnoshevanie2.id("story_recipe_migration"), builder -> builder.persistent(Codec.BOOL).copyOnDeath());
    static final List<String> BOOK_RECIPES = List.of("mechanism_heart", "miner_core", "cartographic_scanner", "mechanical_conveyor", "laser_exchanger", "voltmeter", "steel_furnace", "circular_saw");
    static final List<String> ENGINEER_RECIPES = List.of("silicon_smelter", "microprocessor_factory", "smart_mechanisms", "tracking_bug", "surveillance_camera", "life_factor_masker", "electric_lamp", "dimensional_vulnerability_sensor");
    private static final List<ResourceKey<Recipe<?>>> GATED_RECIPES = java.util.stream.Stream.concat(BOOK_RECIPES.stream(), ENGINEER_RECIPES.stream())
            .flatMap(name -> bookRecipes(name).stream()).toList();
    private static final AttachmentType<Boolean> NEW_DISCOVERY_MIGRATED = AttachmentRegistry.create(
            Govnoshevanie2.id("crimson_mechanism_discovery_v1"),builder->builder.persistent(Codec.BOOL).copyOnDeath());
    private static final AttachmentType<Boolean> VANILLA_DISCOVERY_MIGRATED = AttachmentRegistry.create(
            Govnoshevanie2.id("vanilla_recipe_discovery_v1"), builder -> builder.persistent(Codec.BOOL).copyOnDeath());
    static final AttachmentType<Boolean> DISCOVERY_MIGRATED = AttachmentRegistry.create(
            Govnoshevanie2.id("story_recipe_discovery_migration_v1"),
            builder -> builder.persistent(Codec.BOOL).copyOnDeath());
    private static final AttachmentType<Boolean> FRAME_DISCOVERY_MIGRATED = AttachmentRegistry.create(
            Govnoshevanie2.id("unloading_frame_discovery_v1"),
            builder -> builder.persistent(Codec.BOOL).copyOnDeath());
    private record DiscoveryGate(String advancement, String criterion, String recipe, Item... items) {}
    private static final List<DiscoveryGate> DISCOVERY_GATES = List.of(
            new DiscoveryGate("recipes/reacting_spyglass", "obtained_transforming_lens", "reacting_spyglass", Content.TRANSFORMING_LENS),
            new DiscoveryGate("recipes/serenotenous_orb_from_shards", "obtained_serenotenous_shard", "serenotenous_orb_from_shards", Content.SHARD),
            new DiscoveryGate("recipes/living_drill", "obtained_serenotenous_orb", "living_drill", Content.ORB));
    private static final List<DiscoveryGate> FRAME_DISCOVERY_GATES = List.of(
            new DiscoveryGate("recipes/unloading_frame", "has_frame_material", "unloading_frame", Items.LEATHER, Items.HOPPER));

    private StoryRecipeMigration() {}

    public static void initialize() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            migrateOnce(handler.player);
        });
    }

    static void migrateOnce(net.minecraft.server.level.ServerPlayer player) {
        AttachmentTarget target = (AttachmentTarget) player;
        if (!Boolean.TRUE.equals(target.getAttached(MIGRATED))) {
            Collection<RecipeHolder<?>> recipes = GATED_RECIPES.stream()
                    .map(player.level().recipeAccess()::byKey)
                    .flatMap(Optional::stream)
                    .toList();
            player.getRecipeBook().removeRecipes(recipes, player);
            target.setAttached(MIGRATED, true);
        }
        migrateDiscoveryRecipes(player, DISCOVERY_MIGRATED, DISCOVERY_GATES);
        migrateDiscoveryRecipes(player, FRAME_DISCOVERY_MIGRATED, FRAME_DISCOVERY_GATES);
        migrateVanillaRecipes(player);
        if(!Boolean.TRUE.equals(target.getAttached(NEW_DISCOVERY_MIGRATED))){
            var inventory=player.getInventory();
            for(int slot=0;slot<inventory.getContainerSize();slot++)if(!inventory.getItem(slot).isEmpty())
                net.minecraft.advancements.triggers.CriteriaTriggers.INVENTORY_CHANGED.trigger(player,inventory,inventory.getItem(slot));
            target.setAttached(NEW_DISCOVERY_MIGRATED,true);
        }
    }
    static List<ResourceKey<Recipe<?>>> bookRecipes(String name){
        var names=name.equals("voltmeter")?Voltmeters.WOODS.stream().map(wood->wood+"_voltmeter").toList():List.of(name);
        return names.stream().<ResourceKey<Recipe<?>>>map(id->ResourceKey.create(Registries.RECIPE,Govnoshevanie2.id(id))).toList();
    }

    /** Reuse the native predicates and event for items already held when discovery rules are installed. */
    private static void migrateVanillaRecipes(ServerPlayer player) {
        var target = (AttachmentTarget) player;
        if (Boolean.TRUE.equals(target.getAttached(VANILLA_DISCOVERY_MIGRATED))) return;
        for (var advancement : player.level().getServer().getAdvancements().getAllAdvancements()) {
            var id = advancement.id();
            if (!id.getNamespace().equals(Govnoshevanie2.ID) || !id.getPath().startsWith("recipes/vanilla/")) continue;
            if (player.getAdvancements().getOrStartProgress(advancement).isDone()) continue;
            var recipes = advancement.value().rewards().recipes().stream()
                    .map(player.level().recipeAccess()::byKey).flatMap(Optional::stream).toList();
            player.getRecipeBook().removeRecipes(recipes, player);
        }
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var stack = inventory.getItem(slot);
            if (!stack.isEmpty()) net.minecraft.advancements.triggers.CriteriaTriggers.INVENTORY_CHANGED.trigger(player, inventory, stack);
        }
        target.setAttached(VANILLA_DISCOVERY_MIGRATED, true);
    }

    private static void migrateDiscoveryRecipes(ServerPlayer player, AttachmentType<Boolean> migration, List<DiscoveryGate> gates) {
        AttachmentTarget target = (AttachmentTarget) player;
        if (Boolean.TRUE.equals(target.getAttached(migration))) return;
        for (DiscoveryGate gate : gates) {
            AdvancementHolder advancement = player.level().getServer().getAdvancements().get(Govnoshevanie2.id(gate.advancement()));
            boolean alreadyLearned = advancement != null
                    && player.getAdvancements().getOrStartProgress(advancement).isDone();
            boolean currentlyHeld = hasItem(player, gate.items());
            if (!alreadyLearned && !currentlyHeld) {
                ResourceKey<Recipe<?>> key = ResourceKey.create(Registries.RECIPE, Govnoshevanie2.id(gate.recipe()));
                player.level().recipeAccess().byKey(key).ifPresent(recipe ->
                        player.getRecipeBook().removeRecipes(List.of(recipe), player));
            }
            if (currentlyHeld && advancement != null) {
                player.getAdvancements().award(advancement, gate.criterion());
            }
        }
        target.setAttached(migration, true);
    }

    private static boolean hasItem(ServerPlayer player, Item... items) {
        return player.getInventory().contains(stack -> {
            for (Item item : items) if (stack.is(item)) return true;
            return false;
        });
    }

    public static boolean isBookGated(ResourceKey<Recipe<?>> recipe) {
        return GATED_RECIPES.contains(recipe);
    }

    public static boolean mayCraft(net.minecraft.server.level.ServerPlayer player, RecipeHolder<?> recipe) {
        return !isBookGated(recipe.id()) || player.getRecipeBook().contains(recipe.id());
    }
}
