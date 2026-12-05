package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.level.GameType;
import java.nio.file.*;
import java.util.*;

/** Native anvil merging, compatibility, stored books, pickup and persistent high levels. */
public final class AnvilEnchantLevelProbe implements ModInitializer {
    final List<String> checks = new ArrayList<>();
    ServerPlayer player;
    ServerLevel world;
    Holder<Enchantment> sharpness, smite, unbreaking, protection;

    @Override public void onInitialize() { ServerLifecycleEvents.SERVER_STARTED.register(server -> {
        String error = "";
        try {
            world = server.overworld();
            var profile = new GameProfile(UUID.randomUUID(), "GV2AnvilLevels");
            ProbeActors.create(world, profile);
            player = new ServerPlayer(server, world, profile, ClientInformation.createDefault());
            new ProbePackets(player); player.initInventoryMenu(); player.setGameMode(GameType.SURVIVAL);
            var registry = world.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
            sharpness = registry.getOrThrow(Enchantments.SHARPNESS);
            smite = registry.getOrThrow(Enchantments.SMITE);
            unbreaking = registry.getOrThrow(Enchantments.UNBREAKING);
            protection = registry.getOrThrow(Enchantments.PROTECTION);
            run();
        } catch (Throwable failure) { failure.printStackTrace(); error = failure.toString(); }
        finally { if (player != null) player.discard(); }
        try { Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), new Gson().toJson(
                Map.of("status", error.isEmpty() ? "PASS" : "FAIL", "checks", checks, "error", error))); }
        catch (Exception failure) { throw new RuntimeException(failure); }
    }); }

    ItemStack enchanted(Item item, Holder<Enchantment> enchant, int level) {
        var stack = new ItemStack(item);
        var builder = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY); builder.set(enchant, level);
        EnchantmentHelper.setEnchantments(stack, builder.toImmutable());
        // Current loot must not be interpreted as unmarked gear from the obsolete distance curve.
        MobGearEnchantments.mark(stack, 30_000_000);
        return stack;
    }
    AnvilMenu menu(ItemStack left, ItemStack right) {
        var menu = new AnvilMenu(42, player.getInventory(), ContainerLevelAccess.NULL);
        menu.getSlot(0).set(left); menu.getSlot(1).set(right);
        return menu;
    }
    void require(boolean value, String label) {
        if (!value) throw new AssertionError(label);
        checks.add(label);
    }
    ItemStack merge(ItemStack left, ItemStack right, Holder<Enchantment> enchant, int expected, String label) {
        var result = menu(left, right).getSlot(2).getItem();
        int actual = EnchantmentHelper.getEnchantmentsForCrafting(result).getLevel(enchant);
        require(!result.isEmpty() && actual == expected, label + " (" + actual + ")");
        return result;
    }
    void run() {
        for (int[] levels : new int[][]{{1000,200},{200,1000},{1000,1000},{1,1000},{1000,1},{4,4},{5,5}}) {
            int expected = levels[0] == 4 ? 5 : Math.max(levels[0], levels[1]);
            for (var right : List.of(Items.NETHERITE_SWORD, Items.ENCHANTED_BOOK)) {
                merge(enchanted(Items.NETHERITE_SWORD, sharpness, levels[0]), enchanted(right, sharpness, levels[1]),
                        sharpness, expected, "sword + " + right + " " + levels[0] + "+" + levels[1]);
            }
        }
        var first = merge(new ItemStack(Items.NETHERITE_SWORD), enchanted(Items.ENCHANTED_BOOK, sharpness, 1000),
                sharpness, 1000, "first application preserves overleveled book");
        require(MobGearEnchantments.isCurrent(first) && Double.isNaN(MobGearEnchantments.originDistance(first))
                        && !LegacyLootEnchantments.repair(first),
                "new high-level result is current without fabricated mob provenance or repeated migration");
        merge(enchanted(Items.ENCHANTED_BOOK, sharpness, 200), enchanted(Items.ENCHANTED_BOOK, sharpness, 1000),
                sharpness, 1000, "stored book + book preserves 1000");
        var compatible = merge(enchanted(Items.NETHERITE_SWORD, sharpness, 1000), enchanted(Items.ENCHANTED_BOOK, unbreaking, 3),
                sharpness, 1000, "unrelated compatible enchantment preserves high level");
        require(EnchantmentHelper.getItemEnchantmentLevel(unbreaking, compatible) == 3, "compatible enchantment also applied");
        require(!menu(enchanted(Items.NETHERITE_SWORD, sharpness, 1000), enchanted(Items.ENCHANTED_BOOK, smite, 200)).getSlot(2).hasItem(),
                "conflicting sharpness and smite still rejected");
        require(!menu(new ItemStack(Items.NETHERITE_SWORD), enchanted(Items.ENCHANTED_BOOK, protection, 1000)).getSlot(2).hasItem(),
                "inapplicable armor enchantment still rejected on sword");
        merge(enchanted(Content.ADVANCED_ARMOR.get(EquipmentSlot.HEAD), protection, 7), enchanted(Items.ENCHANTED_BOOK, protection, 7),
                protection, 8, "advanced armor retains doubled natural limit 7+7=8");
        merge(enchanted(Content.ADVANCED_ARMOR.get(EquipmentSlot.HEAD), protection, 8), enchanted(Items.ENCHANTED_BOOK, protection, 8),
                protection, 8, "advanced armor natural limit remains 8");
        merge(new ItemStack(Items.NETHERITE_HELMET), enchanted(Items.ENCHANTED_BOOK, protection, 8),
                protection, 8, "ordinary armor preserves existing book level above natural limit");

        var left = enchanted(Items.NETHERITE_SWORD, sharpness, 1000);
        left.setDamageValue(150); left.set(DataComponents.CUSTOM_NAME, Component.literal("High sword"));
        var books = enchanted(Items.ENCHANTED_BOOK, sharpness, 200); books.setCount(5);
        var menu = menu(left, books);
        menu.setItemName("High sword"); // The native client sends the existing name on opening the input.
        player.experienceLevel = 10_000; player.experienceProgress = 0;
        double before = AnvilExperience.available(player);
        long price = ((AnvilExperience.Menu) menu).experiencePrice();
        require(price > 0 && menu.getSlot(2).mayPickup(player), "high-level result has payable XP price");
        menu.clicked(2, 0, ContainerInput.PICKUP, player);
        var taken = menu.getCarried();
        require(taken.getCount() == 1 && EnchantmentHelper.getItemEnchantmentLevel(sharpness, taken) == 1000,
                "native pickup retains authoritative level 1000");
        require(menu.getSlot(0).getItem().isEmpty() && menu.getSlot(1).getItem().getCount() == 4,
                "native pickup consumes one sword and one of five books");
        require(Math.abs(before - AnvilExperience.available(player) - price) < 1,
                "native pickup charges calculated absolute XP once");
        require(taken.getDamageValue() == 150 && taken.getHoverName().getString().equals("High sword") && MobGearEnchantments.isCurrent(taken),
                "damage, name and current loot provenance preserved");
        var ops = world.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var restored = ItemStack.CODEC.parse(ops, ItemStack.CODEC.encodeStart(ops, taken).getOrThrow()).getOrThrow();
        require(EnchantmentHelper.getItemEnchantmentLevel(sharpness, restored) == 1000, "native item codec retains level 1000");
        menu.clicked(2, 0, ContainerInput.PICKUP, player);
        require(menu.getCarried().getCount() == 1 && menu.getSlot(1).getItem().getCount() == 4,
                "second output pickup cannot duplicate result or consume another book");

        var old = new ItemStack(Items.NETHERITE_SWORD); old.enchant(sharpness, 1000); old.setDamageValue(150);
        var repairedOld = menu(old, new ItemStack(Items.NETHERITE_INGOT));
        require(EnchantmentHelper.getItemEnchantmentLevel(sharpness, repairedOld.getSlot(0).getItem()) == 28
                        && EnchantmentHelper.getItemEnchantmentLevel(sharpness, repairedOld.getSlot(2).getItem()) == 28,
                "obsolete unmarked loot is still migrated once before computing anvil result");
    }
}
