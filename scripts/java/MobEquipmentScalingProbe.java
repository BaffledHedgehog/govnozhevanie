package dev.govnoshevanie2;

import dev.govnoshevanie2.mixin.SkeletonWeaponGoalAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityTypes;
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
import net.minecraft.world.phys.AABB;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

/** Temporary server-only native fixture. Register as an entrypoint only for the isolated probe run. */
public final class MobEquipmentScalingProbe implements ModInitializer {
    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            ServerLevel level = server.overworld();
            int fixtureChunkX = 1, fixtureChunkZ = 1;
            long fixtureChunk = ChunkPos.pack(fixtureChunkX, fixtureChunkZ);
            boolean wasForced = level.getForceLoadedChunks().contains(fixtureChunk);
            level.setChunkForced(fixtureChunkX, fixtureChunkZ, true);
            level.getChunk(fixtureChunkX, fixtureChunkZ);
            boolean[] complete = {false};
            ServerTickEvents.END_SERVER_TICK.register(tickedServer -> {
                if (complete[0] || tickedServer != server) return;
                complete[0] = true;
                try {
                    run(server);
                    System.out.println("MOB_EQUIPMENT_PROBE PASS: spawn distance, native skeleton goals, dimensions, variants, reload, XP and drops");
                } catch (Throwable failure) {
                    System.err.println("MOB_EQUIPMENT_PROBE FAIL: " + failure);
                    throw new IllegalStateException("Mob equipment native probe failed", failure);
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
        Skeleton near = null, far = null, endSkeleton = null;
        Zombie custom = null, netherZombie = null, iron = null, diamond = null, heavy = null;
        Skeleton reloaded = null;
        try {
            near = selectedSkeleton(overworld, 2_500, true);
            require(near.getMainHandItem().isEmpty(), "near ordinary skeleton gets the selected barehanded role");
            require(hasGoal(near, MeleeAttackGoal.class) && !hasGoal(near, RangedBowAttackGoal.class),
                    "native skeleton goals switch from bow to melee after equipment changes");

            far = selectedSkeleton(overworld, 10_000, false);
            require(far.getItemBySlot(EquipmentSlot.HEAD).is(Items.IRON_HELMET)
                            && far.getItemBySlot(EquipmentSlot.CHEST).is(Items.IRON_CHESTPLATE)
                            && far.getItemBySlot(EquipmentSlot.LEGS).is(Items.IRON_LEGGINGS)
                            && far.getItemBySlot(EquipmentSlot.FEET).is(Items.IRON_BOOTS),
                    "10k ordinary skeleton receives full visible iron armor");
            require(hasAnyArmorEnchantment(far),
                    "10k armor uses native level-30 compatible enchanting");
            require((far.getMainHandItem().isEmpty() || far.getMainHandItem().is(Items.IRON_SWORD))
                            && (hasGoal(far, RangedBowAttackGoal.class) != hasGoal(far, MeleeAttackGoal.class)),
                    "far skeleton keeps exactly its selected native ranged or melee weapon role");

            var before = copyEquipment(far);
            int levelRoll = MobEquipmentScaling.persistedLevelRoll(far);
            require(MobEquipmentScaling.wasProcessed(far) && MobEquipmentScaling.persistedSpawnDistance(far) == 10_000.0,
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

            endSkeleton = createSkeleton(end, 10_000, 9001);
            endSkeleton.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
            var endBefore = copyEquipment(endSkeleton);
            MobEquipmentScaling.captureSpawnDistance(endSkeleton);
            MobEquipmentScaling.initializeAtTracking(endSkeleton);
            require(equipmentMatches(endBefore, endSkeleton), "End skeleton equipment remains unchanged");

            netherZombie = createZombie(nether, 10_000);
            MobEquipmentScaling.captureSpawnDistance(netherZombie);
            MobEquipmentScaling.initializeAtTracking(netherZombie);
            require(netherZombie.getItemBySlot(EquipmentSlot.HEAD).is(Items.IRON_HELMET),
                    "Nether distance uses horizontal coordinates and scales equipment");

            custom = EntityTypes.ZOMBIE.create(overworld, EntitySpawnReason.COMMAND);
            require(custom != null, "custom variant fixture entity is created");
            custom.load(net.minecraft.world.level.storage.TagValueInput.create(ProblemReporter.DISCARDING,
                    overworld.registryAccess(), summonMarker()));
            custom.setPos(10_000, 80, 0);
            PhaseleonZombie.prepareTracking(custom);
            require(PhaseleonZombie.isPhase(custom), "forced Phaseleon attachment is selected");
            MobEquipmentScaling.captureSpawnDistance(custom);
            MobEquipmentScaling.initializeAtTracking(custom);
            require(custom.getItemBySlot(EquipmentSlot.HEAD).isEmpty()
                            && custom.getItemBySlot(EquipmentSlot.CHEST).isEmpty()
                            && custom.getItemBySlot(EquipmentSlot.LEGS).isEmpty()
                            && custom.getItemBySlot(EquipmentSlot.FEET).isEmpty(),
                    "custom zombie variant is excluded from distance armor");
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
        } finally {
            discard(near); discard(far); discard(endSkeleton); discard(custom); discard(netherZombie);
            discard(iron); discard(diamond); discard(heavy); discard(reloaded);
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

    private static Skeleton selectedSkeleton(ServerLevel level, double x, boolean near) {
        for (long seed = 0; seed < 128; seed++) {
            Skeleton skeleton = createSkeleton(level, x, seed);
            skeleton.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
            ((SkeletonWeaponGoalAccess) skeleton).gv2$reassessWeaponGoal();
            skeleton.getRandom().setSeed(seed);
            MobEquipmentScaling.initializeAtTracking(skeleton);
            boolean desiredRole = near ? skeleton.getMainHandItem().isEmpty() : skeleton.getMainHandItem().is(Items.IRON_SWORD);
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

    private static boolean hasGoal(Skeleton skeleton, Class<?> goalType) {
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

    private static ItemStack[] copyEquipment(Skeleton skeleton) {
        return new ItemStack[]{skeleton.getItemBySlot(EquipmentSlot.HEAD).copy(),
                skeleton.getItemBySlot(EquipmentSlot.CHEST).copy(), skeleton.getItemBySlot(EquipmentSlot.LEGS).copy(),
                skeleton.getItemBySlot(EquipmentSlot.FEET).copy(), skeleton.getMainHandItem().copy()};
    }

    private static boolean equipmentMatches(ItemStack[] expected, Skeleton actual) {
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
        return ((dev.govnoshevanie2.probe.mixin.MobEquipmentDropAccess) mob).gv2$baseExperienceReward(level);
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
    }
}
