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
import net.minecraft.world.entity.monster.zombie.Drowned;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.util.RandomSource;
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
    private static final AttachmentType<Boolean> VARIANT_EQUIPMENT = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("variant_mob_equipment_processed"), Codec.BOOL);
    private static final AttachmentType<Boolean> ENCHANTMENT_REBALANCE_V2 = AttachmentRegistry.createPersistent(
            Govnoshevanie2.id("distance_mob_enchantment_rebalance_v2"), Codec.BOOL);

    private static final Item[][] MATERIAL_TOOLS = {
            {Items.WOODEN_SWORD, Items.WOODEN_AXE, Items.WOODEN_PICKAXE, Items.WOODEN_SHOVEL, Items.WOODEN_HOE, Items.WOODEN_SPEAR},
            {Items.STONE_SWORD, Items.STONE_AXE, Items.STONE_PICKAXE, Items.STONE_SHOVEL, Items.STONE_HOE, Items.STONE_SPEAR},
            {Items.GOLDEN_SWORD, Items.GOLDEN_AXE, Items.GOLDEN_PICKAXE, Items.GOLDEN_SHOVEL, Items.GOLDEN_HOE, Items.GOLDEN_SPEAR},
            {Items.COPPER_SWORD, Items.COPPER_AXE, Items.COPPER_PICKAXE, Items.COPPER_SHOVEL, Items.COPPER_HOE, Items.COPPER_SPEAR},
            {Items.IRON_SWORD, Items.IRON_AXE, Items.IRON_PICKAXE, Items.IRON_SHOVEL, Items.IRON_HOE, Items.IRON_SPEAR},
            {Items.DIAMOND_SWORD, Items.DIAMOND_AXE, Items.DIAMOND_PICKAXE, Items.DIAMOND_SHOVEL, Items.DIAMOND_HOE, Items.DIAMOND_SPEAR},
            {Items.NETHERITE_SWORD, Items.NETHERITE_AXE, Items.NETHERITE_PICKAXE, Items.NETHERITE_SHOVEL, Items.NETHERITE_HOE, Items.NETHERITE_SPEAR}
    };
    private static final Item[] OTHER_TOOLS = {Items.SHEARS, Items.FISHING_ROD, Items.FLINT_AND_STEEL,
            Items.BRUSH, Items.CARROT_ON_A_STICK, Items.WARPED_FUNGUS_ON_A_STICK, Items.SPYGLASS, Items.TRIDENT};
    private static final java.util.Map<Item, Integer> TOOL_TIERS = toolTiers();

    private static java.util.Map<Item, Integer> toolTiers() {
        var tiers = new java.util.IdentityHashMap<Item, Integer>();
        for (int tier = 0; tier < MATERIAL_TOOLS.length; tier++)
            for (Item item : MATERIAL_TOOLS[tier]) tiers.put(item, tier);
        for (Item item : OTHER_TOOLS) tiers.put(item, item == Items.TRIDENT ? 5 : 0);
        return java.util.Collections.unmodifiableMap(tiers);
    }

    static Item meleeTool(int tier, RandomSource random) {
        // Preserve the material progression: miscellaneous tools remain an occasional alternative.
        if (random.nextInt(10) == 0) return OTHER_TOOLS[random.nextInt(OTHER_TOOLS.length)];
        Item[] pool = MATERIAL_TOOLS[Math.clamp(tier, 0, MATERIAL_TOOLS.length - 1)];
        return pool[random.nextInt(pool.length)];
    }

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
        boolean equippedVariant = PhaseleonZombie.isPhase(mob) || CrimsonWitherSkeleton.isCrimson(mob);
        boolean migrateVariant = equippedVariant && !Boolean.TRUE.equals(attachments.getAttached(VARIANT_EQUIPMENT));
        if (Boolean.TRUE.equals(attachments.getAttached(PROCESSED))) {
            if (!Boolean.TRUE.equals(attachments.getAttached(ENCHANTMENT_REBALANCE_V2))) {
                migrateExistingEnchantments(mob);
                attachments.setAttached(ENCHANTMENT_REBALANCE_V2, true);
            }
            if (!migrateVariant) return;
        }
        if (equippedVariant) attachments.setAttached(VARIANT_EQUIPMENT, true);
        // Persist negative decisions too: End mobs, unsupported families and custom variants do not reroll.
        attachments.setAttached(PROCESSED, true);
        if (!isSupported(mob) || (isCustomVariant(mob) && !equippedVariant)) return;
        if (mob.level().dimension() == Level.END) return;
        if (mob.level().dimension() != Level.OVERWORLD && mob.level().dimension() != Level.NETHER) return;

        double distance;
        if (attachments.hasAttached(INITIAL_DISTANCE)) {
            distance = attachments.getAttached(INITIAL_DISTANCE);
        } else {
            distance = MobDistanceCurve.horizontalDistance(mob.getX(), mob.getZ());
            attachments.setAttached(INITIAL_DISTANCE, distance);
        }
        var random = mob.getRandom();
        int levelRoll = random.nextInt(10_001);
        attachments.setAttached(LEVEL_ROLL, levelRoll);
        attachments.setAttached(ENCHANTMENT_REBALANCE_V2, true);
        boolean assignedMelee = false;
        if (distance>0 && mob instanceof AbstractSkeleton skeleton
                && (skeleton.getMainHandItem().is(Items.BOW) || skeleton.getOffhandItem().is(Items.BOW))
                && random.nextFloat() < .60f) {
            ItemStack current = skeleton.getMainHandItem();
            if (!TOOL_TIERS.containsKey(current.getItem())) {
                // A converted ranged role always becomes real melee combat, even near origin.
                int tier = distance <= MobDistanceCurve.BARE_SKELETON_DISTANCE
                        ? 0 : equipmentTier(distance, random.nextFloat());
                skeleton.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(meleeTool(tier, random)));
            }
            if (skeleton.getOffhandItem().is(Items.BOW)) skeleton.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
            assignedMelee = true;
        }
        double armorDistance=MobDistanceCurve.armorDistance(distance);
        float armorChance = MobDistanceCurve.armorChance(distance);
        if (armorChance > 0 || MobDistanceCurve.rareOverenchant(levelRoll)) {
            int tier = equipmentTier(distance, random.nextFloat());
            if (supportsVisibleArmor(mob)) equipArmor(mob,
                    MobDistanceCurve.armorSpreadTier(equipmentTier(armorDistance,random.nextFloat()),random.nextFloat()),armorChance,random.nextFloat());
            if (distance>MobDistanceCurve.BARE_SKELETON_DISTANCE&&!assignedMelee) upgradeMeleeWeapon(mob, tier, distance, random.nextFloat());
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
                || CrimsonWitherSkeleton.isCrimson(mob) || Ronin.isRonin(mob)
                || NetherRoofMobs.isRoofMob(mob);
    }

    /** leather, chain, gold, copper and iron fill the approach to 10k; diamond/netherite follow. */
    private static int equipmentTier(double distance, float roll) {
        if (distance < MobDistanceCurve.IRON_ANCHOR) {
            double progress = MobDistanceCurve.armorMaterialProgress(distance);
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
        boolean mixed=mob.getRandom().nextFloat()<.40f;
        equipArmorPiece(mob, EquipmentSlot.HEAD, helmet(mixed?MobDistanceCurve.armorPieceTier(tier,mob.getRandom().nextFloat()):tier));
        equipArmorPiece(mob, EquipmentSlot.CHEST, chestplate(mixed?MobDistanceCurve.armorPieceTier(tier,mob.getRandom().nextFloat()):tier));
        equipArmorPiece(mob, EquipmentSlot.LEGS, leggings(mixed?MobDistanceCurve.armorPieceTier(tier,mob.getRandom().nextFloat()):tier));
        equipArmorPiece(mob, EquipmentSlot.FEET, boots(mixed?MobDistanceCurve.armorPieceTier(tier,mob.getRandom().nextFloat()):tier));
    }

    /** Reuses the native gear tiers, while allowing every wearable mod item in stand slots. */
    static void equipNexusArmorStand(net.minecraft.world.entity.decoration.ArmorStand stand, RandomSource random) {
        int tier = random.nextInt(7);
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST,
                EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            if (random.nextInt(5) == 0) continue;
            var candidates = new java.util.ArrayList<Item>();
            for (Item item : net.minecraft.core.registries.BuiltInRegistries.ITEM) {
                var equippable = item.components().get(net.minecraft.core.component.DataComponents.EQUIPPABLE);
                if (equippable != null && equippable.slot() == slot
                        && equippable.canBeEquippedBy(stand.getType().builtInRegistryHolder())) candidates.add(item);
            }
            Item base = switch (slot) {
                case HEAD -> helmet(tier); case CHEST -> chestplate(tier);
                case LEGS -> leggings(tier); default -> boots(tier);
            };
            stand.setItemSlot(slot, new ItemStack(!candidates.isEmpty() && random.nextBoolean()
                    ? candidates.get(random.nextInt(candidates.size())) : base));
        }
        if (random.nextBoolean()) stand.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(meleeTool(tier, random)));
        if (random.nextInt(4) == 0) stand.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
    }

    private static void equipArmorPiece(Mob mob, EquipmentSlot slot, net.minecraft.world.item.Item item) {
        ItemStack existing = mob.getItemBySlot(slot);
        int oldTier = armorItemTier(existing.getItem());
        if (oldTier >= tierOf(item)) return;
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
        if (CrimsonWitherSkeleton.isCrimson(mob)) return; // Keep the boss's requested netherite sword.
        // Keep real ranged roles; do not give a bow/crossbow to an AI that only punches.
        ItemStack current = mob.getMainHandItem();
        if (mob instanceof Pillager || current.is(Items.BOW) || current.is(Items.CROSSBOW)
                || mob.getOffhandItem().is(Items.BOW) || mob.getOffhandItem().is(Items.CROSSBOW)) return;
        if (mob instanceof Drowned && current.is(Items.TRIDENT)) return;
        if (mob instanceof Zombie && distance <= MobDistanceCurve.BARE_SKELETON_DISTANCE) return;
        boolean giveToEmptyHand = mob instanceof Zombie && current.isEmpty() && roll < .60f;
        if (giveToEmptyHand || TOOL_TIERS.containsKey(current.getItem()))
            mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(meleeTool(tier, mob.getRandom())));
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
    private static void enchantLoadout(Mob mob, double distance, int levelRoll) {
        int cost = MobDistanceCurve.rareOverenchant(levelRoll)?30:MobDistanceCurve.enchantingTableLevel(distance);
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (slot != EquipmentSlot.HEAD && slot != EquipmentSlot.CHEST && slot != EquipmentSlot.LEGS
                    && slot != EquipmentSlot.FEET && slot != EquipmentSlot.MAINHAND && slot != EquipmentSlot.OFFHAND) continue;
            ItemStack stack = mob.getItemBySlot(slot);
            if (stack.isEmpty() || !isEnchantableMobEquipment(stack)) continue;
            // A fixed level-30 roll almost excludes Magic/Projectile Protection:
            // their native cost windows end below the modified level-30 power.
            // Beyond 10k the selected levels are raised separately, so sample the
            // native armor options across all costs without weakening those levels.
            int selectionCost = distance > MobDistanceCurve.IRON_ANCHOR && armorItemTier(stack.getItem()) >= 0
                    ? 1 + mob.getRandom().nextInt(cost) : cost;
            ItemStack enchanted = NexusEnchantmentDiscovery.in(mob.level(), () ->
                    EnchantmentHelper.enchantItem(mob.getRandom(), stack, selectionCost,
                            mob.registryAccess(), Optional.empty()));
            if (distance > MobDistanceCurve.IRON_ANCHOR||MobDistanceCurve.rareOverenchant(levelRoll)) raiseSelectedEnchantmentLevels(enchanted, distance, levelRoll);
            if (!enchanted.isEmpty() && enchanted.has(DataComponents.ENCHANTMENTS))
                MobGearEnchantments.mark(enchanted, distance);
            mob.setItemSlot(slot, enchanted);
        }
    }

    static boolean isEnchantableMobEquipment(ItemStack stack) {
        return stack.has(DataComponents.ENCHANTABLE) && (TOOL_TIERS.containsKey(stack.getItem())
                || stack.is(Items.BOW) || stack.is(Items.CROSSBOW) || armorItemTier(stack.getItem()) >= 0);
    }

    private static void migrateExistingEnchantments(Mob mob) {
        if (!isSupported(mob) || mob.level().dimension() == Level.END
                || (mob.level().dimension() != Level.OVERWORLD && mob.level().dimension() != Level.NETHER)
                || (isCustomVariant(mob) && !PhaseleonZombie.isPhase(mob) && !CrimsonWitherSkeleton.isCrimson(mob))) return;
        AttachmentTarget attachments = (AttachmentTarget) mob;
        Double savedDistance = attachments.getAttached(INITIAL_DISTANCE);
        Integer savedRoll = attachments.getAttached(LEVEL_ROLL);
        if (savedDistance == null || savedRoll == null || !Double.isFinite(savedDistance)) return;
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack stack = mob.getItemBySlot(slot);
            if (stack.isEmpty() || MobGearEnchantments.isCurrent(stack)
                    || mob.getDropChances().byEquipment(slot) >= 1.0F) continue;
            MobGearEnchantments.rescaleGenerated(stack, savedDistance, savedRoll);
        }
    }

    private static void raiseSelectedEnchantmentLevels(ItemStack stack, double distance, int levelRoll) {
        ItemEnchantments current = stack.get(DataComponents.ENCHANTMENTS);
        if (current == null || current.isEmpty()) return;
        ItemEnchantments.Mutable elevated = new ItemEnchantments.Mutable(current);
        for (var entry : current.entrySet()) {
            if (MobGearEnchantments.isNexusGenerated(entry.getKey())) continue;
            elevated.set(entry.getKey(), MobGearEnchantments.level(entry.getKey(), distance, levelRoll));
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
            Integer tier = TOOL_TIERS.get(item);
            if (tier != null) return switch (tier) {
                case 6 -> 2; case 5 -> 1.5; case 3, 4 -> .75; case 1, 2 -> .5; default -> .25;
            };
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

    public static float equipmentDropChance(float vanilla) {
        return vanilla > 0 && vanilla < 1 ? Math.min(1, vanilla + .065f) : vanilla;
    }

    public static int equipmentDropDamage(Mob mob, ItemStack item, int vanillaDamage) {
        if (!item.isDamageableItem()) return vanillaDamage;
        return shouldLeaveUndamaged(mob, item) ? 0 : mob.getRandom().nextInt(item.getMaxDamage() / 2 + 1);
    }
}
