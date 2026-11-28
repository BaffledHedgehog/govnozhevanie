package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.util.ProblemReporter;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/** Dev-only checks for recipe discovery triggers and the one-time legacy migration. */
public final class RecipeDiscoveryProbe implements ModInitializer {
    private record Gate(String recipe, String advancement, String criterion, Item item) {}
    private static final List<Gate> GATES = List.of(
            new Gate("reacting_spyglass", "recipes/reacting_spyglass", "obtained_transforming_lens", Content.TRANSFORMING_LENS),
            new Gate("serenotenous_orb_from_shards", "recipes/serenotenous_orb_from_shards", "obtained_serenotenous_shard", Content.SHARD),
            new Gate("living_drill", "recipes/living_drill", "obtained_serenotenous_orb", Content.ORB));

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> {
            try {
                ServerLevel level = server.overworld();
                ServerPlayer unrelated = player(level, "RecipeDiscoveryUnrelated");
                unrelated.initInventoryMenu();
                unrelated.getInventory().add(new ItemStack(Items.DIRT));
                unrelated.inventoryMenu.broadcastChanges();
                for (Gate gate : GATES) {
                    require(!unrelated.getRecipeBook().contains(recipe(gate.recipe())),
                            "unrelated inventory unlocked " + gate.recipe());
                    require(!progress(unrelated, gate).isDone(), "unrelated inventory completed " + gate.advancement());
                }

                // The old tick advancement could already have granted these recipes while the
                // original two-recipe migration marker was set. Discovery migration is separate.
                ServerPlayer legacy = player(level, "RecipeDiscoveryLegacyAuto");
                legacy.initInventoryMenu();
                legacy.awardRecipes(GATES.stream().<RecipeHolder<?>>map(g -> level.recipeAccess().byKey(recipe(g.recipe())).orElseThrow()).toList());
                ((AttachmentTarget) legacy).setAttached(StoryRecipeMigration.MIGRATED, true);
                StoryRecipeMigration.migrateOnce(legacy);
                for (Gate gate : GATES) {
                    require(!legacy.getRecipeBook().contains(recipe(gate.recipe())),
                            "discovery migration did not revoke an unqualified legacy recipe " + gate.recipe());
                }

                for (Gate gate : GATES) {
                    ServerPlayer held = player(level, "RecipeDiscoveryHeld_" + gate.recipe());
                    held.initInventoryMenu();
                    held.getInventory().add(new ItemStack(gate.item()));
                    StoryRecipeMigration.migrateOnce(held);
                    require(held.getRecipeBook().contains(recipe(gate.recipe())),
                            "held item migration did not unlock " + gate.recipe());
                    require(progress(held, gate).isDone(), "held item migration did not grant " + gate.advancement());
                }

                // Exercise the native inventory_changed trigger through the menu's normal
                // inventory snapshot path, including a transition from a clean inventory.
                for (Gate gate : GATES) {
                    ServerPlayer pickedUp = player(level, "RecipeDiscoveryTrigger_" + gate.recipe());
                    pickedUp.initInventoryMenu();
                    pickedUp.inventoryMenu.broadcastChanges();
                    pickedUp.getInventory().add(new ItemStack(gate.item()));
                    pickedUp.inventoryMenu.broadcastChanges();
                    require(progress(pickedUp, gate).isDone(),
                            "inventory_changed did not complete " + gate.advancement());
                    require(pickedUp.getRecipeBook().contains(recipe(gate.recipe())),
                            "inventory_changed did not unlock " + gate.recipe());
                }

                // A completed advancement and migration markers survive serialization and
                // death replacement, so the one-time cleanup cannot revoke later unlocks.
                ServerPlayer completed = player(level, "RecipeDiscoveryPersist");
                Gate first = GATES.getFirst();
                completed.initInventoryMenu();
                completed.getAdvancements().award(advancement(completed, first), first.criterion());
                completed.awardRecipes(List.of(level.recipeAccess().byKey(recipe(first.recipe())).orElseThrow()));
                completed.awardRecipes(List.of(level.recipeAccess().byKey(recipe("mechanism_heart")).orElseThrow()));
                StoryLoot.inventoryItem(completed, new ItemStack(Content.ALCHEMIST_JOURNAL));
                StoryLoot.inventoryItem(completed, new ItemStack(Content.ENGINEER_NOTES));
                ((AttachmentTarget) completed).setAttached(StoryRecipeMigration.MIGRATED, true);
                ((AttachmentTarget) completed).setAttached(StoryRecipeMigration.DISCOVERY_MIGRATED, true);
                ServerPlayer loaded = player(level, "RecipeDiscoveryPersistLoaded");
                loaded.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), save(completed, level)));
                require(Boolean.TRUE.equals(((AttachmentTarget) loaded).getAttached(StoryRecipeMigration.MIGRATED)),
                        "legacy migration marker did not persist in player data");
                require(Boolean.TRUE.equals(((AttachmentTarget) loaded).getAttached(StoryRecipeMigration.DISCOVERY_MIGRATED)),
                        "discovery migration marker did not persist in player data");
                // Advancement progress is maintained by the server's per-player progress store,
                // not the entity NBT. Model that persisted completed progress on the reloaded
                // player before testing the migration's completed-advancement qualification.
                loaded.getAdvancements().award(advancement(loaded, first), first.criterion());
                loaded.awardRecipes(List.of(level.recipeAccess().byKey(recipe(first.recipe())).orElseThrow()));
                StoryRecipeMigration.migrateOnce(loaded);
                require(loaded.getRecipeBook().contains(recipe(first.recipe())),
                        "completed discovery recipe was reset after player reload");

                ServerPlayer respawned = server.getPlayerList().respawn(completed, false,
                        net.minecraft.world.entity.Entity.RemovalReason.KILLED);
                require(Boolean.TRUE.equals(((AttachmentTarget) respawned).getAttached(StoryRecipeMigration.MIGRATED)),
                        "legacy migration marker was not copied on death");
                require(Boolean.TRUE.equals(((AttachmentTarget) respawned).getAttached(StoryRecipeMigration.DISCOVERY_MIGRATED)),
                        "discovery migration marker was not copied on death");
                require(StoryLoot.hasFound(respawned) && StoryLoot.hasFound(respawned, Content.ENGINEER_NOTES),
                        "independent journal histories were not copied by real respawn");
                respawned.getAdvancements().award(advancement(respawned, first), first.criterion());
                respawned.awardRecipes(List.of(level.recipeAccess().byKey(recipe(first.recipe())).orElseThrow()));
                StoryRecipeMigration.migrateOnce(respawned);
                require(respawned.getRecipeBook().contains(recipe(first.recipe())),
                        "death replacement reset an already learned discovery recipe");
                require(respawned.getRecipeBook().contains(recipe("mechanism_heart")),
                        "relogin migration revoked learned knowledge-book recipe after death");
                server.getPlayerList().remove(respawned);
                System.out.println("GV2_RECIPE_DISCOVERY_PROBE PASS");
            } catch (Throwable failure) {
                failure.printStackTrace();
                System.out.println("GV2_RECIPE_DISCOVERY_PROBE FAIL " + failure);
            }
        }));
    }

    private static ServerPlayer player(ServerLevel level, String name) {
        var result = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)), name), net.minecraft.server.level.ClientInformation.createDefault());
        result.connection = new net.fabricmc.fabric.impl.event.interaction.FakePlayerPacketListener(result);
        return result;
    }

    private static ResourceKey<Recipe<?>> recipe(String path) {
        return ResourceKey.create(Registries.RECIPE, Govnoshevanie2.id(path));
    }

    private static net.minecraft.advancements.AdvancementHolder advancement(ServerPlayer player, Gate gate) {
        return player.level().getServer().getAdvancements().get(Govnoshevanie2.id(gate.advancement()));
    }

    private static net.minecraft.advancements.AdvancementProgress progress(ServerPlayer player, Gate gate) {
        return player.getAdvancements().getOrStartProgress(advancement(player, gate));
    }

    private static net.minecraft.nbt.CompoundTag save(ServerPlayer player, ServerLevel level) {
        TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        player.saveWithoutId(output);
        return output.buildResult();
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
