package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.triggers.CriteriaTriggers;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.GameType;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Short, console-only server probe for the anvil price mixin and discovery advancement semantics. */
public final class AnvilRecipeProbe implements ModInitializer {
    private record VanillaGate(String path, net.minecraft.world.item.Item ingredient) {}
    private static final List<VanillaGate> VANILLA_GATES = List.of(
            new VanillaGate("iron_block_from_raw_iron_block", Items.RAW_IRON_BLOCK),
            new VanillaGate("green_dye_from_ukraine", net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("yellow_dye"))),
            new VanillaGate("gold_block_from_raw_gold_block", Items.RAW_GOLD_BLOCK),
            new VanillaGate("copper_block_from_raw_copper_block", Items.RAW_COPPER_BLOCK),
            new VanillaGate("brown_dye_from_red_and_green", net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("red_dye"))),
            new VanillaGate("black_dye_from_rgb", net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("red_dye"))),
            new VanillaGate("black_dye_from_coal", Items.COAL),
            new VanillaGate("black_dye_from_cmy", net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("cyan_dye"))),
            new VanillaGate("black_dye_from_charcoal", Items.CHARCOAL),
            new VanillaGate("amethyst_shard_from_amethyst_block", Items.AMETHYST_BLOCK));
    private static final List<String> RESULTS = new ArrayList<>();
    private static int ticks;
    private static boolean complete;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> ServerTickEvents.END_SERVER_TICK.register(ticked -> {
            if (ticked != server || complete || ++ticks < 40) return;
            complete = true;
            run(server);
        }));
    }

    private static void run(MinecraftServer server) {
        try {
            ServerLevel level = server.overworld();
            if (Boolean.getBoolean("gv2.anvilWearOnly")) anvilWearChecks(level);
            else {
                anvilChecks(level);
                advancedArmorRepairs(level);
                anvilWearChecks(level);
                discoveryChecks(level);
            }
        } catch (Throwable failure) {
            failure.printStackTrace();
            check("probe_exception", false, failure.toString());
        } finally {
            String json = json();
            System.out.println("GV2_ANVIL_RECIPE_PROBE " + json);
            String output = System.getProperty("gv2.anvilRecipeOutput");
            if (output != null && !output.isBlank()) try {
                Path path = Path.of(output).toAbsolutePath().normalize();
                if (path.getParent() != null) Files.createDirectories(path.getParent());
                Files.writeString(path, json + System.lineSeparator(), StandardCharsets.UTF_8);
            } catch (Exception failure) { failure.printStackTrace(); }
        }
    }

    private static void advancedArmorRepairs(ServerLevel level) {
        var actor = fake(level, "ArmorRepairProbe"); actor.initInventoryMenu(); setXp(actor, 100, 0);
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        var context = new net.fabricmc.fabric.api.networking.v1.context.PacketContext() {
            @Override @SuppressWarnings("unchecked") public <T> T get(ReadKey<T> key) {
                if (key == REGISTRY_ACCESS) return (T) level.registryAccess();
                if (key == SERVER_INSTANCE) return (T) level.getServer();
                if (key == GAME_PROFILE) return (T) actor.getGameProfile();
                if (key == CONNECTION) return (T) connection;
                return null;
            }
            @Override public <T> void set(Key<T> key, T value) { }
        };
        var steel = new ItemStack(Content.STEEL_INGOT, 2);
        var clientSteel = eu.pb4.polymer.core.api.item.PolymerItemUtils.getPolymerItemStack(steel, context, level.registryAccess());
        for (var entry : Content.ADVANCED_ARMOR.entrySet()) {
            String id = "advanced_" + entry.getKey().name().toLowerCase(java.util.Locale.ROOT);
            var armor = new ItemStack(entry.getValue()); armor.setDamageValue(armor.getMaxDamage() / 4 * 2);
            armor.set(DataComponents.REPAIR_COST, 41);
            var settings = new AdvancedArmor.Settings(32, 123, 456);
            armor.set(Content.ADVANCED_ARMOR_SETTINGS, settings);
            var nativeMenu = menu(actor); nativeMenu.getSlot(0).set(armor); nativeMenu.getSlot(1).set(steel.copy());
            var expected = nativeMenu.getSlot(2).getItem();
            check(id + "_server_steel_preview", !expected.isEmpty() && expected.getDamageValue() == 0
                    && nativeMenu.getCost() > 39 && settings.equals(expected.get(Content.ADVANCED_ARMOR_SETTINGS)), "repair preserves settings and unlimited cost");
            var clientArmor = eu.pb4.polymer.core.api.item.PolymerItemUtils.getPolymerItemStack(armor, context, level.registryAccess());
            var genericArmor = eu.pb4.polymer.core.api.item.PolymerItemUtils.getPolymerItemStack(armor, null, level.registryAccess());
            check(id + "_contextless_material_preview", genericArmor.get(DataComponents.REPAIRABLE).isValidRepairItem(clientSteel),
                    "generic Polymer preview without a recipient still maps custom repair materials");
            check(id + "_client_steel_material", clientArmor.get(DataComponents.REPAIRABLE).isValidRepairItem(clientSteel),
                    "Polymer repair material must accept actual steel carrier");
            check(id + "_client_durability_model", clientArmor.getMaxDamage() == armor.getMaxDamage()
                    && clientArmor.get(DataComponents.ITEM_MODEL).equals(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(entry.getValue())), "inventory model and durability survive projection");
            var predicted = menu(actor); predicted.getSlot(0).set(clientArmor); predicted.getSlot(1).set(clientSteel.copy());
            check(id + "_projected_native_anvil", predicted.getSlot(2).hasItem()
                    && predicted.getSlot(2).getItem().getDamageValue() == expected.getDamageValue(), "native anvil computes same damage from projected inputs");
            double xpBefore = AnvilExperience.available(actor); long xpPrice = price(nativeMenu);
            nativeMenu.clicked(2, 0, ContainerInput.PICKUP, actor);
            check(id + "_server_pickup", nativeMenu.getCarried().is(entry.getValue())
                    && nativeMenu.getCarried().getDamageValue() == 0
                    && settings.equals(nativeMenu.getCarried().get(Content.ADVANCED_ARMOR_SETTINGS))
                    && !nativeMenu.getSlot(0).hasItem() && !nativeMenu.getSlot(1).hasItem(), "native pickup preserves custom armor and settings, consuming exactly two steel");
            check(id + "_server_xp_once", Math.abs(xpBefore - AnvilExperience.available(actor) - xpPrice) < .01,
                    "unlimited high-cost repair charges exact absolute XP once");
            var reject = menu(actor); reject.getSlot(0).set(armor.copy()); reject.getSlot(1).set(new ItemStack(Items.IRON_INGOT));
            check(id + "_server_iron_rejected", !reject.getSlot(2).hasItem(), "client carrier does not authorize actual iron on server");
        }
    }

    private static void anvilChecks(ServerLevel level) {
        ServerPlayer player = fake(level, "AnvilRecipeProbe");
        player.initInventoryMenu();
        player.setGameMode(GameType.SURVIVAL);

        AnvilMenu rename = menu(player);
        ItemStack named = new ItemStack(Items.IRON_SWORD);
        named.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("Old"));
        rename.getSlot(0).set(named);
        rename.setItemName("New");
        check("rename_free_at_level_zero", rename.getSlot(2).hasItem()
                && price(rename) == 0 && AnvilExperience.canPay(player, price(rename)), "rename output/price");
        check("free_rename_native_cost_zero_with_exact_tooltip", rename.getCost() == 0
                && hasPriceTooltip(rename.getSlot(2).getItem(), 0), "native=" + rename.getCost()
                + ",tooltip=" + rename.getSlot(2).getItem().get(DataComponents.LORE));
        rename.clicked(2, 0, ContainerInput.PICKUP, player);
        check("rename_taken_without_xp", player.experienceLevel == 0 && rename.getCarried().has(DataComponents.CUSTOM_NAME)
                && rename.getCarried().get(DataComponents.CUSTOM_NAME).getString().equals("New"), "rename pickup");
        int cursorCount = rename.getCarried().getCount();
        rename.clicked(2, 0, ContainerInput.PICKUP, player);
        check("repeat_pickup_no_duplicate", rename.getCarried().getCount() == cursorCount, "second pickup duplicated output");

        AnvilMenu unchanged = menu(player);
        ItemStack sameName = new ItemStack(Items.IRON_SWORD);
        sameName.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("Same"));
        unchanged.getSlot(0).set(sameName);
        unchanged.setItemName("Same");
        check("unchanged_name_has_no_output", !unchanged.getSlot(2).hasItem(), "same-name result slot nonempty");

        AnvilMenu combinedRename = menu(player);
        ItemStack damaged = new ItemStack(Items.IRON_SWORD);
        damaged.setDamageValue(100);
        combinedRename.getSlot(0).set(damaged);
        combinedRename.getSlot(1).set(new ItemStack(Items.IRON_INGOT));
        combinedRename.setItemName("Repaired");
        long combined = price(combinedRename);
        ItemStack combinedOutput = combinedRename.getSlot(2).getItem();
        check("combined_rename_free_contribution", combinedOutput.has(DataComponents.CUSTOM_NAME)
                && combined > 0 && combined == AnvilExperience.pointsAtLevel(1), "combined price=" + combined);

        AnvilMenu levelTen = menu(player);
        ItemStack ten = new ItemStack(Items.IRON_SWORD);
        ten.setDamageValue(100);
        ten.set(DataComponents.REPAIR_COST, 9);
        levelTen.getSlot(0).set(ten);
        levelTen.getSlot(1).set(new ItemStack(Items.IRON_INGOT));
        long tenPrice = price(levelTen);
        check("native_level_ten_cost_160", levelTen.getSlot(2).hasItem()
                && tenPrice == AnvilExperience.pointsAtLevel(10), "price=" + tenPrice);
        setXp(player, 9, 24f / 25f);
        check("159_points_rejected", !levelTen.getSlot(2).mayPickup(player), "159-point player allowed");
        setXp(player, 10, 0);
        levelTen.clicked(2, 0, ContainerInput.PICKUP, player);
        check("160_points_charged_exactly", player.experienceLevel == 0 && AnvilExperience.available(player) < .001
                && levelTen.getCarried().is(Items.IRON_SWORD), "post-payment level="+player.experienceLevel
                +",progress="+player.experienceProgress+",cursor="+levelTen.getCarried());

        AnvilMenu highLevel = menu(player);
        ItemStack high = new ItemStack(Items.IRON_SWORD);
        high.setDamageValue(100);
        high.set(DataComponents.REPAIR_COST, 9);
        highLevel.getSlot(0).set(high);
        highLevel.getSlot(1).set(new ItemStack(Items.IRON_INGOT));
        setXp(player, 100, .5f);
        float oldProgress = player.experienceProgress;
        int next = player.getXpNeededForNextLevel();
        highLevel.clicked(2, 0, ContainerInput.PICKUP, player);
        check("same_absolute_charge_at_high_level", player.experienceLevel == 100
                && Math.abs(player.experienceProgress - (oldProgress - 160f / next)) < .0001f,
                "progress=" + player.experienceProgress + " expected=" + (oldProgress - 160f / next));

        AnvilMenu expensive = menu(player);
        ItemStack costly = new ItemStack(Items.IRON_SWORD);
        ItemLore costlyOriginalLore = costly.getOrDefault(DataComponents.LORE, ItemLore.EMPTY);
        costly.setDamageValue(100);
        costly.set(DataComponents.REPAIR_COST, 100);
        expensive.getSlot(0).set(costly);
        expensive.getSlot(1).set(new ItemStack(Items.IRON_INGOT));
        long expensivePrice = price(expensive);
        check("over_40_result_and_native_cost", expensive.getSlot(2).hasItem()
                && expensive.getCost() > 39 && expensivePrice == AnvilExperience.pointsAtLevel(expensive.getCost())
                && hasPriceTooltip(expensive.getSlot(2).getItem(), expensivePrice),
                "price=" + expensivePrice + ", clientCost=" + expensive.getCost());
        setXp(player, 0, 0);
        check("over_40_insufficient_rejected", !expensive.getSlot(2).mayPickup(player), "zero XP allowed");
        expensive.clicked(2, 0, ContainerInput.PICKUP, player);
        check("over_40_rejected_take_keeps_inputs_and_xp", expensive.getCarried().isEmpty()
                && expensive.getSlot(0).getItem().is(Items.IRON_SWORD)
                && expensive.getSlot(1).getItem().is(Items.IRON_INGOT)
                && AnvilExperience.available(player) == 0,
                "cursor=" + expensive.getCarried() + ",inputs=" + expensive.getSlot(0).getItem()
                        + "/" + expensive.getSlot(1).getItem());
        setXp(player, 1000, 0);
        double beforeExpensivePayment = AnvilExperience.available(player);
        expensive.clicked(2, 0, ContainerInput.PICKUP, player);
        check("over_40_full_points_charged_and_inputs_consumed",
                expensive.getCarried().is(Items.IRON_SWORD)
                        && expensive.getSlot(0).getItem().isEmpty()
                        && expensive.getSlot(1).getItem().isEmpty()
                        && Math.abs(beforeExpensivePayment - AnvilExperience.available(player) - expensivePrice) < .01,
                "price=" + expensivePrice + ", remaining=" + AnvilExperience.available(player)
                        + ", left=" + expensive.getSlot(0).getItem() + ", right=" + expensive.getSlot(1).getItem());
        check("normal_take_does_not_persist_preview_lore",
                expensive.getCarried().getOrDefault(DataComponents.LORE, ItemLore.EMPTY).equals(costlyOriginalLore),
                "cursor lore=" + expensive.getCarried().get(DataComponents.LORE)
                        + ",original=" + costlyOriginalLore);
        long once = price(expensive);
        check("price_stable_without_input_change", price(expensive) == once, "price changed");

        ServerPlayer shiftPlayer = fake(level, "AnvilPreviewLoreShift");
        shiftPlayer.initInventoryMenu();
        setXp(shiftPlayer, 100, 0);
        AnvilMenu shift = menu(shiftPlayer);
        ItemStack shiftInput = new ItemStack(Items.IRON_SWORD);
        shiftInput.setDamageValue(100);
        shiftInput.set(DataComponents.REPAIR_COST, 41);
        shift.getSlot(0).set(shiftInput);
        shift.getSlot(1).set(new ItemStack(Items.IRON_INGOT));
        check("shift_preview_has_exact_price", shift.getCost() > 39
                && hasPriceTooltip(shift.getSlot(2).getItem(), price(shift)), "cost=" + shift.getCost());
        shift.clicked(2, 0, ContainerInput.QUICK_MOVE, shiftPlayer);
        int shiftedSwords = 0;
        boolean shiftedLore = false;
        for (int i = 0; i < shiftPlayer.getInventory().getContainerSize(); i++) {
            ItemStack stack = shiftPlayer.getInventory().getItem(i);
            if (stack.is(Items.IRON_SWORD)) {
                shiftedSwords += stack.getCount();
                shiftedLore |= hasAnyPriceTooltip(stack);
            }
        }
        check("shift_take_no_lore_no_loss_or_duplicate", shiftedSwords == 1 && !shiftedLore
                && shift.getSlot(0).getItem().isEmpty() && shift.getSlot(1).getItem().isEmpty(),
                "swords=" + shiftedSwords + ",lore=" + shiftedLore + ",inputs="
                        + shift.getSlot(0).getItem() + "/" + shift.getSlot(1).getItem());

        var enchantments = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        var protection = enchantments.getOrThrow(net.minecraft.world.item.enchantment.Enchantments.PROTECTION);
        AnvilMenu helmets = menu(player);
        ItemStack leftHelmet = new ItemStack(Items.NETHERITE_HELMET);
        leftHelmet.enchant(protection, 1000);
        MobGearEnchantments.markCrafted(leftHelmet);
        ItemStack rightHelmet = new ItemStack(Items.NETHERITE_HELMET);
        rightHelmet.enchant(protection, 1000);
        MobGearEnchantments.markCrafted(rightHelmet);
        helmets.getSlot(0).set(leftHelmet);
        helmets.getSlot(1).set(rightHelmet);
        setXp(player, 130, 0);
        long helmetPrice = price(helmets);
        double helmetBalance = AnvilExperience.available(player);
        check("two_level_1000_helmets_compute_over_130_levels", helmets.getSlot(2).hasItem()
                && helmets.getSlot(0).getItem().getCount() == 1 && helmets.getSlot(1).getItem().getCount() == 1
                && helmets.getCost() > 130 && helmetPrice > helmetBalance
                && hasPriceTooltip(helmets.getSlot(2).getItem(), helmetPrice),
                "costLevels=" + helmets.getCost() + ",price=" + helmetPrice + ",balance=" + helmetBalance);
        helmets.clicked(2, 0, ContainerInput.PICKUP, player);
        check("level_130_unaffordable_helmets_reject_without_consumption", helmets.getCarried().isEmpty()
                && helmets.getSlot(0).getItem().is(Items.NETHERITE_HELMET)
                && helmets.getSlot(0).getItem().getCount() == 1
                && helmets.getSlot(1).getItem().is(Items.NETHERITE_HELMET)
                && helmets.getSlot(1).getItem().getCount() == 1
                && AnvilExperience.available(player) == helmetBalance,
                "cursor=" + helmets.getCarried() + ",inputs=" + helmets.getSlot(0).getItem()
                        + "/" + helmets.getSlot(1).getItem() + ",xp=" + AnvilExperience.available(player));

        ServerPlayer boundaryPlayer = fake(level, "AnvilShortCostBoundary");
        boundaryPlayer.initInventoryMenu();
        setXp(boundaryPlayer, 130, 0);
        AnvilMenu boundary = menu(boundaryPlayer);
        ItemStack boundaryInput = new ItemStack(Items.IRON_SWORD);
        boundaryInput.setDamageValue(100);
        boundaryInput.set(DataComponents.REPAIR_COST, 32_768);
        boundary.getSlot(0).set(boundaryInput);
        boundary.getSlot(1).set(new ItemStack(Items.IRON_INGOT));
        long boundaryPrice = price(boundary);
        double boundaryBalance = AnvilExperience.available(boundaryPlayer);
        check("wire_cost_over_short_unaffordable_projects_zero", boundary.getCost() == 0
                && boundary.getSlot(2).hasItem() && boundaryPrice > boundaryBalance
                && hasPriceTooltip(boundary.getSlot(2).getItem(), boundaryPrice),
                "wire=" + boundary.getCost() + ",price=" + boundaryPrice + ",balance=" + boundaryBalance);
        boundary.clicked(2, 0, ContainerInput.PICKUP, boundaryPlayer);
        check("wire_cost_over_short_unaffordable_take_is_rejected", boundary.getCarried().isEmpty()
                && boundary.getSlot(0).getItem().getCount() == 1
                && boundary.getSlot(1).getItem().getCount() == 1,
                "cursor=" + boundary.getCarried() + ",inputs=" + boundary.getSlot(0).getItem()
                        + "/" + boundary.getSlot(1).getItem());
        setXp(boundaryPlayer, 32_770, 0);
        boundary.broadcastChanges();
        check("wire_cost_over_short_affordable_projects_max_short",
                boundary.getCost() == Short.MAX_VALUE && boundary.getSlot(2).mayPickup(boundaryPlayer),
                "wire=" + boundary.getCost() + ",nativePrice=" + boundaryPrice);
        double boundaryBefore = AnvilExperience.available(boundaryPlayer);
        boundary.clicked(2, 0, ContainerInput.PICKUP, boundaryPlayer);
        check("wire_cost_projection_still_charges_full_point_price",
                boundary.getCarried().is(Items.IRON_SWORD)
                        && Math.abs(boundaryBefore - AnvilExperience.available(boundaryPlayer) - boundaryPrice) < .01,
                "price=" + boundaryPrice + ",remaining=" + AnvilExperience.available(boundaryPlayer)
                        + ",cursor=" + boundary.getCarried());
    }

    static String stackedInputChecks(ServerLevel level) {
        RESULTS.clear();
        ServerPlayer player = fake(level, "StackedAnvil");
        player.initInventoryMenu();
        var enchantments = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        for (boolean shift : new boolean[]{false, true}) {
            player.getInventory().clearContent(); setXp(player, 100, 0);
            AnvilMenu menu = menu(player);
            var books = new ItemStack(Items.ENCHANTED_BOOK, 5);
            books.enchant(enchantments.getOrThrow(net.minecraft.world.item.enchantment.Enchantments.MENDING), 1);
            menu.getSlot(0).set(new ItemStack(Items.IRON_PICKAXE));
            menu.getSlot(1).set(books);
            check("five_books_one_result_"+shift, menu.getSlot(2).getItem().getCount()==1, "single output");
            menu.clicked(2, 0, shift ? ContainerInput.QUICK_MOVE : ContainerInput.PICKUP, player);
            check("consume_exactly_one_book_"+shift, menu.getSlot(1).getItem().getCount()==4,
                    "right slot="+menu.getSlot(1).getItem());
            check("consume_single_tool_"+shift, menu.getSlot(0).getItem().isEmpty(), "left input consumed");
            int outputs = shift ? player.getInventory().countItem(Items.IRON_PICKAXE) : menu.getCarried().getCount();
            check("single_output_conservation_"+shift, outputs==1, "outputs="+outputs);
        }
        setXp(player, 100, 0);
        AnvilMenu books = menu(player);
        var left = new ItemStack(Items.ENCHANTED_BOOK, 5);
        left.enchant(enchantments.getOrThrow(net.minecraft.world.item.enchantment.Enchantments.MENDING), 1);
        var right = new ItemStack(Items.ENCHANTED_BOOK, 5);
        right.enchant(enchantments.getOrThrow(net.minecraft.world.item.enchantment.Enchantments.UNBREAKING), 3);
        books.getSlot(0).set(left);books.getSlot(1).set(right);
        check("combine_stacked_books_single_result",books.getSlot(2).getItem().getCount()==1,"single combined book");
        books.clicked(2,0,ContainerInput.PICKUP,player);
        check("combine_books_retains_both_remainders",books.getSlot(0).getItem().getCount()==4
                && books.getSlot(1).getItem().getCount()==4 && books.getCarried().getCount()==1,"five + five consumes one pair");
        AnvilMenu rename = menu(player);
        rename.getSlot(0).set(new ItemStack(Items.ENCHANTED_BOOK,5));rename.setItemName("Stack");
        rename.clicked(2,0,ContainerInput.PICKUP,player);
        check("rename_stacked_books_keeps_whole_stack",rename.getCarried().getCount()==5
                && rename.getSlot(0).getItem().isEmpty(),"rename does not split a stack");
        AnvilMenu repair = menu(player);setXp(player,100,0);
        var tool = new ItemStack(Items.IRON_SWORD);tool.setDamageValue(200);
        repair.getSlot(0).set(tool);repair.getSlot(1).set(new ItemStack(Items.IRON_INGOT,5));
        repair.clicked(2,0,ContainerInput.PICKUP,player);
        check("repair_consumes_native_material_count",repair.getCarried().getDamageValue()==0
                && repair.getSlot(1).getItem().getCount()==1,"four repair materials consumed, one retained");
        return json();
    }

    private static void discoveryChecks(ServerLevel level) {
        ServerPlayer discovery = fake(level, "AnvilRecipeProbeDiscovery");
        discovery.initInventoryMenu();
        var advancement = advancement(discovery, "recipes/vanilla/black_dye_from_cmy");
        ResourceKey<Recipe<?>> recipe = recipe("vanilla/black_dye_from_cmy");
        check("any_one_cmy_ingredient_starts_locked", !discovery.getRecipeBook().contains(recipe), "recipe initially unlocked");
        ItemStack cyan = new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("cyan_dye")));
        discovery.getInventory().add(cyan);
        CriteriaTriggers.INVENTORY_CHANGED.trigger(discovery, discovery.getInventory(), discovery.getInventory().getItem(0));
        check("one_of_multiple_ingredients_unlocks", discovery.getAdvancements().getOrStartProgress(advancement).isDone()
                && discovery.getRecipeBook().contains(recipe), "one ingredient failed OR criterion");

        ServerPlayer unrelated = fake(level, "AnvilRecipeProbeUnrelated");
        unrelated.initInventoryMenu();
        ItemStack dirt = new ItemStack(Items.DIRT);
        unrelated.getInventory().add(dirt);
        CriteriaTriggers.INVENTORY_CHANGED.trigger(unrelated, unrelated.getInventory(), dirt);
        var noIngredientAdvancement = advancement(unrelated, "recipes/vanilla/black_dye_from_cmy");
        check("unrelated_item_leaves_recipe_locked", !unrelated.getAdvancements().getOrStartProgress(noIngredientAdvancement).isDone()
                && !unrelated.getRecipeBook().contains(recipe), "unrelated item unlocked recipe");

        for (VanillaGate gate : VANILLA_GATES) {
            ServerPlayer held = fake(level, "AnvilRecipeProbeHeld_" + gate.path());
            held.initInventoryMenu();
            ((AttachmentTarget) held).setAttached(StoryRecipeMigration.MIGRATED, true);
            ItemStack ingredient = new ItemStack(gate.ingredient());
            held.getInventory().add(ingredient);
            StoryRecipeMigration.migrateOnce(held);
            var gateAdvancement = advancement(held, "recipes/vanilla/" + gate.path());
            check("legacy_hold_relearns_" + gate.path(), gateAdvancement != null
                    && held.getAdvancements().getOrStartProgress(gateAdvancement).isDone()
                    && held.getRecipeBook().contains(recipe("vanilla/" + gate.path())),
                    "held ingredient did not complete and reward recipe");
        }

        ServerPlayer legacy = fake(level, "AnvilRecipeProbeLegacy");
        legacy.initInventoryMenu();
        StoryRecipeMigration.migrateOnce(legacy);
        check("book_gated_scanner_starts_locked", !legacy.getRecipeBook().contains(recipe("cartographic_scanner")), "scanner unlocked");
        ItemStack scannerBook = new ItemStack(Items.KNOWLEDGE_BOOK);
        scannerBook.set(DataComponents.RECIPES, List.of(recipe("cartographic_scanner")));
        legacy.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, scannerBook);
        Items.KNOWLEDGE_BOOK.use(level, legacy, net.minecraft.world.InteractionHand.MAIN_HAND);
        check("scanner_book_unlocks_only_scanner", legacy.getRecipeBook().contains(recipe("cartographic_scanner"))
                && !legacy.getRecipeBook().contains(recipe("mechanism_heart")), "scanner book membership");
    }

    private static void anvilWearChecks(ServerLevel level) {
        BlockPos spawn = level.getRespawnData().pos();
        BlockPos pos = null;
        for (int dy = 4; dy <= 24; dy++) {
            BlockPos candidate = spawn.offset(3, dy, 3);
            if (level.getBlockState(candidate).isAir()) { pos = candidate; break; }
        }
        check("anvil_wear_fixture_available", pos != null, "no air block in bounded spawn column");
        if (pos == null) return;

        var oldState = level.getBlockState(pos);
        try {
            level.setBlock(pos, Blocks.ANVIL.defaultBlockState(), 3);
            ServerPlayer renamer = fake(level, "AnvilRenameWear");
            renamer.initInventoryMenu();
            renamer.setGameMode(GameType.SURVIVAL);
            AnvilMenu rename = menu(renamer, level, pos);
            ItemStack stack = new ItemStack(Items.PAPER, 5);
            stack.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("Old"));
            rename.getSlot(0).set(stack);
            rename.setItemName("New");
            check("stacked_rename_output_keeps_count", rename.getSlot(2).getItem().getCount() == 5,
                    "output=" + rename.getSlot(2).getItem());
            seedDamageRoll(renamer);
            rename.clicked(2, 0, ContainerInput.PICKUP, renamer);
            check("pure_rename_does_not_damage_anvil", level.getBlockState(pos).is(Blocks.ANVIL)
                    && rename.getCarried().getCount() == 5, "state=" + level.getBlockState(pos)
                    + ",count=" + rename.getCarried().getCount());

            level.setBlock(pos, Blocks.ANVIL.defaultBlockState(), 3);
            ServerPlayer repairer = fake(level, "AnvilRepairWear");
            repairer.initInventoryMenu();
            repairer.setGameMode(GameType.SURVIVAL);
            setXp(repairer, 100, 0);
            AnvilMenu repair = menu(repairer, level, pos);
            ItemStack damaged = new ItemStack(Items.IRON_SWORD);
            damaged.setDamageValue(100);
            repair.getSlot(0).set(damaged);
            repair.getSlot(1).set(new ItemStack(Items.IRON_INGOT));
            seedDamageRoll(repairer);
            repair.clicked(2, 0, ContainerInput.PICKUP, repairer);
            check("repair_keeps_vanilla_anvil_damage", !level.getBlockState(pos).is(Blocks.ANVIL),
                    "state=" + level.getBlockState(pos));

            level.setBlock(pos, Blocks.ANVIL.defaultBlockState(), 3);
            ServerPlayer enchanter = fake(level, "AnvilEnchantWear");
            enchanter.initInventoryMenu();
            enchanter.setGameMode(GameType.SURVIVAL);
            setXp(enchanter, 100, 0);
            AnvilMenu enchant = menu(enchanter, level, pos);
            var enchantments = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
            ItemStack book = new ItemStack(Items.ENCHANTED_BOOK);
            book.enchant(enchantments.getOrThrow(net.minecraft.world.item.enchantment.Enchantments.MENDING), 1);
            enchant.getSlot(0).set(new ItemStack(Items.IRON_PICKAXE));
            enchant.getSlot(1).set(book);
            seedDamageRoll(enchanter);
            enchant.clicked(2, 0, ContainerInput.PICKUP, enchanter);
            check("enchant_keeps_vanilla_anvil_damage", !level.getBlockState(pos).is(Blocks.ANVIL),
                    "state=" + level.getBlockState(pos));
        } finally {
            level.setBlock(pos, oldState, 3);
        }
    }

    private static void seedDamageRoll(ServerPlayer player) {
        for (long seed = 0; seed < 10000; seed++) {
            player.getRandom().setSeed(seed);
            if (player.getRandom().nextFloat() < .12f) {
                player.getRandom().setSeed(seed);
                return;
            }
        }
        throw new AssertionError("could not find deterministic anvil damage seed");
    }

    private static AnvilMenu menu(ServerPlayer player) {
        return new AnvilMenu(0, player.getInventory(), ContainerLevelAccess.NULL);
    }

    private static AnvilMenu menu(ServerPlayer player, ServerLevel level, BlockPos pos) {
        return new AnvilMenu(0, player.getInventory(), ContainerLevelAccess.create(level, pos));
    }

    private static long price(AnvilMenu menu) { return ((AnvilExperience.Menu) menu).experiencePrice(); }

    private static boolean hasPriceTooltip(ItemStack stack, long price) {
        if (stack.get(DataComponents.LORE) == null) return false;
        return stack.get(DataComponents.LORE).lines().stream().anyMatch(line ->
                line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents translated
                        && translated.getKey().equals("text.govnoshevanie2.anvil.xp_cost")
                        && translated.getArgs().length == 1
                        && translated.getArgs()[0] instanceof Number value && value.longValue() == price);
    }

    private static boolean hasAnyPriceTooltip(ItemStack stack) {
        if (stack.get(DataComponents.LORE) == null) return false;
        return stack.get(DataComponents.LORE).lines().stream().anyMatch(line ->
                line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents translated
                        && translated.getKey().equals("text.govnoshevanie2.anvil.xp_cost"));
    }

    private static void setXp(ServerPlayer player, int level, float progress) {
        player.experienceLevel = level;
        player.experienceProgress = progress;
        player.totalExperience = (int) Math.min(Integer.MAX_VALUE,
                AnvilExperience.pointsAtLevel(level) + (double) progress * player.getXpNeededForNextLevel());
    }

    private static ServerPlayer fake(ServerLevel level, String name) {
        var profile = new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)),
                name.substring(0, Math.min(16, name.length())));
        ProbeActors.create(level, profile).discard();
        ServerPlayer player = new ServerPlayer(level.getServer(), level, profile,
                net.minecraft.server.level.ClientInformation.createDefault());
        player.connection = new net.fabricmc.fabric.impl.event.interaction.FakePlayerPacketListener(player);
        player.setGameMode(GameType.SURVIVAL);
        return player;
    }

    private static AdvancementHolder advancement(ServerPlayer player, String path) {
        return player.level().getServer().getAdvancements().get(Govnoshevanie2.id(path));
    }

    private static ResourceKey<Recipe<?>> recipe(String path) {
        return ResourceKey.create(Registries.RECIPE, Govnoshevanie2.id(path));
    }

    private static void check(String name, boolean passed, String detail) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("name", name);
        value.put("passed", passed);
        value.put("detail", detail);
        RESULTS.add(object(value));
        System.out.println("GV2_ANVIL_RECIPE_CHECK " + name + " " + (passed ? "PASS" : "FAIL") + " " + detail);
    }

    private static String json() {
        long failed = RESULTS.stream().filter(value -> value.contains("\"passed\":false")).count();
        return "{\"passed\":" + (failed == 0) + ",\"checks\":[" + String.join(",", RESULTS) + "]}";
    }

    private static String object(Map<String, Object> values) {
        return "{\"name\":\"" + escape(values.get("name").toString()) + "\",\"passed\":" + values.get("passed")
                + ",\"detail\":\"" + escape(values.get("detail").toString()) + "\"}";
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r");
    }
}
