package dev.govnoshevanie2;

import dev.govnoshevanie2.mixin.SkeletonWeaponGoalAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RangedBowAttackGoal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.monster.skeleton.Skeleton;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.Level;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.AABB;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

/** Temporary server-only native fixture. Register as an entrypoint only for the isolated probe run. */
public final class MobEquipmentScalingProbe implements ModInitializer {
    private static final java.util.List<String> CHECKS=new java.util.ArrayList<>();
    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            ServerLevel level = server.overworld();
            int fixtureChunkX = 1, fixtureChunkZ = 1;
            long fixtureChunk = ChunkPos.pack(fixtureChunkX, fixtureChunkZ);
            boolean wasForced = level.getForceLoadedChunks().contains(fixtureChunk);
            level.setChunkForced(fixtureChunkX, fixtureChunkZ, true);
            level.getChunk(fixtureChunkX, fixtureChunkZ);
            boolean[] complete = {false};
            int[] ticks = {0};
            ServerTickEvents.END_SERVER_TICK.register(tickedServer -> {
                if (complete[0] || tickedServer != server || ++ticks[0] < 20) return;
                complete[0] = true;
                try {
                    run(server);
                    System.out.println("MOB_EQUIPMENT_PROBE PASS: spawn distance, native skeleton goals, dimensions, variants, reload, XP and drops");
                    report("");
                } catch (Throwable failure) {
                    System.err.println("MOB_EQUIPMENT_PROBE FAIL: " + failure);
                    report(failure.toString());
                } finally {
                    if (!wasForced) level.setChunkForced(fixtureChunkX, fixtureChunkZ, false);
                }
            });
        });
    }

    private static void run(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        ServerLevel nether = server.getLevel(Level.NETHER);
        ServerLevel end = server.getLevel(Level.END);
        require(nether != null && end != null, "vanilla test dimensions are loaded");
        checkArmorVariety(overworld);
        Skeleton near = null, far = null, endSkeleton = null;
        Zombie custom = null, netherZombie = null, iron = null, diamond = null, heavy = null;
        Skeleton reloaded = null;
        try {
            verifyVanillaSkeletonGoalRecovery(overworld);
            near = selectedSkeleton(overworld, 2_500, true);
            require(near.getMainHandItem().is(Items.WOODEN_SWORD)
                            && !near.getOffhandItem().is(Items.BOW),
                    "near ordinary skeleton's selected melee role replaces the bow with a wooden sword");
            require(hasGoal(near, MeleeAttackGoal.class) && !hasGoal(near, RangedBowAttackGoal.class),
                    "native skeleton goals switch from bow to melee after equipment changes");

            far = selectedSkeleton(overworld, 50_000, false);
            require(!far.getItemBySlot(EquipmentSlot.HEAD).isEmpty()
                            && !far.getItemBySlot(EquipmentSlot.CHEST).isEmpty()
                            && !far.getItemBySlot(EquipmentSlot.LEGS).isEmpty()
                            && !far.getItemBySlot(EquipmentSlot.FEET).isEmpty(),
                    "50k ordinary skeleton reaches full generated armor with varied materials");
            require(hasAnyArmorEnchantment(far),
                    "50k armor uses native compatible enchanting");
            require(hasNativeGoalForWeaponSlots(far)
                            && (hasGoal(far, RangedBowAttackGoal.class) != hasGoal(far, MeleeAttackGoal.class)),
                    "far skeleton keeps exactly its selected native ranged or melee weapon role");

            var before = copyEquipment(far);
            int levelRoll = MobEquipmentScaling.persistedLevelRoll(far);
            require(MobEquipmentScaling.wasProcessed(far) && MobEquipmentScaling.persistedSpawnDistance(far) == 50_000.0,
                    "initial equipment decision stores its distance and level roll");
            var output = net.minecraft.world.level.storage.TagValueOutput.createWithContext(
                    ProblemReporter.DISCARDING, overworld.registryAccess());
            far.saveWithoutId(output);
            reloaded = EntityTypes.SKELETON.create(overworld, EntitySpawnReason.COMMAND);
            require(reloaded != null, "skeleton fixture reload entity is created");
            reloaded.load(net.minecraft.world.level.storage.TagValueInput.create(
                    ProblemReporter.DISCARDING, overworld.registryAccess(), output.buildResult()));
            reloaded.setPos(0, 80, 0);
            MobEquipmentScaling.initializeAtTracking(reloaded);
            require(MobEquipmentScaling.wasProcessed(reloaded)
                            && MobEquipmentScaling.persistedLevelRoll(reloaded) == levelRoll,
                    "saved mob retains the original roll after reload");
            require(equipmentMatches(before, reloaded), "retracking after reload does not reroll or replace gear");
            require(hasNativeGoalForWeaponSlots(reloaded),
                    "reloaded ordinary skeleton's native weapon goal matches its saved main-hand equipment");

            endSkeleton = createSkeleton(end, 10_000, 9001);
            endSkeleton.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
            var endBefore = copyEquipment(endSkeleton);
            MobEquipmentScaling.captureSpawnDistance(endSkeleton);
            MobEquipmentScaling.initializeAtTracking(endSkeleton);
            require(equipmentMatches(endBefore, endSkeleton), "End skeleton equipment remains unchanged");

            netherZombie = createZombie(nether, 50_000);
            MobEquipmentScaling.captureSpawnDistance(netherZombie);
            MobEquipmentScaling.initializeAtTracking(netherZombie);
            require(!netherZombie.getItemBySlot(EquipmentSlot.HEAD).isEmpty(),
                    "Nether distance uses horizontal coordinates and scales equipment");

            custom = EntityTypes.ZOMBIE.create(overworld, EntitySpawnReason.COMMAND);
            require(custom != null, "custom variant fixture entity is created");
            custom.load(net.minecraft.world.level.storage.TagValueInput.create(ProblemReporter.DISCARDING,
                    overworld.registryAccess(), processedVariantMarker()));
            custom.setPos(50_000, 80, 0);
            PhaseleonZombie.prepareTracking(custom);
            require(PhaseleonZombie.isPhase(custom), "forced Phaseleon attachment is selected");
            var suppliedHelmet = new ItemStack(Items.NETHERITE_HELMET);
            suppliedHelmet.setDamageValue(7);
            suppliedHelmet.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("native fixture marker"));
            custom.setItemSlot(EquipmentSlot.HEAD, suppliedHelmet);
            custom.getRandom().setSeed(0);
            MobEquipmentScaling.captureSpawnDistance(custom);
            MobEquipmentScaling.initializeAtTracking(custom);
            require(custom.getItemBySlot(EquipmentSlot.HEAD).is(Items.NETHERITE_HELMET)
                            && !custom.getItemBySlot(EquipmentSlot.CHEST).isEmpty()
                            && !custom.getItemBySlot(EquipmentSlot.LEGS).isEmpty()
                            && !custom.getItemBySlot(EquipmentSlot.FEET).isEmpty(),
                    "legacy processed Phaseleon receives one migrated full armor set");
            require(custom.getItemBySlot(EquipmentSlot.HEAD).getDamageValue() == 7
                            && suppliedHelmet.get(DataComponents.CUSTOM_NAME).equals(
                            custom.getItemBySlot(EquipmentSlot.HEAD).get(DataComponents.CUSTOM_NAME)),
                    "variant migration replaced equal-tier supplied armor components");
            var phaseGear = copyEquipment(custom);
            double phaseSpeed = custom.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
            require(custom.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED)
                    .getModifier(Govnoshevanie2.id("phaseleon_speed")).amount() == .3, "Phaseleon speed bonus");
            PhaseleonZombie.prepareTracking(custom);
            MobEquipmentScaling.initializeAtTracking(custom);
            require(equipmentMatches(phaseGear, custom) && phaseSpeed == custom.getAttributeValue(
                    net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED), "Phaseleon retracking rerolled gear or stacked speed");
            checkCrimsonEquipment(nether);
            require(MobEquipmentScaling.scaleExperience(custom, 100) == 100,
                    "custom variant XP is excluded from equipment scaling");
            require(baseExperience(custom, overworld) == 100,
                    "custom variant native XP override is not multiplied by equipment scaling");

            int baseXp = baseExperience(createZombie(overworld, 0), overworld);
            iron = createZombie(overworld, 0);
            putArmor(iron, Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS);
            require(baseExperience(iron, overworld) == Math.round(baseXp * 5.0),
                    "actual equipment XP hook gives full iron armor about five times base XP");
            diamond = createZombie(overworld, 0);
            putArmor(diamond, Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS);
            require(baseExperience(diamond, overworld) == Math.round(baseXp * 15.0),
                    "actual equipment XP hook gives full diamond armor about fifteen times base XP");
            heavy = createZombie(overworld, 0);
            putArmor(heavy, Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS);
            addHeavyNativeEnchants(heavy, overworld);
            int heavyXp = baseExperience(heavy, overworld);
            require(heavyXp >= Math.round(baseXp * 39.0) && heavyXp <= Math.round(baseXp * 42.0),
                    "actual equipment XP hook approaches forty times base for heavily enchanted iron");

            iron.setDropChance(EquipmentSlot.HEAD, .17f);
            require(Math.abs(iron.getDropChances().byEquipment(EquipmentSlot.HEAD) - .17f) < .0001f,
                    "native equipment-drop probability remains unchanged");
            ItemStack lowGear = new ItemStack(Items.IRON_SWORD);
            ItemStack strongGear = new ItemStack(Items.NETHERITE_SWORD);
            addSharpness(strongGear, overworld, 1_000);
            float lowUndamaged = MobEquipmentScaling.undamagedDropChance(iron, lowGear);
            float strongUndamaged = MobEquipmentScaling.undamagedDropChance(iron, strongGear);
            require(strongUndamaged > lowUndamaged && strongUndamaged <= .90f,
                    "stronger actual gear more often stays undamaged without changing native drop chance");
            require(!lowGear.isDamageableItem() || lowGear.getDamageValue() == 0,
                    "drop fixture preserves an initially undamaged item");
            nativeEquipmentDrop(server.overworld());
            nativeFreshEquipment(server.overworld());
        } finally {
            discard(near); discard(far); discard(endSkeleton); discard(custom); discard(netherZombie);
            discard(iron); discard(diamond); discard(heavy); discard(reloaded);
        }
    }

    /** Exercises each vanilla AbstractSkeleton model, native bow-hand lookup, conversion and reload. */
    private static void verifyVanillaSkeletonGoalRecovery(ServerLevel level) {
        for (String id : new String[]{"skeleton", "stray", "bogged", "wither_skeleton", "parched"}) {
            var type = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace(id));
            require(type != null, "required vanilla skeleton type exists: " + id);
            if (id.equals("wither_skeleton")) {
                Entity witherEntity = type.create(level, EntitySpawnReason.COMMAND);
                require(witherEntity instanceof AbstractSkeleton, "Wither Skeleton is an AbstractSkeleton");
                AbstractSkeleton wither = (AbstractSkeleton) witherEntity;
                try {
                    wither.setPos(2_500, 80, 0);
                    wither.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.STONE_SWORD));
                    MobEquipmentScaling.captureSpawnDistance(wither);
                    MobEquipmentScaling.initializeAtTracking(wither);
                    require(wither.getMainHandItem().is(Items.STONE_SWORD)
                                    && hasGoal(wither, MeleeAttackGoal.class)
                                    && !hasGoal(wither, RangedBowAttackGoal.class),
                            "native Wither Skeleton sword role remains melee and is not converted");
                } finally {
                    wither.discard();
                }
            }
            Entity created = type.create(level, EntitySpawnReason.COMMAND);
            if (!(created instanceof AbstractSkeleton skeleton)) {
                throw new AssertionError("required vanilla entity is AbstractSkeleton: " + id);
            }
            try {
                skeleton.setPos(0, 80, 0);
                for (boolean leftHanded : new boolean[]{false, true}) {
                    skeleton.setLeftHanded(leftHanded);
                    skeleton.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
                    skeleton.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
                    reassessWeaponGoal(skeleton);
                    require(hasNativeGoalForWeaponSlots(skeleton),
                            id + " " + handName(leftHanded) + " native goal matches a main-hand bow");

                    skeleton.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
                    skeleton.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.BOW));
                    reassessWeaponGoal(skeleton);
                    require(hasGoal(skeleton, RangedBowAttackGoal.class)
                                    && !hasGoal(skeleton, MeleeAttackGoal.class),
                            id + " " + handName(leftHanded) + " native goal recognizes an offhand bow");

                    skeleton.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                    skeleton.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.BOW));
                    reassessWeaponGoal(skeleton);
                    require(hasNativeGoalForWeaponSlots(skeleton),
                            id + " " + handName(leftHanded) + " native goal matches an offhand-only bow");
                    skeleton.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                    skeleton.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
                    reassessWeaponGoal(skeleton);
                    require(hasGoal(skeleton, MeleeAttackGoal.class)
                                    && !hasGoal(skeleton, RangedBowAttackGoal.class),
                            id + " " + handName(leftHanded) + " native goal switches back after bow removal");
                }
            } finally {
                skeleton.discard();
            }

            // Find a deterministic 60% melee-roll seed independently for each bow hand and handedness.
            for (boolean leftHanded : new boolean[]{false, true}) {
                for (boolean bowInOffhand : new boolean[]{false, true}) {
                    AbstractSkeleton converted = null;
                    for (long seed = 0; seed < 128 && converted == null; seed++) {
                        Entity candidateEntity = type.create(level, EntitySpawnReason.COMMAND);
                        require(candidateEntity instanceof AbstractSkeleton,
                                id + " conversion fixture entity retains skeleton type");
                        AbstractSkeleton candidate = (AbstractSkeleton) candidateEntity;
                        candidate.setPos(2_500, 80, 0);
                        candidate.setLeftHanded(leftHanded);
                        candidate.setItemSlot(EquipmentSlot.MAINHAND,
                                bowInOffhand ? ItemStack.EMPTY : new ItemStack(Items.BOW));
                        candidate.setItemSlot(EquipmentSlot.OFFHAND,
                                bowInOffhand ? new ItemStack(Items.BOW) : ItemStack.EMPTY);
                        candidate.getRandom().setSeed(seed);
                        MobEquipmentScaling.captureSpawnDistance(candidate);
                        MobEquipmentScaling.initializeAtTracking(candidate);
                        boolean hasBow = candidate.getMainHandItem().is(Items.BOW)
                                || candidate.getOffhandItem().is(Items.BOW);
                        if (!hasBow && (candidate.getMainHandItem().is(Items.WOODEN_SWORD)
                                || candidate.getMainHandItem().is(Items.IRON_SWORD))) {
                            converted = candidate;
                        } else candidate.discard();
                    }
                    require(converted != null, id + " has a deterministic melee conversion for "
                            + handName(leftHanded) + (bowInOffhand ? " offhand bow" : " mainhand bow"));
                    try {
                        require(hasGoal(converted, MeleeAttackGoal.class)
                                        && !hasGoal(converted, RangedBowAttackGoal.class)
                                        && !converted.getMainHandItem().is(Items.BOW)
                                        && !converted.getOffhandItem().is(Items.BOW),
                                id + " melee conversion replaces bows with an actual native melee role");

                        var output = net.minecraft.world.level.storage.TagValueOutput.createWithContext(
                                ProblemReporter.DISCARDING, level.registryAccess());
                        converted.saveWithoutId(output);
                        Entity reloadedEntity = type.create(level, EntitySpawnReason.COMMAND);
                        require(reloadedEntity instanceof AbstractSkeleton,
                                id + " reload entity retains skeleton type");
                        AbstractSkeleton reloaded = (AbstractSkeleton) reloadedEntity;
                        try {
                            reloaded.load(net.minecraft.world.level.storage.TagValueInput.create(
                                    ProblemReporter.DISCARDING, level.registryAccess(), output.buildResult()));
                            reloaded.setPos(100_000, 80, 0);
                            MobEquipmentScaling.initializeAtTracking(reloaded);
                            require(ItemStack.matches(reloaded.getMainHandItem(), converted.getMainHandItem())
                                            && reloaded.getOffhandItem().isEmpty()
                                            && MobEquipmentScaling.wasProcessed(reloaded)
                                            && hasGoal(reloaded, MeleeAttackGoal.class)
                                            && !hasGoal(reloaded, RangedBowAttackGoal.class),
                                    id + " reload preserves its chosen melee weapon and does not reroll by distance");
                        } finally {
                            reloaded.discard();
                        }
                    } finally {
                        converted.discard();
                    }
                }
            }
        }
    }

    private static String handName(boolean leftHanded) { return leftHanded ? "left-handed" : "right-handed"; }

    private static void reassessWeaponGoal(AbstractSkeleton skeleton) {
        ((SkeletonWeaponGoalAccess) skeleton).gv2$reassessWeaponGoal();
    }

    private static boolean hasNativeGoalForWeaponSlots(AbstractSkeleton skeleton) {
        return (skeleton.getMainHandItem().is(Items.BOW) || skeleton.getOffhandItem().is(Items.BOW))
                ? hasGoal(skeleton, RangedBowAttackGoal.class) && !hasGoal(skeleton, MeleeAttackGoal.class)
                : hasGoal(skeleton, MeleeAttackGoal.class) && !hasGoal(skeleton, RangedBowAttackGoal.class);
    }

    private static CompoundTag processedVariantMarker() {
        var tag = summonMarker();
        var data = tag.getCompoundOrEmpty(AttachmentTarget.NBT_ATTACHMENT_KEY);
        data.putBoolean("govnoshevanie2:distance_mob_equipment_processed", true);
        tag.put(AttachmentTarget.NBT_ATTACHMENT_KEY, data);
        return tag;
    }

    private static void checkCrimsonEquipment(ServerLevel level) {
        var mob = EntityTypes.WITHER_SKELETON.create(level, EntitySpawnReason.COMMAND);
        var marker = new CompoundTag(); CrimsonWitherSkeleton.prepareSummon(marker);
        var data = marker.getCompoundOrEmpty(AttachmentTarget.NBT_ATTACHMENT_KEY);
        data.putBoolean("govnoshevanie2:distance_mob_equipment_processed", true);
        marker.put(AttachmentTarget.NBT_ATTACHMENT_KEY, data);
        mob.load(net.minecraft.world.level.storage.TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), marker));
        mob.setPos(50_000, 80, 0);
        try {
            var legacyHead = new ItemStack(Items.STICK);
            legacyHead.set(DataComponents.ITEM_MODEL, Govnoshevanie2.id("crimson_skeleton_head"));
            mob.setItemSlot(EquipmentSlot.HEAD, legacyHead); mob.setDropChance(EquipmentSlot.HEAD, 0);
            CrimsonWitherSkeleton.prepareTracking(mob);
            require(mob.getItemBySlot(EquipmentSlot.HEAD).isEmpty(), "legacy cosmetic must not occupy real helmet slot");
            MobEquipmentScaling.captureSpawnDistance(mob); MobEquipmentScaling.initializeAtTracking(mob);
            require(!mob.getItemBySlot(EquipmentSlot.HEAD).isEmpty()
                    && !mob.getItemBySlot(EquipmentSlot.CHEST).isEmpty()
                    && mob.getMainHandItem().is(Items.NETHERITE_SWORD), "crimson armor/mandatory sword");
            mob.setItemSlot(EquipmentSlot.HEAD,new ItemStack(Items.IRON_HELMET));
            mob.setItemSlot(EquipmentSlot.CHEST,new ItemStack(Items.IRON_CHESTPLATE));
            var presentation = eu.pb4.polymer.core.api.entity.PolymerEntity.get(mob);
            var visibleGear = presentation.getPolymerVisibleEquipment(java.util.List.of(
                    com.mojang.datafixers.util.Pair.of(EquipmentSlot.HEAD, mob.getItemBySlot(EquipmentSlot.HEAD)),
                    com.mojang.datafixers.util.Pair.of(EquipmentSlot.CHEST, mob.getItemBySlot(EquipmentSlot.CHEST)),
                    com.mojang.datafixers.util.Pair.of(EquipmentSlot.LEGS, mob.getItemBySlot(EquipmentSlot.LEGS)),
                    com.mojang.datafixers.util.Pair.of(EquipmentSlot.FEET, mob.getItemBySlot(EquipmentSlot.FEET))), null);
            var visibleHead = visibleGear.stream().filter(pair -> pair.getFirst() == EquipmentSlot.HEAD)
                    .findFirst().orElseThrow().getSecond();
            var visibleChest = visibleGear.stream().filter(pair -> pair.getFirst() == EquipmentSlot.CHEST)
                    .findFirst().orElseThrow().getSecond();
            var actualIronHead = mob.getItemBySlot(EquipmentSlot.HEAD).copy();
            var actualIronChest = mob.getItemBySlot(EquipmentSlot.CHEST).copy();
            require(visibleHead.is(Items.IRON_HELMET) && !visibleHead.has(DataComponents.EQUIPPABLE)
                            && Govnoshevanie2.id("crimson_iron_helmet").equals(visibleHead.get(DataComponents.ITEM_MODEL))
                            && visibleChest.is(Items.IRON_CHESTPLATE)
                            && visibleChest.get(DataComponents.EQUIPPABLE).assetId().orElseThrow().identifier()
                            .equals(Govnoshevanie2.id("crimson_iron"))
                            && mob.getItemBySlot(EquipmentSlot.HEAD).get(DataComponents.EQUIPPABLE).assetId()
                            .orElseThrow().identifier().equals(net.minecraft.resources.Identifier.withDefaultNamespace("iron")),
                    "Polymer Crimson equipment composes skull/body with native armor while server gear stays vanilla");
            var steelHelmet = new ItemStack(Content.STEEL_EQUIPMENT.get("steel_helmet"));
            mob.setItemSlot(EquipmentSlot.HEAD, steelHelmet);
            var steelHead = presentation.getPolymerVisibleEquipment(java.util.List.of(
                    com.mojang.datafixers.util.Pair.of(EquipmentSlot.HEAD, steelHelmet)), null).getFirst().getSecond();
            require(Govnoshevanie2.id("crimson_steel_helmet").equals(steelHead.get(DataComponents.ITEM_MODEL))
                            && steelHelmet.get(DataComponents.EQUIPPABLE).assetId().orElseThrow().identifier()
                            .equals(Govnoshevanie2.id("steel")),
                    "owned steel helmet receives a view-only Crimson composite and keeps server gear unchanged");
            var advancedChest = new ItemStack(Content.ADVANCED_ARMOR.get(EquipmentSlot.CHEST));
            mob.setItemSlot(EquipmentSlot.CHEST, advancedChest);
            var advancedVisible = presentation.getPolymerVisibleEquipment(java.util.List.of(
                    com.mojang.datafixers.util.Pair.of(EquipmentSlot.CHEST, advancedChest)), null).getFirst().getSecond();
            require(advancedVisible.get(DataComponents.EQUIPPABLE).assetId().orElseThrow().identifier()
                            .equals(Govnoshevanie2.id("crimson_advanced"))
                            && advancedChest.get(DataComponents.EQUIPPABLE).assetId().orElseThrow().identifier()
                            .equals(Govnoshevanie2.id("advanced")),
                    "owned advanced chestplate receives a view-only Crimson composite and keeps server gear unchanged");
            mob.setItemSlot(EquipmentSlot.HEAD, actualIronHead);
            mob.setItemSlot(EquipmentSlot.CHEST, actualIronChest);
            var gear = copyEquipment(mob); CrimsonWitherSkeleton.prepareTracking(mob);
            MobEquipmentScaling.initializeAtTracking(mob);
            require(equipmentMatches(gear, mob), "crimson retracking erased real equipment");
            var partial = presentation.getPolymerVisibleEquipment(java.util.List.of(
                    com.mojang.datafixers.util.Pair.of(EquipmentSlot.MAINHAND, mob.getMainHandItem())), null);
            require(partial.size() == 1, "partial hand packet overwrote real armor with cosmetics");
            require(MobEquipmentScaling.scaleExperience(mob, 500) == 500, "crimson fixed XP changed");
        } finally { mob.discard(); }
    }

    private static void nativeFreshEquipment(ServerLevel level) {
        require(Math.abs(MobEquipmentScaling.equipmentDropChance(.085f) - .15f) < .00001,
                "default equipment drop chance must be fifteen percent");
        require(MobEquipmentScaling.equipmentDropChance(0) == 0
                && MobEquipmentScaling.equipmentDropChance(1) == 1
                && MobEquipmentScaling.equipmentDropChance(2) == 2, "zero and guaranteed drop chances changed");
        var area = new AABB(14, 160, 14, 19, 165, 19);
        for (int seed = 0; seed < 16; seed++) {
            Zombie mob = createZombie(level, 16.5);
            try {
                mob.setPos(16.5, 162, 16.5); level.addFreshEntity(mob);
                var helmet = new ItemStack(Items.IRON_HELMET);
                helmet.setDamageValue(helmet.getMaxDamage() - 1);
                mob.setItemSlot(EquipmentSlot.HEAD, helmet); mob.setDropChance(EquipmentSlot.HEAD, 1);
                mob.getRandom().setSeed(mixedSeed(seed));
                ((dev.govnoshevanie2.probe.mixin.MobEquipmentDropAccess)mob)
                        .gv2$dropCustomDeathLoot(level, level.damageSources().generic(), true);
                require(mob.getItemBySlot(EquipmentSlot.HEAD).isEmpty()
                        && helmet.getDamageValue() <= helmet.getMaxDamage() / 2,
                        "native equipment drop did not retain at least half durability");
            } finally {
                for (var drop : level.getEntitiesOfClass(ItemEntity.class, area)) drop.discard();
                mob.discard();
            }
        }
    }

    private static void nativeEquipmentDrop(ServerLevel level) {
        BlockPos spawn = new BlockPos(8, 160, 8);
        int fixtureChunkX = (spawn.getX() + 8) >> 4;
        int fixtureChunkZ = (spawn.getZ() + 8) >> 4;
        boolean fixtureChunkLoaded = level.hasChunkAt(new BlockPos(spawn.getX() + 8, spawn.getY() + 2, spawn.getZ() + 8));
        boolean observedUndamaged = false;
        boolean lastSlotCleared = false;
        int lastSourceDamage = -1;
        int lastDroppedDamage = -1;
        int lastDropCount = 0;
        int minimumSourceDamage = Integer.MAX_VALUE;
        for (long seed = 0; seed < 32 && !observedUndamaged; seed++) {
            double x = spawn.getX() + 8;
            double y = spawn.getY() + 2;
            double z = spawn.getZ() + 8;
            AABB area = new AABB(x - 2, y - 2, z - 2, x + 2, y + 2, z + 2);
            Zombie mob = createZombie(level, x);
            try {
                mob.setPos(x, y, z);
                mob.setNoAi(true);
                require(level.addFreshEntity(mob), "native-drop fixture zombie is added to the loaded world");
                ItemStack helmet = new ItemStack(Items.NETHERITE_HELMET);
                helmet.setDamageValue(7);
                addExtremeNativeEnchants(helmet, level);
                mob.setItemSlot(EquipmentSlot.HEAD, helmet);
                mob.setDropChance(EquipmentSlot.HEAD, 1.0f);
                require(Math.abs(mob.getDropChances().byEquipment(EquipmentSlot.HEAD) - 1.0f) < .0001f,
                        "drop hook preserves a forced fixture chance");
                require(level.hasChunkAt(BlockPos.containing(x, y, z)), "native drop fixture chunk is loaded");
                mob.getRandom().setSeed(mixedSeed(seed));
                ((dev.govnoshevanie2.probe.mixin.MobEquipmentDropAccess) mob)
                        .gv2$dropCustomDeathLoot(level, level.damageSources().generic(), true);
                lastSlotCleared = mob.getItemBySlot(EquipmentSlot.HEAD).isEmpty();
                lastSourceDamage = helmet.getDamageValue();
                minimumSourceDamage = Math.min(minimumSourceDamage, lastSourceDamage);
                lastDropCount = 0;
                for (ItemEntity drop : level.getEntitiesOfClass(ItemEntity.class, area)) {
                    if (drop.getItem().is(Items.NETHERITE_HELMET)) {
                        lastDropCount++;
                        lastDroppedDamage = drop.getItem().getDamageValue();
                        if (lastDroppedDamage == 0) observedUndamaged = true;
                    }
                    drop.discard();
                }
            } finally {
                for (ItemEntity drop : level.getEntitiesOfClass(ItemEntity.class, area)) drop.discard();
                mob.discard();
            }
        }
        require(observedUndamaged, "native Mob.dropCustomDeathLoot failed after 32 distributed seeds: chunk="
                + fixtureChunkX + "," + fixtureChunkZ + " loaded=" + fixtureChunkLoaded
                + " lastSlotCleared=" + lastSlotCleared + " sourceDamage=" + lastSourceDamage
                + " minSourceDamage=" + minimumSourceDamage + " dropCount=" + lastDropCount + " dropDamage=" + lastDroppedDamage);

        double x = spawn.getX() + 12;
        double y = spawn.getY() + 2;
        double z = spawn.getZ() + 8;
        AABB area = new AABB(x - 2, y - 2, z - 2, x + 2, y + 2, z + 2);
        Zombie cursedMob = createZombie(level, x);
        try {
            cursedMob.setPos(x, y, z);
            cursedMob.setNoAi(true);
            require(level.addFreshEntity(cursedMob), "native curse fixture zombie is added to loaded world");
            ItemStack cursed = new ItemStack(Items.NETHERITE_HELMET);
            var curseHolder = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                    .getOrThrow(Enchantments.VANISHING_CURSE);
            ItemEnchantments.Mutable enchantments = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
            enchantments.set(curseHolder, 1);
            cursed.set(DataComponents.ENCHANTMENTS, enchantments.toImmutable());
            cursedMob.setItemSlot(EquipmentSlot.HEAD, cursed);
            cursedMob.setDropChance(EquipmentSlot.HEAD, 1.0f);
            ((dev.govnoshevanie2.probe.mixin.MobEquipmentDropAccess) cursedMob)
                    .gv2$dropCustomDeathLoot(level, level.damageSources().generic(), true);
            require(level.getEntitiesOfClass(ItemEntity.class, area).stream()
                            .noneMatch(drop -> drop.getItem().is(Items.NETHERITE_HELMET)),
                    "native Vanishing Curse still suppresses equipment drops");
        } finally {
            for (ItemEntity drop : level.getEntitiesOfClass(ItemEntity.class, area)) drop.discard();
            cursedMob.discard();
        }
    }

    private static void checkArmorVariety(ServerLevel level){
        var families=new java.util.TreeSet<String>();int mixed=0,pieces=0,diamonds=0,armored=0;
        var slots=new EquipmentSlot[]{EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET};
        for(int i=0;i<512;i++){
            var mob=createSkeleton(level,13816,(long)i*982451653L+1777);mob.setItemSlot(EquipmentSlot.MAINHAND,new ItemStack(Items.BOW));
            try{
                MobEquipmentScaling.initializeAtTracking(mob);var own=new java.util.HashSet<String>();
                for(var slot:slots){var stack=mob.getItemBySlot(slot);if(stack.isEmpty())continue;pieces++;var family=BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().split("_")[0];families.add(family);own.add(family);if(family.equals("diamond")||family.equals("netherite"))diamonds++;}
                if(!own.isEmpty())armored++;if(own.size()>1)mixed++;
            }finally{mob.discard();}
        }
        require(families.size()>=4&&mixed>20,"native armor sample has broad materials and mixed sets: "+families+", mixed="+mixed);
        require(diamonds<pieces*.05,"13.8k armor does not rush to diamond: "+diamonds+"/"+pieces);
        CHECKS.add("armor sample512 at13.8k: "+armored+" armored; materials="+families+"; mixed="+mixed+"; diamond/netherite pieces="+diamonds+"/"+pieces);
        long seed=-1;for(long candidate=0;candidate<200000;candidate++)if(net.minecraft.util.RandomSource.create(candidate).nextInt(10001)==10000){seed=candidate;break;}
        require(seed>=0,"deterministic near-origin rare-enchantment roll exists");
        var rare=createZombie(level,0);rare.getRandom().setSeed(seed);rare.setItemSlot(EquipmentSlot.MAINHAND,new ItemStack(Items.IRON_SWORD));
        try{MobEquipmentScaling.initializeAtTracking(rare);var enchants=rare.getMainHandItem().get(DataComponents.ENCHANTMENTS);require(enchants!=null&&enchants.entrySet().stream().anyMatch(e->e.getIntValue()>e.getKey().value().getMaxLevel()),"actual near-origin gear can roll above its native enchantment maximum");}
        finally{rare.discard();}
    }

    private static Skeleton selectedSkeleton(ServerLevel level, double x, boolean near) {
        for (long seed = 0; seed < 128; seed++) {
            Skeleton skeleton = createSkeleton(level, x, seed);
            skeleton.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
            ((SkeletonWeaponGoalAccess) skeleton).gv2$reassessWeaponGoal();
            skeleton.getRandom().setSeed(seed);
            MobEquipmentScaling.initializeAtTracking(skeleton);
            boolean desiredRole = near ? skeleton.getMainHandItem().is(Items.WOODEN_SWORD)
                    : !skeleton.getMainHandItem().isEmpty()&&hasGoal(skeleton,MeleeAttackGoal.class)&&!hasGoal(skeleton,RangedBowAttackGoal.class);
            if (desiredRole && (near || hasAnyArmorEnchantment(skeleton))) return skeleton;
            skeleton.discard();
        }
        throw new AssertionError("could not find deterministic " + (near ? "near" : "far") + " skeleton role seed");
    }

    private static Skeleton createSkeleton(ServerLevel level, double x, long seed) {
        Skeleton skeleton = EntityTypes.SKELETON.create(level, EntitySpawnReason.COMMAND);
        require(skeleton != null, "skeleton fixture entity is created");
        skeleton.setPos(x, 80, 0);
        skeleton.getRandom().setSeed(seed);
        MobEquipmentScaling.captureSpawnDistance(skeleton);
        return skeleton;
    }

    private static Zombie createZombie(ServerLevel level, double x) {
        Zombie zombie = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
        require(zombie != null, "zombie fixture entity is created");
        zombie.setPos(x, 80, 0);
        return zombie;
    }

    private static CompoundTag summonMarker() {
        CompoundTag tag = new CompoundTag();
        PhaseleonZombie.prepareSummon(tag);
        return tag;
    }

    private static boolean hasGoal(AbstractSkeleton skeleton, Class<?> goalType) {
        for (WrappedGoal goal : skeleton.getGoalSelector().getAvailableGoals())
            if (goalType.isInstance(goal.getGoal())) return true;
        return false;
    }

    private static boolean hasAnyArmorEnchantment(Skeleton skeleton) {
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemEnchantments enchantments = skeleton.getItemBySlot(slot).get(DataComponents.ENCHANTMENTS);
            if (enchantments != null && !enchantments.isEmpty()) return true;
        }
        return false;
    }

    private static ItemStack[] copyEquipment(net.minecraft.world.entity.Mob skeleton) {
        return new ItemStack[]{skeleton.getItemBySlot(EquipmentSlot.HEAD).copy(),
                skeleton.getItemBySlot(EquipmentSlot.CHEST).copy(), skeleton.getItemBySlot(EquipmentSlot.LEGS).copy(),
                skeleton.getItemBySlot(EquipmentSlot.FEET).copy(), skeleton.getMainHandItem().copy()};
    }

    private static boolean equipmentMatches(ItemStack[] expected, net.minecraft.world.entity.Mob actual) {
        return ItemStack.matches(expected[0], actual.getItemBySlot(EquipmentSlot.HEAD))
                && ItemStack.matches(expected[1], actual.getItemBySlot(EquipmentSlot.CHEST))
                && ItemStack.matches(expected[2], actual.getItemBySlot(EquipmentSlot.LEGS))
                && ItemStack.matches(expected[3], actual.getItemBySlot(EquipmentSlot.FEET))
                && ItemStack.matches(expected[4], actual.getMainHandItem());
    }

    private static void putArmor(Zombie zombie, net.minecraft.world.item.Item head,
                                 net.minecraft.world.item.Item chest, net.minecraft.world.item.Item legs,
                                 net.minecraft.world.item.Item feet) {
        zombie.setItemSlot(EquipmentSlot.HEAD, new ItemStack(head));
        zombie.setItemSlot(EquipmentSlot.CHEST, new ItemStack(chest));
        zombie.setItemSlot(EquipmentSlot.LEGS, new ItemStack(legs));
        zombie.setItemSlot(EquipmentSlot.FEET, new ItemStack(feet));
    }

    private static int baseExperience(Zombie mob, ServerLevel level) {
        // Gear scaling now wraps the final reward, covering species overrides and
        // equipment removed during death. The base-only invoker bypasses that hook.
        return mob.getExperienceReward(level, null);
    }

    private static void addHeavyNativeEnchants(Zombie zombie, ServerLevel level) {
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack stack = zombie.getItemBySlot(slot);
            addHeavyNativeEnchants(stack, level);
        }
    }

    private static void addHeavyNativeEnchants(ItemStack stack, ServerLevel level) {
        var enchantments = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        ItemEnchantments.Mutable mutable = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        mutable.set(enchantments.getOrThrow(Enchantments.PROTECTION), 10);
        mutable.set(enchantments.getOrThrow(Enchantments.UNBREAKING), 9);
        mutable.set(enchantments.getOrThrow(Enchantments.THORNS), 9);
        stack.set(DataComponents.ENCHANTMENTS, mutable.toImmutable());
    }

    private static void addExtremeNativeEnchants(ItemStack stack, ServerLevel level) {
        var enchantments = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        ItemEnchantments.Mutable mutable = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        mutable.set(enchantments.getOrThrow(Enchantments.PROTECTION), 1_000);
        mutable.set(enchantments.getOrThrow(Enchantments.UNBREAKING), 1_000);
        mutable.set(enchantments.getOrThrow(Enchantments.THORNS), 1_000);
        stack.set(DataComponents.ENCHANTMENTS, mutable.toImmutable());
    }

    private static long mixedSeed(long value) {
        long mixed = value + 0x9E3779B97F4A7C15L;
        mixed = (mixed ^ (mixed >>> 30)) * 0xBF58476D1CE4E5B9L;
        mixed = (mixed ^ (mixed >>> 27)) * 0x94D049BB133111EBL;
        return mixed ^ (mixed >>> 31);
    }

    private static void addSharpness(ItemStack stack, ServerLevel level, int value) {
        var enchantments = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        ItemEnchantments.Mutable mutable = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        mutable.set(enchantments.getOrThrow(Enchantments.SHARPNESS), value);
        stack.set(DataComponents.ENCHANTMENTS, mutable.toImmutable());
    }

    private static void discard(Entity entity) { if (entity != null) entity.discard(); }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        CHECKS.add(message);
    }
    private static void report(String error){
        String path=System.getProperty("gv2.edgeReport");if(path==null){if(!error.isEmpty())throw new AssertionError(error);return;}
        try{java.nio.file.Files.writeString(java.nio.file.Path.of(path),new com.google.gson.Gson().toJson(
                java.util.Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",CHECKS,"error",error)));}
        catch(java.io.IOException failure){throw new RuntimeException(failure);}
    }
}
