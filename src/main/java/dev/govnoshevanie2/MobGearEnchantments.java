package dev.govnoshevanie2;

import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;

/** Provenance and exact migration helpers for distance-scaled mob gear enchantments. */
final class MobGearEnchantments {
    private static final String MARKER = "govnoshevanie2:mob_gear";
    private static final String DISTANCE = "distance";
    private static final String CURVE = "curve";

    private MobGearEnchantments() {}

    static int level(Holder<Enchantment> enchant, double distance, int roll) {
        int level = MobDistanceCurve.enchantLevel(distance, enchant.value().getMaxLevel(), roll);
        if (enchant.is(net.minecraft.world.item.enchantment.Enchantments.QUICK_CHARGE)) level = Math.min(4, level);
        if (enchant.is(net.minecraft.world.item.enchantment.Enchantments.LOYALTY)) level = Math.min(3, level);
        return level;
    }

    /** The exact curve used by releases before the linear rebalance. */
    static int legacyLevel(double distance, int vanillaMaximum, int roll) {
        int boundedRoll = Math.max(0, Math.min(10_000, roll));
        if (distance <= 10_000.0) return vanillaMaximum;
        int at50k = vanillaMaximum + 5 + (4 * boundedRoll) / 10_001;
        int at100k = 20 + (11 * boundedRoll) / 10_001;
        int at1m = 1_000 + (19_000 * boundedRoll) / 10_000;
        if (distance <= 50_000.0) {
            return interpolate(vanillaMaximum, at50k, (distance - 10_000.0) / 40_000.0);
        }
        if (distance <= 100_000.0) {
            return interpolate(at50k, at100k, (distance - 50_000.0) / 50_000.0);
        }
        if (distance <= 1_000_000.0) {
            return interpolate(at100k, at1m, (distance - 100_000.0) / 900_000.0);
        }
        return interpolate(at1m, 1_000_000, (distance - 1_000_000.0) / 29_000_000.0);
    }

    private static int interpolate(int from, int to, double progress) {
        return (int) Math.round(from + (to - from) * Math.max(0, Math.min(1, progress)));
    }

    /** Inverts the former curve's average-roll anchors for provenance recovery on legacy loot. */
    static double inferLegacyDistance(int level, int vanillaMaximum) {
        double at10k = vanillaMaximum;
        double at50k = vanillaMaximum + 5.0 + 15_000.0 / 10_001.0;
        double at100k = 20.0 + 50_000.0 / 10_001.0;
        double at1m = 1_000.0 + 95_005_000.0 / 10_001.0;
        if (between(level, at10k, at50k)) return invert(level, at10k, at50k, 10_000.0, 50_000.0);
        if (between(level, at50k, at100k)) return invert(level, at50k, at100k, 50_000.0, 100_000.0);
        if (between(level, at100k, at1m)) return invert(level, at100k, at1m, 100_000.0, 1_000_000.0);
        if (level < at10k) return 10_000.0;
        double progress = (level - at1m) / (1_000_000.0 - at1m);
        return 1_000_000.0 + Math.max(0.0, Math.min(1.0, progress)) * 29_000_000.0;
    }

    private static boolean between(double value, double from, double to) {
        return value >= Math.min(from, to) && value <= Math.max(from, to);
    }

    private static double invert(double value, double fromLevel, double toLevel, double fromDistance, double toDistance) {
        if (fromLevel == toLevel) return fromDistance;
        double progress = (value - fromLevel) / (toLevel - fromLevel);
        return fromDistance + Math.max(0.0, Math.min(1.0, progress)) * (toDistance - fromDistance);
    }

    static double originDistance(ItemStack stack) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        CompoundTag marker = tag.getCompound(MARKER).orElse(null);
        return marker == null ? Double.NaN : marker.getDouble(DISTANCE).orElse(Double.NaN);
    }

    static boolean isCurrent(ItemStack stack) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        CompoundTag marker = tag.getCompound(MARKER).orElse(null);
        return marker != null && marker.getInt(CURVE).orElse(0) >= 2;
    }

    static void mark(ItemStack stack, double distance) {
        mark(stack, distance, false);
    }

    static void markEstimated(ItemStack stack, double distance) {
        mark(stack, distance, true);
    }

    private static void mark(ItemStack stack, double distance, boolean estimated) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            CompoundTag marker = tag.getCompoundOrEmpty(MARKER);
            marker.putDouble(DISTANCE, distance);
            marker.putInt(CURVE, 2);
            if (estimated) marker.putBoolean("estimated", true); else marker.remove("estimated");
            tag.put(MARKER, marker);
        });
    }

    /** Changes only enchantments whose current level proves they came from the legacy curve. */
    static boolean rescaleGenerated(ItemStack stack, double distance, int roll) {
        if (stack.isEmpty() || isCurrent(stack)) return false;
        ItemEnchantments current = stack.get(DataComponents.ENCHANTMENTS);
        if (current == null || current.isEmpty()) return false;
        ItemEnchantments.Mutable updated = new ItemEnchantments.Mutable(current);
        boolean changed = false;
        for (var entry : current.entrySet()) {
            Holder<Enchantment> enchant = entry.getKey();
            int oldLevel = legacyLevel(distance, enchant.value().getMaxLevel(), roll);
            if (entry.getIntValue() != oldLevel) continue;
            updated.set(enchant, level(enchant, distance, roll));
            changed = true;
        }
        if (changed) {
            stack.set(DataComponents.ENCHANTMENTS, updated.toImmutable());
            mark(stack, distance);
        }
        return changed;
    }
}
