package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.entity.npc.villager.VillagerType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.util.ProblemReporter;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/** Dev-only probe for gated smith knowledge books and the one-time recipe migration. */
public final class StoryRecipeProbe implements ModInitializer {
    private static final ResourceKey<Recipe<?>> HEART = recipe("mechanism_heart");
    private static final ResourceKey<Recipe<?>> CORE = recipe("miner_core");

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> {
            try {
                ServerLevel level = server.overworld();
                var player = FakePlayer.get(level, profile("StoryRecipeProbe"));
                player.setGameMode(GameType.SURVIVAL);
                require(!server.getPlayerList().isOp(new net.minecraft.server.players.NameAndId(player.getGameProfile())), "book test player must not be an operator");
                ItemStack selectedBook = null;
                List<ResourceKey<Recipe<?>>> selectedRecipe = null;

                List<Holder.Reference<VillagerType>> types = level.registryAccess()
                        .lookupOrThrow(Registries.VILLAGER_TYPE).listElements().toList();
                require(!types.isEmpty(), "villager type registry is empty");
                for (Holder<VillagerType> type : types) {
                    for (var profession : List.of(VillagerProfession.ARMORER,
                            VillagerProfession.TOOLSMITH, VillagerProfession.WEAPONSMITH)) {
                        Villager smith = villager(level, type, profession);
                        StoryTrades.prepare(smith, player);
                        StoryTrades.prepare(smith, player);
                        var books = smith.getOffers().stream()
                                .filter(offer -> offer.getResult().is(Items.KNOWLEDGE_BOOK)).toList();
                        var instructions = smith.getOffers().stream().filter(offer ->
                                offer.getResult().is(Content.MAGNETIC_GENERATOR_INSTRUCTION)
                                        || offer.getResult().is(Content.STORM_SAFETY_INSTRUCTION)).toList();
                        require(books.size() == 1 && instructions.size() == 1,
                                "smith must keep one knowledge offer and one instruction offer: " + profession);
                        var offer = books.getFirst();
                        require(offer.getCostA().is(Items.COPPER_INGOT)
                                        && offer.getCostA().count() >= 2 && offer.getCostA().count() <= 16,
                                "knowledge offer price is outside 2..16 copper ingots");
                        List<ResourceKey<Recipe<?>>> selected = offer.getResult().get(DataComponents.RECIPES);
                        require(selected != null && selected.size() == 1
                                        && (selected.getFirst().equals(HEART) || selected.getFirst().equals(CORE)),
                                "knowledge book must contain exactly one selected recipe");

                        // The merchant's serialized offers survive a villager save/reload.
                        Villager reloaded = villager(level, type, profession);
                        reloaded.load(TagValueInput.create(ProblemReporter.DISCARDING,
                                level.registryAccess(), save(smith, level)));
                        require(reloaded.getOffers().stream().anyMatch(saved ->
                                        saved.getResult().is(Items.KNOWLEDGE_BOOK)
                                                && selected.equals(saved.getResult().get(DataComponents.RECIPES))),
                                "knowledge offer did not survive villager save/reload");
                        if (selectedBook == null) {
                            selectedBook = offer.getResult().copy();
                            selectedRecipe = selected;
                        }
                    }
                }

                require(!player.getRecipeBook().contains(HEART) && !player.getRecipeBook().contains(CORE),
                        "gated recipe started unlocked for a new player");
                player.setItemInHand(InteractionHand.MAIN_HAND, selectedBook);
                Items.KNOWLEDGE_BOOK.use(level, player, InteractionHand.MAIN_HAND);
                ResourceKey<Recipe<?>> granted = selectedRecipe.getFirst();
                require(player.getRecipeBook().contains(granted)
                                && !player.getRecipeBook().contains(granted.equals(HEART) ? CORE : HEART),
                        "knowledge book did not unlock only its selected recipe");
                require(ItemStack.matches(player.getItemInHand(InteractionHand.MAIN_HAND), selectedBook)
                                && selectedBook.getCount() == 1,
                        "survival knowledge book use must preserve the book");

                var craftingPlayer = FakePlayer.get(level, profile("StoryRecipeCraftingProbe"));
                craftingPlayer.setGameMode(GameType.SURVIVAL);
                checkManualCraftGate(level, craftingPlayer);

                // Migration removes the old global unlock once, then preserves later book unlocks.
                var legacy = FakePlayer.get(level, profile("StoryRecipeLegacy"));
                RecipeHolder<?> heartRecipe = level.recipeAccess().byKey(HEART).orElseThrow();
                RecipeHolder<?> coreRecipe = level.recipeAccess().byKey(CORE).orElseThrow();
                legacy.awardRecipes(List.of(heartRecipe, coreRecipe));
                StoryRecipeMigration.migrateOnce(legacy);
                require(!legacy.getRecipeBook().contains(HEART) && !legacy.getRecipeBook().contains(CORE),
                        "one-time migration did not revoke legacy auto-unlocks");
                legacy.awardRecipes(List.of(heartRecipe));
                legacy.load(TagValueInput.create(ProblemReporter.DISCARDING,
                        level.registryAccess(), save(legacy, level)));
                StoryRecipeMigration.migrateOnce(legacy);
                require(legacy.getRecipeBook().contains(HEART),
                        "migration marker or learned recipe did not survive player save/reload");
                System.out.println("GV2_STORY_RECIPE_PROBE PASS");
            } catch (Throwable failure) {
                failure.printStackTrace();
                System.out.println("GV2_STORY_RECIPE_PROBE FAIL " + failure);
            }
        }));
    }

    private static ResourceKey<Recipe<?>> recipe(String path) {
        return ResourceKey.create(Registries.RECIPE, Govnoshevanie2.id(path));
    }

    private static GameProfile profile(String name) {
        return new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)), name);
    }

    private static Villager villager(ServerLevel level, Holder<VillagerType> type,
                                     ResourceKey<VillagerProfession> profession) {
        Villager villager = new Villager(EntityTypes.VILLAGER, level);
        villager.setVillagerData(villager.getVillagerData().withType(type)
                .withProfession(level.registryAccess(), profession));
        return villager;
    }

    private static void checkManualCraftGate(ServerLevel level, net.minecraft.server.level.ServerPlayer player) {
        CraftingMenu menu = new CraftingMenu(0, player.getInventory(),
                ContainerLevelAccess.create(level, player.blockPosition()));
        var grid = menu.getInputGridSlots();
        var heart = (net.minecraft.world.item.crafting.ShapedRecipe) level.recipeAccess().byKey(HEART).orElseThrow().value();
        for (int i = 0; i < 9; i++) grid.get(i).set(ItemStack.EMPTY);
        for (int y = 0; y < heart.getHeight(); y++) for (int x = 0; x < heart.getWidth(); x++) {
            var ingredient = heart.getIngredients().get(y * heart.getWidth() + x);
            grid.get(y * 3 + x).set(ingredient.map(value -> new ItemStack(value.items().findFirst().orElseThrow())).orElse(ItemStack.EMPTY));
        }
        require(menu.getResultSlot().getItem().isEmpty(),
                "manual crafting exposed the recipe before knowledge-book unlock");

        ItemStack heartBook = new ItemStack(Items.KNOWLEDGE_BOOK);
        heartBook.set(DataComponents.RECIPES, List.of(HEART));
        player.setItemInHand(InteractionHand.MAIN_HAND, heartBook);
        Items.KNOWLEDGE_BOOK.use(level, player, InteractionHand.MAIN_HAND);
        grid.getFirst().set(grid.getFirst().getItem().copy());
        require(menu.getResultSlot().getItem().is(Content.MECHANISM_HEART_ITEM),
                "manual crafting did not expose recipe after knowledge-book unlock");
        require(StoryRecipeMigration.mayCraft(player, level.recipeAccess().byKey(HEART).orElseThrow()),
                "book-unlocked recipe remains gated by craft predicate");
        require(StoryRecipeMigration.mayCraft(player, level.recipeAccess().byKey(
                        ResourceKey.create(Registries.RECIPE, Govnoshevanie2.id("reacting_spyglass"))).orElseThrow()),
                "gate unexpectedly blocks an unrelated recipe");
    }

    private static net.minecraft.nbt.CompoundTag save(Villager villager, ServerLevel level) {
        var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        villager.saveWithoutId(output);
        return output.buildResult();
    }

    private static net.minecraft.nbt.CompoundTag save(net.minecraft.server.level.ServerPlayer player, ServerLevel level) {
        var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        player.saveWithoutId(output);
        return output.buildResult();
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
