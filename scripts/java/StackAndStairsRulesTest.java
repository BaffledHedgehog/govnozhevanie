package dev.govnoshevanie2;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;

/** Bounded rules probe for bootstrap stack defaults and shared stair recipe outputs. */
public final class StackAndStairsRulesTest {
    private StackAndStairsRulesTest() {}

    public static void run() {
        expectStack("minecraft:ender_pearl", true);
        expectStack("govnoshevanie2:phantom_ender_pearl", true);
        expectStack("minecraft:snowball", true);
        expectStack("minecraft:blue_egg", true);
        expectStack("minecraft:oak_chest_boat", true);
        expectStack("minecraft:bamboo_raft", true);
        expectStack("minecraft:bamboo_chest_raft", true);
        expectStack("minecraft:bucket", true);
        expectStack("minecraft:water_bucket", true);
        expectStack("minecraft:potion", true);
        expectStack("minecraft:splash_potion", true);
        expectStack("minecraft:lingering_potion", true);
        expectStack("minecraft:copper_horse_armor", true);
        expectStack("minecraft:diamond_horse_armor", true);
        expectStack("minecraft:iron_nautilus_armor", true);
        expectStack("minecraft:diamond_nautilus_armor", true);
        expectStack("minecraft:wolf_armor", false);
        expectStack("minecraft:ominous_bottle", true);
        expectStack("minecraft:dark_oak_hanging_sign", true);
        expectStack("minecraft:enchanted_book", true);
        expectStack("minecraft:diamond_sword", false);

        var fourStairs = new ItemStackTemplate(Items.OAK_STAIRS, 4);
        if (StackAndStairs.stairsCraftingResult(fourStairs).count() != 8) {
            throw new AssertionError("Crafting stairs output was not doubled");
        }
        if (StackAndStairs.stairsCraftingResult(new ItemStackTemplate(Items.OAK_STAIRS, 1)).count() != 1
                || StackAndStairs.stairsCraftingResult(new ItemStackTemplate(Items.OAK_PLANKS, 4)).count() != 4) {
            throw new AssertionError("Nonmatching result count changed");
        }
        System.out.println("StackAndStairsRulesTest PASS: requested item groups and crafting result boundaries.");
    }

    private static void expectStack(String id, boolean expected) {
        var key = ResourceKey.create(Registries.ITEM, Identifier.parse(id));
        if (StackAndStairs.usesStackSize64(key) != expected) {
            throw new AssertionError("Unexpected stack policy for " + id);
        }
    }
}
