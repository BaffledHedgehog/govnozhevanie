package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import dev.govnoshevanie2.mixin.SkeletonWeaponGoalAccess;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.illager.Pillager;
import net.minecraft.world.entity.monster.illager.Vindicator;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.entity.monster.skeleton.Skeleton;
import net.minecraft.world.entity.monster.zombie.Drowned;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.Level;

import java.util.Optional;

/** Initial-spawn equipment scaling for a bounded set of vanilla humanoid mobs. */
public final class MobEquipmentScaling {
    private static final AttachmentType<Boolean> PROCESSED = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("distance_mob_equipment_processed"), Codec.BOOL);
    private static final AttachmentType<Integer> LEVEL_ROLL = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("distance_mob_level_roll"), Codec.INT);
    private static final AttachmentType<Double> INITIAL_DISTANCE = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("distance_mob_spawn_distance"), Codec.DOUBLE);

    private MobEquipmentScaling() {}

    /** Register persistent attachment types before any saved mob NBT is decoded. */
    public static void initialize() {}

    /** Capture the spawn location before movement; variant selection happens later in entity tracking. */
    public static void captureSpawnDistance(Entity entity) {
        if (!(entity instanceof Mob mob)) return;
        if (mob.level().dimension() != Level.OVERWORLD && mob.level().dimension() != Level.NETHER) return;
        AttachmentTarget attachments = (AttachmentTarget) mob;
        if (!attachments.hasAttached(INITIAL_DISTANCE)) {
            attachments.setAttached(INITIAL_DISTANCE,
                    MobDistanceCurve.horizontalDistance(mob.getX(), mob.getZ()));
        }
    }

    static boolean wasProcessed(Mob mob) {
        return Boolean.TRUE.equals(((AttachmentTarget) mob).getAttached(PROCESSED));
    }

    static Integer persistedLevelRoll(Mob mob) {
        return ((AttachmentTarget) mob).getAttached(LEVEL_ROLL);
    }

    static Double persistedSpawnDistance(Mob mob) {
        return ((AttachmentTarget) mob).getAttached(INITIAL_DISTANCE);
    }

    /** Called once before the newly tracked entity is paired with clients. */
    public static void initializeAtTracking(Entity entity) {
        if (!(entity instanceof Mob mob)) return;
        AttachmentTarget attachments = (AttachmentTarget) mob;
        // Skeleton goals are constructed before saved equipment is loaded. Refresh them on every
        // tracking start, including already-processed entities reloaded from disk.
        reassessVanillaSkeletonWeaponGoal(mob);
        if (Boolean.TRUE.equals(attachments.getAttached(PROCESSED))) return;
        // Persist negative decisions too: End mobs, unsupported families and custom variants do not reroll.
        attachments.setAttached(PROCESSED, true);
        if (!isSupported(mob) || isCustomVariant(mob)) return;
        if (mob.level().dimension() == Level.END) return;
        if (mob.level().dimension() != Level.OVERWORLD && mob.level().dimension() != Level.NETHER) return;

        double distance = attachments.hasAttached(INITIAL_DISTANCE)
                ? attachments.getAttached(INITIAL_DISTANCE)
                : MobDistanceCurve.horizontalDistance(mob.getX(), mob.getZ());
        if (distance == 0) return;
        var random = mob.getRandom();
        int levelRoll = random.nextInt(10_001);
        attachments.setAttached(LEVEL_ROLL, levelRoll);
        if (mob instanceof AbstractSkeleton skeleton
                && (skeleton.getMainHandItem().is(Items.BOW) || skeleton.getOffhandItem().is(Items.BOW))
                && random.nextFloat() < .60f) {
            ItemStack current = skeleton.getMainHandItem();
            if (!isSword(current) && !isAxe(current)) {
                // A converted ranged role always becomes real melee combat, even near origin.
                int tier = distance <= MobDistanceCurve.BARE_SKELETON_DISTANCE
                        ? 0 : equipmentTier(distance, random.nextFloat());
                skeleton.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(sword(tier)));
            }
            if (skeleton.getOffhandItem().is(Items.BOW)) skeleton.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
        }
        float armorChance = MobDistanceCurve.armorChance(distance);
        if (armorChance > 0) {
            int tier = equipmentTier(distance, random.nextFloat());
            if (supportsVisibleArmor(mob)) equipArmor(mob, tier, armorChance, random.nextFloat());
            upgradeMeleeWeapon(mob, tier, distance, random.nextFloat());
            enchantLoadout(mob, distance, levelRoll);
        }
        reassessVanillaSkeletonWeaponGoal(mob);
    }

    private static void reassessVanillaSkeletonWeaponGoal(Mob mob) {
        if (mob instanceof AbstractSkeleton skeleton
                && net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType())
                .getNamespace().equals("minecraft") && !isCustomVariant(mob)) {
            ((SkeletonWeaponGoalAccess) skeleton).gv2$reassessWeaponGoal();
        }
    }

    private static boolean isSupported(Mob mob) {
        if (!net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType())
                .getNamespace().equals("minecraft")) return false;
        // Illagers retain native weapon roles but do not render armor layers in their vanilla models.
        return mob instanceof Zombie || mob instanceof AbstractSkeleton || mob instanceof AbstractPiglin
                || mob instanceof Pillager || mob instanceof Vindicator;
    }

    private static boolean supportsVisibleArmor(Mob mob) {
        return mob instanceof Zombie || mob instanceof AbstractSkeleton || mob instanceof AbstractPiglin;
    }

    private static boolean isCustomVariant(Mob mob) {
        return PhaseleonZombie.isPhase(mob) || ResonantCreeper.isResonant(mob)
                || CrimsonWitherSkeleton.isCrimson(mob) || Ronin.isRonin(mob);
    }

    /** leather, chain, gold, copper and iron fill the approach to 10k; diamond/netherite follow. */
    private static int equipmentTier(double distance, float roll) {
        if (distance < MobDistanceCurve.IRON_ANCHOR) {
            double progress = MobDistanceCurve.armorChance(distance);
            int base = (int) Math.floor(progress * 4.999);
            int jitter = roll < .15f ? -1 : roll > .85f ? 1 : 0;
            return Math.max(0, Math.min(4, base + jitter));
        }
        double progress = Math.min(1, (distance - MobDistanceCurve.IRON_ANCHOR)
                / (MobDistanceCurve.NETHERITE_ANCHOR - MobDistanceCurve.IRON_ANCHOR));
        double netheriteChance = .95 * progress;
        if (roll < netheriteChance) return 6;
        double diamondChance = (1 - netheriteChance) * Math.min(.95, progress * 3.6);
        return roll < netheriteChance + diamondChance ? 5 : 4;
    }

    private static void equipArmor(Mob mob, int tier, float chance, float roll) {
        if (chance < 1 && roll >= chance) return;
        equipArmorPiece(mob, EquipmentSlot.HEAD, helmet(tier));
        equipArmorPiece(mob, EquipmentSlot.CHEST, chestplate(tier));
        equipArmorPiece(mob, EquipmentSlot.LEGS, leggings(tier));
        equipArmorPiece(mob, EquipmentSlot.FEET, boots(tier));
    }

    private static void equipArmorPiece(Mob mob, EquipmentSlot slot, net.minecraft.world.item.Item item) {
        ItemStack existing = mob.getItemBySlot(slot);
        int oldTier = armorItemTier(existing.getItem());
        if (oldTier > tierOf(item)) return;
        mob.setItemSlot(slot, new ItemStack(item));
    }

    private static int armorItemTier(net.minecraft.world.item.Item item) {
        if (item == Items.NETHERITE_HELMET || item == Items.NETHERITE_CHESTPLATE || item == Items.NETHERITE_LEGGINGS || item == Items.NETHERITE_BOOTS) return 6;
        if (item == Items.DIAMOND_HELMET || item == Items.DIAMOND_CHESTPLATE || item == Items.DIAMOND_LEGGINGS || item == Items.DIAMOND_BOOTS) return 5;
        if (item == Items.IRON_HELMET || item == Items.IRON_CHESTPLATE || item == Items.IRON_LEGGINGS || item == Items.IRON_BOOTS) return 4;
        if (item == Items.COPPER_HELMET || item == Items.COPPER_CHESTPLATE || item == Items.COPPER_LEGGINGS || item == Items.COPPER_BOOTS) return 3;
        if (item == Items.GOLDEN_HELMET || item == Items.GOLDEN_CHESTPLATE || item == Items.GOLDEN_LEGGINGS || item == Items.GOLDEN_BOOTS) return 2;
        if (item == Items.CHAINMAIL_HELMET || item == Items.CHAINMAIL_CHESTPLATE || item == Items.CHAINMAIL_LEGGINGS || item == Items.CHAINMAIL_BOOTS) return 1;
        if (item == Items.LEATHER_HELMET || item == Items.LEATHER_CHESTPLATE || item == Items.LEATHER_LEGGINGS || item == Items.LEATHER_BOOTS
                || item == Items.TURTLE_HELMET) return 0;
        return -1;
    }

    private static int tierOf(net.minecraft.world.item.Item item) {
        return armorItemTier(item);
    }

    private static void upgradeMeleeWeapon(Mob mob, int tier, double distance, float roll) {
        if (mob instanceof Drowned) return; // preserve the drowned's trident role and its vanilla projectile AI
        if (mob instanceof Skeleton) return; // the ordinary skeleton's 60% ranged/melee roll is handled separately
        ItemStack current = mob.getMainHandItem();
        if (mob instanceof Zombie) {
            if (distance > MobDistanceCurve.BARE_SKELETON_DISTANCE) {
                if (current.isEmpty() && roll < .60f) mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(sword(tier)));
                else if (isSword(current)) mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(sword(tier)));
                else if (isAxe(current)) mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(axe(tier)));
            }
            return;
        }
        if (mob instanceof AbstractSkeleton) {
            if (isSword(current))
                mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(sword(tier)));
            return;
        }
        // Piglins and vindicators retain their native sword/axe or crossbow roles.
        if (mob instanceof AbstractPiglin || mob instanceof Vindicator || mob instanceof Pillager) {
            if (isSword(current))
                mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(sword(tier)));
            else if (isAxe(current))
                mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(axe(tier)));
        }
    }

    private static boolean isSword(ItemStack item) {
        return item.is(Items.WOODEN_SWORD) || item.is(Items.STONE_SWORD) || item.is(Items.COPPER_SWORD)
                || item.is(Items.GOLDEN_SWORD) || item.is(Items.IRON_SWORD) || item.is(Items.DIAMOND_SWORD)
                || item.is(Items.NETHERITE_SWORD);
    }

    private static boolean isAxe(ItemStack item) {
        return item.is(Items.WOODEN_AXE) || item.is(Items.STONE_AXE) || item.is(Items.COPPER_AXE)
                || item.is(Items.GOLDEN_AXE) || item.is(Items.IRON_AXE) || item.is(Items.DIAMOND_AXE)
                || item.is(Items.NETHERITE_AXE);
    }

    private static net.minecraft.world.item.Item helmet(int tier) {
        return switch (tier) { case 0 -> Items.LEATHER_HELMET; case 1 -> Items.CHAINMAIL_HELMET; case 2 -> Items.GOLDEN_HELMET;
            case 3 -> Items.COPPER_HELMET; case 5 -> Items.DIAMOND_HELMET; case 6 -> Items.NETHERITE_HELMET; default -> Items.IRON_HELMET; };
    }
    private static net.minecraft.world.item.Item chestplate(int tier) {
        return switch (tier) { case 0 -> Items.LEATHER_CHESTPLATE; case 1 -> Items.CHAINMAIL_CHESTPLATE; case 2 -> Items.GOLDEN_CHESTPLATE;
            case 3 -> Items.COPPER_CHESTPLATE; case 5 -> Items.DIAMOND_CHESTPLATE; case 6 -> Items.NETHERITE_CHESTPLATE; default -> Items.IRON_CHESTPLATE; };
    }
    private static net.minecraft.world.item.Item leggings(int tier) {
        return switch (tier) { case 0 -> Items.LEATHER_LEGGINGS; case 1 -> Items.CHAINMAIL_LEGGINGS; case 2 -> Items.GOLDEN_LEGGINGS;
            case 3 -> Items.COPPER_LEGGINGS; case 5 -> Items.DIAMOND_LEGGINGS; case 6 -> Items.NETHERITE_LEGGINGS; default -> Items.IRON_LEGGINGS; };
    }
    private static net.minecraft.world.item.Item boots(int tier) {
        return switch (tier) { case 0 -> Items.LEATHER_BOOTS; case 1 -> Items.CHAINMAIL_BOOTS; case 2 -> Items.GOLDEN_BOOTS;
            case 3 -> Items.COPPER_BOOTS; case 5 -> Items.DIAMOND_BOOTS; case 6 -> Items.NETHERITE_BOOTS; default -> Items.IRON_BOOTS; };
    }
    private static net.minecraft.world.item.Item sword(int tier) {
        return switch (tier) { case 0 -> Items.WOODEN_SWORD; case 1 -> Items.STONE_SWORD; case 2 -> Items.GOLDEN_SWORD;
            case 3 -> Items.COPPER_SWORD; case 5 -> Items.DIAMOND_SWORD; case 6 -> Items.NETHERITE_SWORD; default -> Items.IRON_SWORD; };
    }
    private static net.minecraft.world.item.Item axe(int tier) {
        return switch (tier) { case 0 -> Items.WOODEN_AXE; case 1 -> Items.STONE_AXE; case 2 -> Items.GOLDEN_AXE;
            case 3 -> Items.COPPER_AXE; case 5 -> Items.DIAMOND_AXE; case 6 -> Items.NETHERITE_AXE; default -> Items.IRON_AXE; };
    }

    private static void enchantLoadout(Mob mob, double distance, int levelRoll) {
        int cost = MobDistanceCurve.enchantingTableLevel(distance);
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (slot != EquipmentSlot.HEAD && slot != EquipmentSlot.CHEST && slot != EquipmentSlot.LEGS
                    && slot != EquipmentSlot.FEET && slot != EquipmentSlot.MAINHAND && slot != EquipmentSlot.OFFHAND) continue;
            ItemStack stack = mob.getItemBySlot(slot);
            if (stack.isEmpty() || !isEnchantableMobEquipment(stack)) continue;
            ItemStack enchanted = EnchantmentHelper.enchantItem(mob.getRandom(), stack, cost,
                    mob.registryAccess(), Optional.empty());
            if (distance > MobDistanceCurve.IRON_ANCHOR) raiseSelectedEnchantmentLevels(enchanted, distance, levelRoll);
            mob.setItemSlot(slot, enchanted);
        }
    }

    private static boolean isEnchantableMobEquipment(ItemStack stack) {
        return isSword(stack) || isAxe(stack) || stack.is(Items.BOW) || stack.is(Items.CROSSBOW)
                || stack.is(Items.TRIDENT) || stack.is(Items.LEATHER_HELMET) || stack.is(Items.LEATHER_CHESTPLATE)
                || stack.is(Items.LEATHER_LEGGINGS) || stack.is(Items.LEATHER_BOOTS) || stack.is(Items.CHAINMAIL_HELMET)
                || stack.is(Items.CHAINMAIL_CHESTPLATE) || stack.is(Items.CHAINMAIL_LEGGINGS) || stack.is(Items.CHAINMAIL_BOOTS)
                || stack.is(Items.GOLDEN_HELMET) || stack.is(Items.GOLDEN_CHESTPLATE) || stack.is(Items.GOLDEN_LEGGINGS)
                || stack.is(Items.GOLDEN_BOOTS) || stack.is(Items.COPPER_HELMET) || stack.is(Items.COPPER_CHESTPLATE)
                || stack.is(Items.COPPER_LEGGINGS) || stack.is(Items.COPPER_BOOTS) || stack.is(Items.IRON_HELMET)
                || stack.is(Items.IRON_CHESTPLATE) || stack.is(Items.IRON_LEGGINGS) || stack.is(Items.IRON_BOOTS)
                || stack.is(Items.DIAMOND_HELMET) || stack.is(Items.DIAMOND_CHESTPLATE) || stack.is(Items.DIAMOND_LEGGINGS)
                || stack.is(Items.DIAMOND_BOOTS) || stack.is(Items.NETHERITE_HELMET) || stack.is(Items.NETHERITE_CHESTPLATE)
                || stack.is(Items.NETHERITE_LEGGINGS) || stack.is(Items.NETHERITE_BOOTS) || stack.is(Items.TURTLE_HELMET);
    }

    private static void raiseSelectedEnchantmentLevels(ItemStack stack, double distance, int levelRoll) {
        ItemEnchantments current = stack.get(DataComponents.ENCHANTMENTS);
        if (current == null || current.isEmpty()) return;
        ItemEnchantments.Mutable elevated = new ItemEnchantments.Mutable(current);
        for (var entry : current.entrySet()) {
            int level = MobDistanceCurve.enchantLevel(distance, entry.getKey().value().getMaxLevel(), levelRoll);
            if (entry.getKey().is(Enchantments.QUICK_CHARGE)) level = Math.min(4, level);
            if (entry.getKey().is(Enchantments.LOYALTY)) level = Math.min(3, level);
            elevated.set(entry.getKey(), level);
        }
        stack.set(DataComponents.ENCHANTMENTS, elevated.toImmutable());
    }

    /** Equipment factor is based on the gear actually equipped when XP is computed. */
    public static int scaleExperience(Mob mob, int base) {
        if (base <= 0 || !isSupported(mob) || mob.level().dimension() == Level.END || isCustomVariant(mob)) return base;
        double factor = 1;
        long enchantmentLevels = 0;
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack stack = mob.getItemBySlot(slot);
            if (stack.isEmpty()) continue;
            factor += itemGearValue(stack.getItem(), slot);
            ItemEnchantments enchantments = stack.get(DataComponents.ENCHANTMENTS);
            if (enchantments != null) for (var entry : enchantments.entrySet()) {
                int excess = entry.getIntValue() - entry.getKey().value().getMaxLevel();
                if (excess > 0) enchantmentLevels = Math.min(1_000_000L, enchantmentLevels + excess);
            }
        }
        factor += Math.min(1_000_000, enchantmentLevels) * .49;
        double scaled = base * factor;
        return scaled >= Integer.MAX_VALUE ? Integer.MAX_VALUE : Math.max(base, (int) Math.round(scaled));
    }

    private static double itemGearValue(net.minecraft.world.item.Item item, EquipmentSlot slot) {
        if (slot == EquipmentSlot.HEAD || slot == EquipmentSlot.CHEST || slot == EquipmentSlot.LEGS || slot == EquipmentSlot.FEET) {
            if (item == Items.NETHERITE_HELMET || item == Items.NETHERITE_CHESTPLATE || item == Items.NETHERITE_LEGGINGS || item == Items.NETHERITE_BOOTS) return 4.25;
            if (item == Items.DIAMOND_HELMET || item == Items.DIAMOND_CHESTPLATE || item == Items.DIAMOND_LEGGINGS || item == Items.DIAMOND_BOOTS) return 3.5;
            if (item == Items.IRON_HELMET || item == Items.IRON_CHESTPLATE || item == Items.IRON_LEGGINGS || item == Items.IRON_BOOTS) return 1;
            if (item == Items.COPPER_HELMET || item == Items.COPPER_CHESTPLATE || item == Items.COPPER_LEGGINGS || item == Items.COPPER_BOOTS) return 1.25;
            if (item == Items.CHAINMAIL_HELMET || item == Items.CHAINMAIL_CHESTPLATE || item == Items.CHAINMAIL_LEGGINGS || item == Items.CHAINMAIL_BOOTS) return .75;
            if (item == Items.LEATHER_HELMET || item == Items.LEATHER_CHESTPLATE || item == Items.LEATHER_LEGGINGS || item == Items.LEATHER_BOOTS) return .5;
            if (item == Items.GOLDEN_HELMET || item == Items.GOLDEN_CHESTPLATE || item == Items.GOLDEN_LEGGINGS || item == Items.GOLDEN_BOOTS) return .75;
            if (item == Items.TURTLE_HELMET) return .75;
        }
        if (slot == EquipmentSlot.MAINHAND) {
            if (item == Items.NETHERITE_SWORD || item == Items.NETHERITE_AXE) return 2;
            if (item == Items.DIAMOND_SWORD || item == Items.DIAMOND_AXE) return 1.5;
            if (item == Items.IRON_SWORD || item == Items.IRON_AXE || item == Items.COPPER_SWORD || item == Items.COPPER_AXE) return .75;
            if (item == Items.GOLDEN_SWORD || item == Items.GOLDEN_AXE || item == Items.STONE_SWORD || item == Items.STONE_AXE) return .5;
            if (item == Items.WOODEN_SWORD || item == Items.WOODEN_AXE) return .25;
        }
        return 0;
    }

    /** Chance to leave an item undamaged after vanilla has already selected it for a drop. */
    public static float undamagedDropChance(Mob mob, ItemStack item) {
        if (item.isEmpty() || !isSupported(mob) || mob.level().dimension() == Level.END || isCustomVariant(mob)) return 0;
        double chance = .05 + itemGearValue(item.getItem(), EquipmentSlot.MAINHAND) / 100.0;
        if (chance == .05) chance += itemGearValue(item.getItem(), EquipmentSlot.HEAD) / 100.0;
        ItemEnchantments enchantments = item.get(DataComponents.ENCHANTMENTS);
        if (enchantments != null) for (var entry : enchantments.entrySet())
            chance += Math.min(100_000, Math.max(0, entry.getIntValue())) / 200.0;
        return (float) Math.min(.90, chance);
    }

    public static boolean shouldLeaveUndamaged(Mob mob, ItemStack item) {
        float chance = undamagedDropChance(mob, item);
        return chance > 0 && mob.getRandom().nextFloat() < chance;
    }
}
