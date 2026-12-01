package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.network.chat.TextColor;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.equipment.ArmorType;
import net.minecraft.world.item.equipment.ArmorMaterials;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.GameType;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Objects;
import java.util.UUID;

/** Console-only native anvil verification, loaded only by the isolated probe launcher. */
public final class DragonSteelRepairProbe implements ModInitializer {
    private static final List<Map<String, Object>> CHECKS = new ArrayList<>();
    private static final List<String> FAILURES = new ArrayList<>();
    private static int ticks;
    private static boolean done;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> ServerTickEvents.END_SERVER_TICK.register(ticking -> {
            if (ticking != server || done || ++ticks < 80) return;
            done = true;
            run(server);
        }));
    }

    private static void run(MinecraftServer server) {
        try {
            steelGearRepairs(server.overworld());
            dragonChestplate(server.overworld());
            legacyKnowledgeBooks();
            fishingRodLore();
        } catch (Throwable failure) {
            failure.printStackTrace();
            check("probe_exception", false, failure.toString());
        } finally {
            var report = new LinkedHashMap<String, Object>();
            report.put("status", FAILURES.isEmpty() ? "PASS" : "FAIL");
            report.put("checks", CHECKS);
            report.put("failures", FAILURES);
            report.put("ticks", ticks);
            String json = new GsonBuilder().setPrettyPrinting().create().toJson(report);
            System.out.println("GV2_DRAGON_STEEL_REPAIR " + json);
            String output = System.getProperty("gv2.repairResult");
            if (output != null && !output.isBlank()) try {
                Path path = Path.of(output).toAbsolutePath().normalize();
                if (path.getParent() != null) Files.createDirectories(path.getParent());
                Files.writeString(path, json + System.lineSeparator(), StandardCharsets.UTF_8);
            } catch (Exception failure) { failure.printStackTrace(); }
            server.halt(false);
        }
    }

    private static void steelGearRepairs(ServerLevel level) {
        ServerPlayer actor = fake(level);
        actor.initInventoryMenu();
        actor.setGameMode(GameType.SURVIVAL);
        setXp(actor, 100);
        var equipment = Content.STEEL_EQUIPMENT;
        List<String> repairableSteelGear = List.of(
                "steel_sword", "steel_pickaxe", "steel_axe", "steel_shovel", "steel_hoe", "steel_spear",
                "steel_helmet", "steel_chestplate", "steel_leggings", "steel_boots", "steel_bow", "steel_shield");
        for (String id : repairableSteelGear) {
            Item item = equipment.get(id);
            ItemStack template = new ItemStack(item);
            int maxDamage = template.getOrDefault(DataComponents.MAX_DAMAGE, 0);
            boolean hasSteelComponent = template.get(DataComponents.REPAIRABLE) != null
                    && template.get(DataComponents.REPAIRABLE).isValidRepairItem(new ItemStack(Content.STEEL_INGOT));
            boolean rejectsIronComponent = template.get(DataComponents.REPAIRABLE) != null
                    && !template.get(DataComponents.REPAIRABLE).isValidRepairItem(new ItemStack(Items.IRON_INGOT));
            check(id + "_repairable_component", hasSteelComponent && rejectsIronComponent,
                    "steel ingot accepted=" + hasSteelComponent + ", iron ingot rejected=" + rejectsIronComponent);
            check(id + "_native_anvil_steel_result", repairInAnvil(actor, item, Content.STEEL_INGOT),
                    "native AnvilMenu should produce a less-damaged stack from the steel ingot");
            check(id + "_native_anvil_iron_rejected", !hasNativeAnvilResult(actor, item, Items.IRON_INGOT),
                    "native AnvilMenu should reject iron ingot as the repair ingredient");
            if (maxDamage <= 0) check(id + "_has_durability", false, "missing MAX_DAMAGE=" + maxDamage);
        }
    }

    private static void dragonChestplate(ServerLevel level) {
        ItemStack dragon = new ItemStack(Content.DRAGON_CHESTPLATE);
        ItemStack iron = new ItemStack(Items.IRON_CHESTPLATE);
        var dragonArmor = DragonChestplate.ARMOR;
        var ironArmor = ArmorMaterials.IRON;
        check("dragon_chestplate_iron_max_damage",
                dragon.get(DataComponents.MAX_DAMAGE).equals(iron.get(DataComponents.MAX_DAMAGE)),
                "dragon=" + dragon.get(DataComponents.MAX_DAMAGE) + ", iron=" + iron.get(DataComponents.MAX_DAMAGE));
        check("dragon_chestplate_iron_enchantability",
                dragon.get(DataComponents.ENCHANTABLE).value() == iron.get(DataComponents.ENCHANTABLE).value(),
                "dragon=" + dragon.get(DataComponents.ENCHANTABLE).value()
                        + ", iron=" + iron.get(DataComponents.ENCHANTABLE).value());
        check("dragon_chestplate_iron_armor_attributes",
                dragon.get(DataComponents.ATTRIBUTE_MODIFIERS).equals(iron.get(DataComponents.ATTRIBUTE_MODIFIERS)),
                "dragon and iron chestplate armor attributes should match");
        check("dragon_chestplate_iron_material_stats",
                dragonArmor.defense().get(ArmorType.CHESTPLATE).equals(ironArmor.defense().get(ArmorType.CHESTPLATE))
                        && dragonArmor.toughness() == ironArmor.toughness()
                        && dragonArmor.knockbackResistance() == ironArmor.knockbackResistance(),
                "defense/toughness/knockback should match iron");
        check("dragon_chestplate_repairable_component",
                dragon.get(DataComponents.REPAIRABLE) != null
                        && dragon.get(DataComponents.REPAIRABLE).isValidRepairItem(new ItemStack(Content.UNREACHABLE_GEM))
                        && !dragon.get(DataComponents.REPAIRABLE).isValidRepairItem(new ItemStack(Items.IRON_INGOT)),
                "unreachable gem accepted; iron ingot rejected");
        ServerPlayer actor = fake(level);
        actor.initInventoryMenu();
        actor.setGameMode(GameType.SURVIVAL);
        setXp(actor, 100);
        check("dragon_chestplate_native_anvil_gem_result",
                repairInAnvil(actor, Content.DRAGON_CHESTPLATE, Content.UNREACHABLE_GEM),
                "native AnvilMenu should repair dragon chestplate with unreachable gem");
        check("dragon_chestplate_native_anvil_iron_rejected",
                !hasNativeAnvilResult(actor, Content.DRAGON_CHESTPLATE, Items.IRON_INGOT),
                "native AnvilMenu should reject iron ingot");
    }

    private static boolean repairInAnvil(ServerPlayer actor, Item item, Item ingredient) {
        AnvilMenu menu = menu(actor);
        int damage = damagedInput(menu, item, ingredient);
        if (damage <= 0) return false;
        ItemStack result = menu.getSlot(2).getItem().copy();
        if (result.isEmpty() || !result.is(item) || result.getDamageValue() >= damage
                || !menu.getSlot(2).mayPickup(actor)) return false;
        menu.clicked(2, 0, ContainerInput.PICKUP, actor);
        ItemStack picked = menu.getCarried();
        return picked.is(item) && picked.getDamageValue() < damage;
    }

    private static boolean hasNativeAnvilResult(ServerPlayer actor, Item item, Item ingredient) {
        AnvilMenu menu = menu(actor);
        damagedInput(menu, item, ingredient);
        return menu.getSlot(2).hasItem();
    }

    /** Returns the damage applied to slot zero, or -1 if the item has no durable damage component. */
    private static int damagedInput(AnvilMenu menu, Item item, Item ingredient) {
        ItemStack input = new ItemStack(item);
        int maxDamage = input.getOrDefault(DataComponents.MAX_DAMAGE, 0);
        if (maxDamage <= 0) return -1;
        int damage = Math.max(1, maxDamage / 3);
        input.setDamageValue(damage);
        menu.getSlot(0).set(input);
        menu.getSlot(1).set(new ItemStack(ingredient));
        return damage;
    }

    private static void legacyKnowledgeBooks() {
        // Old titles remain in unopened containers and persisted offers, outside the migration hook.
        for (String language : List.of("en_us", "ru_ru")) {
            String resource = "/assets/govnoshevanie2/lang/" + language + ".json";
            try (var stream = DragonSteelRepairProbe.class.getResourceAsStream(resource)) {
                var translations = com.google.gson.JsonParser.parseString(
                        new String(Objects.requireNonNull(stream).readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
                for (String name : StoryRecipeMigration.BOOK_RECIPES) {
                    String legacy = "item.govnoshevanie2." + name + "_knowledge_book";
                    String target = (name.equals("voltmeter") ? "item" : "block") + ".govnoshevanie2." + name;
                    check("persisted_book_translation_" + language + "_" + name,
                            translations.has(legacy) && translations.get(legacy).equals(translations.get(target)),
                            "legacy title must match recipe target: " + legacy);
                }
            } catch (Exception failure) {
                throw new IllegalStateException("Cannot read bundled book translations: " + language, failure);
            }
        }
        ItemStack old = knowledgeBook("steel_furnace",
                Component.translatable("item.govnoshevanie2.steel_furnace_knowledge_book"));
        Component aquaLore = Content.description("item.govnoshevanie2.knowledge_book.description");
        Component retainedRedLore = Component.literal("retained colored lore")
                .withStyle(style -> style.withColor(ChatFormatting.RED).withItalic(false));
        old.set(DataComponents.LORE, new ItemLore(List.of(aquaLore, retainedRedLore)));
        StoryTrades.normalizeKnowledgeBookName(old);
        String normalizedKey = translatableKey(old);
        StoryTrades.normalizeKnowledgeBookName(old);
        List<Component> normalizedLore = old.get(DataComponents.LORE).lines();
        check("legacy_book_name_uses_recipe_target", normalizedKey.equals("block.govnoshevanie2.steel_furnace")
                        && translatableKey(old).equals(normalizedKey),
                "normalized key=" + translatableKey(old) + ", repeat remains stable");
        check("knowledge_book_aqua_lore_and_other_color_preserved", normalizedLore.size() == 2
                        && Objects.equals(colorValue(normalizedLore.get(0)), 0x55FFFF)
                        && Objects.equals(colorValue(normalizedLore.get(1)), 0xFF5555)
                        && normalizedLore.get(1).getString().equals("retained colored lore"),
                "lore lines=" + normalizedLore.size() + ", colors="
                        + colorValue(normalizedLore.get(0)) + "," + colorValue(normalizedLore.get(1)));

        Component playerName = Component.literal("Player's own title");
        ItemStack renamed = knowledgeBook("steel_furnace", playerName.copy());
        StoryTrades.normalizeKnowledgeBookName(renamed);
        check("custom_knowledge_book_rename_preserved", playerName.equals(renamed.get(DataComponents.CUSTOM_NAME)),
                "custom name changed=" + renamed.get(DataComponents.CUSTOM_NAME));

        ItemStack oldOfferBook = knowledgeBook("steel_furnace",
                Component.translatable("item.govnoshevanie2.steel_furnace_knowledge_book"));
        MerchantOffer offer = dev.govnoshevanie2.mixin.StoryOfferFactory.govnoshevanie2$offer(
                new ItemCost(Items.COPPER_INGOT, 1), Optional.empty(), oldOfferBook,
                0, Integer.MAX_VALUE, false, 0, 0, 0, 0);
        MerchantOffers offers = new MerchantOffers();
        offers.add(offer);
        StoryTrades.normalizeExistingBookOffers(offers);
        check("legacy_offer_title_normalized", translatableKey(offer.getResult()).equals("block.govnoshevanie2.steel_furnace"),
                "offer title key=" + translatableKey(offer.getResult()));
    }

    private static ItemStack knowledgeBook(String name, Component customName) {
        ItemStack stack = new ItemStack(Items.KNOWLEDGE_BOOK);
        stack.set(DataComponents.RECIPES, StoryRecipeMigration.bookRecipes(name));
        stack.set(DataComponents.CUSTOM_NAME, customName);
        return stack;
    }

    private static Integer colorValue(Component component) {
        TextColor color = component.getStyle().getColor();
        return color == null ? null : color.getValue();
    }

    private static String translatableKey(ItemStack stack) {
        Component customName = stack.get(DataComponents.CUSTOM_NAME);
        return customName != null && customName.getContents() instanceof TranslatableContents translated
                ? translated.getKey() : "";
    }

    private static void fishingRodLore() {
        ItemStack rod = new ItemStack(Content.STEEL_EQUIPMENT.get("steel_fishing_rod"));
        List<Component> lore = rod.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines();
        check("steel_fishing_rod_description_removed", lore.isEmpty(), "lore lines=" + lore.size());
    }

    private static AnvilMenu menu(ServerPlayer actor) {
        return new AnvilMenu(0, actor.getInventory(), ContainerLevelAccess.NULL);
    }

    private static ServerPlayer fake(ServerLevel level) {
        String name = "DragonSteelRepair";
        ServerPlayer player = new ServerPlayer(level.getServer(), level,
                new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)), name),
                ClientInformation.createDefault());
        player.connection = new net.fabricmc.fabric.impl.event.interaction.FakePlayerPacketListener(player);
        player.setGameMode(GameType.SURVIVAL);
        return player;
    }

    private static void setXp(ServerPlayer player, int level) {
        player.experienceLevel = level;
        player.experienceProgress = 0;
        player.totalExperience = (int) AnvilExperience.pointsAtLevel(level);
    }

    private static void check(String name, boolean passed, String detail) {
        var result = new LinkedHashMap<String, Object>();
        result.put("name", name);
        result.put("passed", passed);
        result.put("detail", detail);
        CHECKS.add(result);
        if (!passed) FAILURES.add(name);
        System.out.println("GV2_DRAGON_STEEL_REPAIR_CHECK " + name + " " + (passed ? "PASS" : "FAIL") + " " + detail);
    }
}
