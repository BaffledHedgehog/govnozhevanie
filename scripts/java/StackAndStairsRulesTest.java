package dev.govnoshevanie2;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;

/** Bounded rules probe for bootstrap stack defaults. Recipe outputs are checked natively. */
public final class StackAndStairsRulesTest {
    private StackAndStairsRulesTest() {}

    public static void run() {
        expectStack("minecraft:ender_pearl", true);
        expectStack("govnoshevanie2:phantom_ender_pearl", true);
        expectStack("minecraft:snowball", true);
        expectStack("minecraft:spyglass", true);
        expectStack("govnoshevanie2:reacting_spyglass", true);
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

        System.out.println("StackAndStairsRulesTest PASS: requested item groups.");
    }

    private static void expectStack(String id, boolean expected) {
        var key = ResourceKey.create(Registries.ITEM, Identifier.parse(id));
        if (StackAndStairs.usesStackSize64(key) != expected) {
            throw new AssertionError("Unexpected stack policy for " + id);
        }
    }
}
