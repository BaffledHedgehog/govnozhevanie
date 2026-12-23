package dev.govnoshevanie2;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import java.util.List;
import java.util.function.BiConsumer;

/** Native API probes for virtual enchantment levels; no saved item mutation is expected. */
public final class ArtifactEnchantingChecks {
    private ArtifactEnchantingChecks() {}

    public static void check(ServerPlayer player, BiConsumer<Boolean,String> require) {
        ItemStack oldMain = player.getMainHandItem();
        ItemStack oldHead = player.getItemBySlot(EquipmentSlot.HEAD);
        ItemStack sword = enchanted(player, Items.DIAMOND_SWORD, Enchantments.SHARPNESS, 1);
        ItemStack helmet = enchanted(player, Items.DIAMOND_HELMET, Enchantments.PROTECTION, 1);
        ItemStack fortuneTool = enchanted(player, Items.DIAMOND_PICKAXE, Enchantments.FORTUNE, 1);
        ItemStack sharpBefore = sword.copy();
        ItemStack armorBefore = helmet.copy();
        ItemStack fortuneBefore = fortuneTool.copy();
        try {
            ArtifactPassives.refresh(player, List.of(artifact("enchantment_strength", .5)), true);
            player.setItemSlot(EquipmentSlot.MAINHAND, sword);
            player.setItemSlot(EquipmentSlot.HEAD, helmet);
            ArtifactEnchanting.refresh(player);

            var sharp = player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS);
            int directBonus = 0;
            player.getRandom().setSeed(781244L);
            for (int i = 0; i < 512; i++) if (EnchantmentHelper.getItemEnchantmentLevel(sharp, sword) == 2) directBonus++;
            require.accept(directBonus > 190 && directBonus < 322,
                    "native direct enchantment reads apply fractional sharpness levels (count=" + directBonus + ")");

            var protection = player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.PROTECTION);
            int armorBonus = 0;
            player.getRandom().setSeed(998173L);
            for (int i = 0; i < 512; i++) if (EnchantmentHelper.getEnchantmentLevel(protection, player) == 2) armorBonus++;
            require.accept(armorBonus > 190 && armorBonus < 322,
                    "native equipped-enchantment iteration applies fractional armor levels (count=" + armorBonus + ")");

            player.setItemSlot(EquipmentSlot.MAINHAND, fortuneTool);
            ArtifactEnchanting.refresh(player);
            var fortune = player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.FORTUNE);
            int fortuneBonus = 0;
            player.getRandom().setSeed(412889L);
            for (int i = 0; i < 512; i++) if (EnchantmentHelper.getItemEnchantmentLevel(fortune, fortuneTool) == 2) fortuneBonus++;
            require.accept(fortuneBonus > 190 && fortuneBonus < 322,
                    "native Fortune level reads use virtual strength (count=" + fortuneBonus + ")");

            ItemStack projectileCopy = sword.copy();
            int copiedBonus = 0;
            player.getRandom().setSeed(892311L);
            for (int i = 0; i < 512; i++) if (ArtifactEnchanting.withOwner(player,
                    () -> EnchantmentHelper.getItemEnchantmentLevel(sharp, projectileCopy)) == 2) copiedBonus++;
            require.accept(copiedBonus > 190 && copiedBonus < 322,
                    "scoped owner context applies virtual levels to copied projectile stacks (count=" + copiedBonus + ")");

            ItemStack efficiencyTool = enchanted(player, Items.DIAMOND_PICKAXE, Enchantments.EFFICIENCY, 1);
            player.setItemSlot(EquipmentSlot.MAINHAND, efficiencyTool);
            ArtifactPassives.refresh(player, List.of(), false);
            ArtifactEnchanting.refresh(player);
            double nativeMiningEfficiency = player.getAttributeValue(Attributes.MINING_EFFICIENCY);
            ArtifactPassives.refresh(player, List.of(artifact("enchantment_strength", .5)), true);
            double halfStrengthEfficiency = player.getAttributeValue(Attributes.MINING_EFFICIENCY);
            ArtifactPassives.refresh(player, List.of(artifact("enchantment_strength", 1.5)), true);
            double higherStrengthEfficiency = player.getAttributeValue(Attributes.MINING_EFFICIENCY);
            require.accept(halfStrengthEfficiency > nativeMiningEfficiency
                            && higherStrengthEfficiency > halfStrengthEfficiency,
                    "enchantment strength refresh interpolates native Efficiency attributes when only the bag value changes");
            ArtifactPassives.refresh(player, List.of(), false);
            require.accept(Math.abs(player.getAttributeValue(Attributes.MINING_EFFICIENCY) - nativeMiningEfficiency) < 1.0e-8,
                    "removing enchantment strength restores the unboosted native Efficiency modifier");

            require.accept(ItemStack.isSameItemSameComponents(sharpBefore, sword)
                            && ItemStack.isSameItemSameComponents(armorBefore, helmet)
                            && ItemStack.isSameItemSameComponents(fortuneBefore, fortuneTool),
                    "virtual enchantment reads leave native item components unchanged");
            multishot(player, require);
        } finally {
            player.setItemSlot(EquipmentSlot.MAINHAND, oldMain);
            player.setItemSlot(EquipmentSlot.HEAD, oldHead);
            ArtifactEnchanting.refresh(player);
            ArtifactPassives.refresh(player, List.of(), false);
            ArtifactEnchanting.refresh(player);
        }
    }

    private static void multishot(ServerPlayer player, BiConsumer<Boolean,String> require) {
        var registry = player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        var multishot = registry.getOrThrow(Enchantments.MULTISHOT);
        ArtifactPassives.refresh(player, List.of(), false);
        for (int level : new int[]{1, 2, 10, 1000}) {
            ItemStack crossbow = enchanted(player, Items.CROSSBOW, Enchantments.MULTISHOT, level);
            ItemStack before = crossbow.copy();
            player.setItemSlot(EquipmentSlot.MAINHAND, crossbow);
            ArtifactEnchanting.refresh(player);
            float spread = EnchantmentHelper.processProjectileSpread(player.level(), crossbow, player, 0);
            int count = EnchantmentHelper.processProjectileCount(player.level(), crossbow, player, 1);
            require.accept(Math.abs(spread - 10) < 1e-6 && count == 2 * level + 1,
                    "native Multishot " + level + " keeps the level-one 20-degree cone while increasing count to " + count);
            require.accept(ItemStack.isSameItemSameComponents(before, crossbow),
                    "native Multishot spread reads do not rewrite stored levels");
        }

        // A separate enchantment's spread remains fully effective; do not globally clamp the final cone.
        var original = multishot.value();
        var reduction = new net.minecraft.world.item.enchantment.Enchantment(
                original.description(), original.definition(), original.exclusiveSet(),
                net.minecraft.core.component.DataComponentMap.builder().set(
                        net.minecraft.world.item.enchantment.EnchantmentEffectComponents.PROJECTILE_SPREAD,
                        List.of(new net.minecraft.world.item.enchantment.ConditionalEffect<net.minecraft.world.item.enchantment.effects.EnchantmentValueEffect>(
                                new net.minecraft.world.item.enchantment.effects.AddValue(
                                        net.minecraft.world.item.enchantment.LevelBasedValue.perLevel(-3, -1)),
                                java.util.Optional.empty()))).build());
        ItemStack combined = enchanted(player, Items.CROSSBOW, Enchantments.MULTISHOT, 1000);
        EnchantmentHelper.updateEnchantments(combined, mutable -> mutable.set(net.minecraft.core.Holder.direct(reduction), 4));
        player.setItemSlot(EquipmentSlot.MAINHAND, combined);
        ArtifactEnchanting.refresh(player);
        require.accept(Math.abs(EnchantmentHelper.processProjectileSpread(player.level(), combined, player, 2) - 6) < 1e-6,
                "other native projectile_spread effects and caller base compose with fixed Multishot contribution");

        ItemStack fractional = enchanted(player, Items.CROSSBOW, Enchantments.MULTISHOT, 1);
        player.setItemSlot(EquipmentSlot.MAINHAND, fractional);
        ArtifactPassives.refresh(player, List.of(artifact("enchantment_strength", .5)), true);
        ArtifactEnchanting.refresh(player);
        player.getRandom().setSeed(819452L);
        int extraPairs = 0;
        for (int i = 0; i < 512; i++) {
            int count = EnchantmentHelper.processProjectileCount(player.level(), fractional, player, 1);
            if (count == 5) extraPairs++;
            require.accept((count == 3 || count == 5)
                            && Math.abs(EnchantmentHelper.processProjectileSpread(player.level(), fractional, player, 0) - 10) < 1e-6,
                    "fractional enchantment strength adds arrows without widening the native cone");
        }
        require.accept(extraPairs > 190 && extraPairs < 322,
                "fractional enchantment strength retains its half-level native Multishot count distribution (count=" + extraPairs + ")");
        ArtifactPassives.refresh(player, List.of(), false);
        require.accept(EnchantmentHelper.processProjectileSpread(player.level(), new ItemStack(Items.CROSSBOW), player, 2) == 2,
                "unenchanted crossbow keeps the supplied spread unchanged");
    }

    private static ItemStack enchanted(ServerPlayer player, net.minecraft.world.item.Item item,
                                        net.minecraft.resources.ResourceKey<net.minecraft.world.item.enchantment.Enchantment> key, int level) {
        ItemStack stack = new ItemStack(item);
        var enchantment = player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key);
        EnchantmentHelper.updateEnchantments(stack, mutable -> mutable.set(enchantment, level));
        return stack;
    }

    private static ItemStack artifact(String id, double value) {
        ItemStack stack = ArtifactItems.create(4, 1741);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> {
            var tag = root.getCompoundOrEmpty("gv2_passive_artifact").copy();
            tag.putInt("substats", 2);
            tag.putString("stat_0", id); tag.putDouble("base_0", value);
            tag.putBoolean("relative_0", false);
            tag.putString("stat_1", "max_health"); tag.putDouble("base_1", 0);
            tag.putBoolean("relative_1", false);
            tag.putString("stat_2", "protection"); tag.putDouble("base_2", 0);
            tag.putBoolean("relative_2", false);
            root.put("gv2_passive_artifact", tag);
        });
        ArtifactItems.refresh(stack);
        return stack;
    }
}
