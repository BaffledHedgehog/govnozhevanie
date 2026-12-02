package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.entity.npc.villager.VillagerType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Console-only native smith offers, crafting recipes and steel recipe reward regression. */
public final class FactoryRecipesProbe implements ModInitializer {
    private static final Path RESULT = Path.of(System.getProperty("gv2.factoryRecipesResult", "../.tools/factory-recipes-result.json"));
    private static final int STARTUP_GRACE = 80;
    private static final List<String> EQUIPMENT_RECIPES = List.of(
            "steel_sword", "steel_pickaxe", "steel_axe", "steel_shovel", "steel_hoe", "steel_spear",
            "steel_helmet", "steel_chestplate", "steel_leggings", "steel_boots", "steel_shield", "steel_bow",
            "steel_fishing_rod", "steel_shears", "steel_block_from_ingots", "steel_ingot_from_block");
    private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
    private int ticks;
    private boolean done;

    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || ++ticks < STARTUP_GRACE) return;
            done = true;
            try {
                run(server, server.overworld());
            } catch (Throwable error) {
                failures.add(error.getClass().getSimpleName() + ": " + error.getMessage());
                error.printStackTrace();
            }
            writeResult();
        });
    }

    private void run(MinecraftServer server, ServerLevel level) {
        checkSmithTrades(level);
        checkNativeRecipes(server, level);
        checkSteelRecipeDiscovery(server, level);
        checkInsulatedConductors();
    }

    private void checkSmithTrades(ServerLevel level) {
        List<Holder.Reference<VillagerType>> types = level.registryAccess().lookupOrThrow(Registries.VILLAGER_TYPE)
                .listElements().toList();
        require(!types.isEmpty(), "villager type registry is empty");
        for (Holder<VillagerType> type : types) for (var profession : List.of(
                VillagerProfession.TOOLSMITH, VillagerProfession.WEAPONSMITH, VillagerProfession.ARMORER)) {
            Villager smith = new Villager(EntityTypes.VILLAGER, level);
            smith.setVillagerData(smith.getVillagerData().withType(type)
                    .withProfession(level.registryAccess(), profession).withLevel(4));
            StoryTrades.prepare(smith, null);
            StoryTrades.prepare(smith, null);
            var offers = smith.getOffers();
            var books = offers.stream().filter(offer -> offer.getResult().is(Items.KNOWLEDGE_BOOK)).toList();
            var ordinary = offers.stream().filter(offer -> isOrdinaryInstruction(offer.getResult())).toList();
            require(books.size() == 3 && ordinary.size() == 1
                            && offers.stream().noneMatch(offer -> offer.getResult().is(Content.EXPLOSION_GENERATOR_INSTRUCTION)),
                    "level-4 " + profession + " smith in " + type + " has exactly three knowledge books, one ordinary instruction, and no explosion instruction");
            var bookRecipes = new java.util.HashSet<List<ResourceKey<Recipe<?>>>>();
            for (var book : books) {
                List<ResourceKey<Recipe<?>>> recipes = book.getResult().get(DataComponents.RECIPES);
                boolean knownGroup = recipes != null && StoryRecipeMigration.BOOK_RECIPES.stream()
                        .anyMatch(name -> StoryRecipeMigration.bookRecipes(name).equals(recipes));
                require(knownGroup && bookRecipes.add(List.copyOf(recipes)),
                        "level-4 smith knowledge books are unique and each carries one registered recipe group");
            }
            require(isRenderedInstruction(level, ordinary.getFirst().getResult()),
                    "ordinary smith instruction uses its rendered PNG-backed map");

            smith.setVillagerData(smith.getVillagerData().withLevel(5));
            StoryTrades.prepare(smith, null);
            StoryTrades.prepare(smith, null);
            offers = smith.getOffers();
            var explosions = offers.stream().filter(offer -> offer.getResult().is(Content.EXPLOSION_GENERATOR_INSTRUCTION)).toList();
            require(explosions.size() == 1 && explosions.getFirst().getCostA().is(Items.COPPER_INGOT)
                            && explosions.getFirst().getCostA().getCount() == 1,
                    "level-5 " + profession + " upgrade adds one explosion instruction for one copper");
            require(offers.stream().filter(offer -> offer.getResult().is(Items.KNOWLEDGE_BOOK)).count() == 3
                            && offers.stream().filter(offer -> isOrdinaryInstruction(offer.getResult())).count() == 1,
                    "repeated level-5 prepare does not duplicate prior smith offers");
            require(isRenderedInstruction(level, explosions.getFirst().getResult()),
                    "explosion instruction uses its rendered PNG-backed map");
            checks.add("smith trade progression " + profession + " / " + type);
        }
    }

    private static boolean isOrdinaryInstruction(ItemStack stack) {
        return stack.is(Content.MAGNETIC_GENERATOR_INSTRUCTION) || stack.is(Content.STORM_SAFETY_INSTRUCTION);
    }

    private boolean isRenderedInstruction(ServerLevel level, ItemStack stack) {
        MapId id = stack.get(DataComponents.MAP_ID);
        MapItemSavedData data = id == null ? null : level.getMapData(id);
        if (data == null || data.colors.length == 0) return false;
        for (byte color : data.colors) if (color != 0) return true;
        return false;
    }

    private void checkNativeRecipes(MinecraftServer server, ServerLevel level) {
        require(StoryRecipeMigration.BOOK_RECIPES.contains("steel_furnace")
                        && StoryRecipeMigration.isBookGated(recipe("steel_furnace")),
                "steel furnace is included in the smith knowledge-book recipe pool");

        CraftingRecipe furnace = nativeCraftingRecipe(server, "steel_furnace");
        var exactFurnace = furnaceInput();
        require(furnace.matches(CraftingInput.of(3, 3, exactFurnace), level)
                        && furnace.assemble(CraftingInput.of(3, 3, exactFurnace)).is(Content.STEEL_FURNACE_ITEM),
                "native steel furnace recipe crafts from the exact heart, netherite, furnace, copper and suspension layout");
        var wrongHeart = new ArrayList<>(exactFurnace);
        wrongHeart.set(7, new ItemStack(Content.CRIMSON_HEART));
        require(!furnace.matches(CraftingInput.of(3, 3, wrongHeart), level),
                "crimson heart does not substitute for the mechanism heart in the steel furnace recipe");
        var wrongFurnace = new ArrayList<>(exactFurnace);
        wrongFurnace.set(4, new ItemStack(Items.NOTE_BLOCK));
        require(!furnace.matches(CraftingInput.of(3, 3, wrongFurnace), level),
                "note block does not substitute for the furnace in the steel furnace recipe");

        CraftingRecipe shield = nativeCraftingRecipe(server, "steel_shield");
        var shieldInput = CraftingInput.of(3, 3, List.of(
                new ItemStack(Items.IRON_INGOT), new ItemStack(Content.STEEL_INGOT), new ItemStack(Items.IRON_INGOT),
                new ItemStack(Items.IRON_INGOT), new ItemStack(Items.IRON_INGOT), new ItemStack(Items.IRON_INGOT),
                ItemStack.EMPTY, new ItemStack(Items.IRON_INGOT), ItemStack.EMPTY));
        require(shield.matches(shieldInput, level) && shield.assemble(shieldInput).is(Content.STEEL_EQUIPMENT.get("steel_shield")),
                "native steel shield recipe uses six iron ingots and one steel ingot in its WoW/WWW/' W ' pattern");
        require(new ItemStack(Content.STEEL_EQUIPMENT.get("steel_shield")).get(DataComponents.MAX_DAMAGE) == 1700,
                "steel shield durability is 1700");

        CraftingRecipe spear = nativeCraftingRecipe(server, "steel_spear");
        var spearInput = CraftingInput.of(3, 3, List.of(
                ItemStack.EMPTY, ItemStack.EMPTY, new ItemStack(Content.STEEL_INGOT),
                ItemStack.EMPTY, new ItemStack(Items.STICK), ItemStack.EMPTY,
                new ItemStack(Items.STICK), ItemStack.EMPTY, ItemStack.EMPTY));
        require(spear.matches(spearInput, level) && spear.assemble(spearInput).is(Content.STEEL_EQUIPMENT.get("steel_spear")),
                "native steel spear recipe crafts in the registered diagonal steel and stick layout");
    }

    private static List<ItemStack> furnaceInput() {
        return List.of(
                new ItemStack(Items.COPPER_INGOT), new ItemStack(Content.DRILLING_SUSPENSION), new ItemStack(Items.COPPER_INGOT),
                new ItemStack(Items.NETHERITE_BLOCK), new ItemStack(Items.FURNACE), new ItemStack(Items.NETHERITE_BLOCK),
                new ItemStack(Items.COPPER_INGOT), new ItemStack(Content.MECHANISM_HEART_ITEM), new ItemStack(Items.COPPER_INGOT));
    }

    private static CraftingRecipe nativeCraftingRecipe(MinecraftServer server, String path) {
        return (CraftingRecipe) server.getRecipeManager().byKey(recipe(path)).orElseThrow(
                () -> new IllegalStateException("native recipe is missing: " + path)).value();
    }

    private void checkSteelRecipeDiscovery(MinecraftServer server, ServerLevel level) {
        var profile = profile("GV2FactoryProbe");
        ProbeActors.create(level, profile);
        ServerPlayer player = new ServerPlayer(server, level, profile, net.minecraft.server.level.ClientInformation.createDefault());
        new ProbePackets(player);
        player.initInventoryMenu();
        StoryRecipeMigration.migrateOnce(player);
        var rewardKey = Govnoshevanie2.id("recipes/steel_equipment");
        AdvancementHolder advancement = server.getAdvancements().get(rewardKey);
        require(advancement != null, "steel equipment recipe advancement is loaded");
        require(!player.getAdvancements().getOrStartProgress(advancement).isDone(),
                "fresh player has not completed steel recipe discovery before acquiring steel ingot");
        var rewards = advancement.value().rewards().recipes();
        var expectedRewards = EQUIPMENT_RECIPES.stream().map(Govnoshevanie2::id).collect(java.util.stream.Collectors.toSet());
        var actualRewards = rewards.stream().map(ResourceKey::identifier).collect(java.util.stream.Collectors.toSet());
        require(rewards.size() == expectedRewards.size() && actualRewards.equals(expectedRewards),
                "steel equipment advancement exposes all sixteen expected native recipe rewards");
        for (var key : rewards) {
            require(!player.getRecipeBook().contains(key), "fresh player already knows steel recipe " + key.identifier());
            require(server.getRecipeManager().byKey(key).isPresent(), "steel recipe reward resolves natively: " + key.identifier());
        }
        player.inventoryMenu.broadcastChanges();
        net.minecraft.advancements.CriteriaTriggers.TICK.trigger(player);
        player.getInventory().setItem(0, new ItemStack(Content.STEEL_INGOT));
        player.inventoryMenu.broadcastChanges();
        require(player.getAdvancements().getOrStartProgress(advancement).isDone(),
                "native inventory_changed trigger awards steel equipment advancement on steel ingot acquisition");
        for (var key : rewards) require(player.getRecipeBook().contains(key),
                "steel ingot discovery unlocks native recipe " + key.identifier());
        var anvil = new net.minecraft.world.inventory.AnvilMenu(0, player.getInventory(),
                net.minecraft.world.inventory.ContainerLevelAccess.NULL);
        var sword = new ItemStack(Items.IRON_SWORD);
        sword.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("Old").withStyle(style -> style.withItalic(true)));
        anvil.getSlot(0).set(sword);
        anvil.setItemName("New");
        var name = anvil.getSlot(2).getItem().get(DataComponents.CUSTOM_NAME);
        require(name != null && name.getString().equals("New")
                        && !name.getStyle().applyTo(net.minecraft.network.chat.Style.EMPTY.withItalic(true)).isItalic(),
                "anvil rename explicitly disables italic even over an italic inherited style");
        require(((AnvilExperience.Menu)anvil).experiencePrice() == 0,
                "nonitalic anvil renaming remains free");
        anvil.clicked(2, 0, net.minecraft.world.inventory.ContainerInput.PICKUP, player);
        var taken = anvil.getCarried().get(DataComponents.CUSTOM_NAME);
        require(taken != null && !taken.getStyle().isItalic() && anvil.getSlot(0).getItem().isEmpty(),
                "native result pickup retains nonitalic name and consumes the input once");
    }

    private void checkInsulatedConductors() {
        List<Map.Entry<String, BlockState>> mechanisms = List.of(
                Map.entry("mechanism_heart", Content.MECHANISM_HEART.defaultBlockState()),
                Map.entry("miner_core", Content.MINER_CORE.defaultBlockState()),
                Map.entry("living_drill", Content.LIVING_DRILL.defaultBlockState()),
                Map.entry("cartographic_scanner", Content.CARTOGRAPHIC_SCANNER.defaultBlockState()),
                Map.entry("mechanical_conveyor", Content.MECHANICAL_CONVEYOR.defaultBlockState()),
                Map.entry("laser_exchanger", Content.LASER_EXCHANGER.defaultBlockState()),
                Map.entry("steel_furnace", Content.STEEL_FURNACE.defaultBlockState()));
        for (var entry : mechanisms) require(CopperContacts.isConductor(entry.getValue())
                        && CopperContacts.isInsulated(entry.getValue()),
                entry.getKey() + " default state is both a copper conductor and insulated");
        BlockState unpainted = Blocks.CHISELED_COPPER.weathering().unaffected().defaultBlockState();
        BlockState waxed = Blocks.CHISELED_COPPER.waxed().unaffected().defaultBlockState();
        require(CopperContacts.isConductor(unpainted) && !CopperContacts.isInsulated(unpainted),
                "unwaxed chiseled copper conducts and remains uninsulated");
        require(CopperContacts.isConductor(waxed) && CopperContacts.isInsulated(waxed),
                "waxed chiseled copper conducts while insulated");
    }

    private static ResourceKey<Recipe<?>> recipe(String path) {
        return ResourceKey.create(Registries.RECIPE, Govnoshevanie2.id(path));
    }

    private static GameProfile profile(String name) {
        return new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)), name);
    }

    private void require(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
        checks.add(description);
    }

    private void writeResult() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", failures.isEmpty() ? "PASS" : "FAIL");
        result.put("checks", checks);
        result.put("failures", failures);
        result.put("ticks", ticks);
        try {
            Path parent = RESULT.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            Files.writeString(RESULT, new GsonBuilder().setPrettyPrinting().create().toJson(result));
        } catch (Throwable error) {
            failures.add("write result: " + error.getMessage());
            error.printStackTrace();
        }
        System.out.println("GV2_FACTORY_RECIPES " + result);
    }
}
