package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Console-only native XP-orb merge, persistence, pickup, and Mending probe. */
public final class ExperienceOrbMergeProbe implements ModInitializer {
    private final List<String> checks = new ArrayList<>();
    private final List<ExperienceOrb> orbs = new ArrayList<>();
    private final List<ServerPlayer> players = new ArrayList<>();
    private ServerLevel level;
    private boolean wasForced, started, done;
    private int ticks, waitTicks;
    private ExperienceOrb first, second, overflowFirst, overflowSecond;
    private final List<Mob> mobs = new ArrayList<>();
    private boolean waitingForDeath;
    private int deathTicks;
    private long expectedDeathExperience;
    private static final AABB DEATH_AREA = new AABB(0, 235, 0, 16, 275, 16);

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            level = server.overworld();
            long key = ChunkPos.pack(0, 0);
            wasForced = level.getForceLoadedChunks().contains(key);
            if (!wasForced) level.setChunkForced(0, 0, true);
            level.getChunk(0, 0);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> tick(server));
    }

    private void tick(MinecraftServer server) {
        if (done || level == null) return;
        try {
            if (++ticks < 40) return;
            if (waitingForDeath) {
                if (++deathTicks < 24) return;
                var drops = level.getEntitiesOfClass(ExperienceOrb.class, DEATH_AREA);
                long total = drops.stream().mapToLong(ExperienceOrbMerge::totalExperience).sum();
                check(total == expectedDeathExperience,
                        "native deaths of geared piglin and zombified piglin drop exact scaled XP: " + total);
                var collector = player(server, "PiglinXPCollector");
                for (var drop : drops) {
                    collector.takeXpDelay = 0;
                    drop.playerTouch(collector);
                    check(drop.isRemoved(), "native piglin XP orb fully consumed");
                }
                check(collector.totalExperience == total, "native piglin XP pickup preserves total reward");
                finish(server);
                return;
            }
            if (!started) {
                started = true;
                createFixtures();
                return;
            }
            boolean merged = first.isRemoved() ^ second.isRemoved();
            boolean overflowStayedSeparate = !overflowFirst.isRemoved() && !overflowSecond.isRemoved();
            if (!merged || !overflowStayedSeparate) {
                if (++waitTicks < 25) return;
                throw new AssertionError("native merge timeout: merged=" + merged
                        + ", overflowStayedSeparate=" + overflowStayedSeparate
                        + ", positions=" + first.position() + "/" + second.position()
                        + ", ticks=" + first.tickCount + "/" + second.tickCount
                        + ", helper=" + ExperienceOrbMerge.canMerge(first, second)
                        + ", query=" + level.getEntities(first, first.getBoundingBox().inflate(3), e -> e == second).size());
            }
            verifyMergedOrb();
            verifyOverflowPair();
            verifyPickup(server);
            verifyCountedPickup(server);
            verifyMending(server);
            verifyDrillDrops(server);
            createPiglinDeaths(server);
            waitingForDeath = true;
        } catch (Throwable failure) {
            failure.printStackTrace();
            checks.add("FAIL: " + failure.getClass().getSimpleName() + ": " + failure.getMessage());
            finish(server);
        }
    }

    private void createFixtures() {
        var firstPos = new Vec3(8.5, 220, 8.5);
        var overflowPos = new Vec3(12.5, 220, 14.5);
        first = orb(firstPos, 7); setCount(first, 3); setAge(first, 120);
        second = orb(firstPos.add(2.5, 0, 0), 5); setCount(second, 2); setAge(second, 20);
        overflowFirst = orb(overflowPos, Integer.MAX_VALUE);
        overflowSecond = orb(overflowPos.add(.35, 0, 0), 1);
        check(level.addFreshEntity(first) && level.addFreshEntity(second), "native merge pair added to world");
        check(level.addFreshEntity(overflowFirst) && level.addFreshEntity(overflowSecond), "overflow pair added to world");
    }

    private ExperienceOrb orb(Vec3 position, int value) {
        var orb = new ExperienceOrb(level, position.x, position.y, position.z, value);
        orb.setNoGravity(true);
        orb.setDeltaMovement(Vec3.ZERO);
        orbs.add(orb);
        return orb;
    }

    private static void setCount(ExperienceOrb orb, int count) {
        ((ExperienceOrbMergeAccess) (Object) orb).govnoshevanie2$setCount(count);
    }

    private static void setAge(ExperienceOrb orb, int age) {
        ((ExperienceOrbMergeAccess) (Object) orb).govnoshevanie2$setAge(age);
    }

    private void verifyMergedOrb() {
        var merged = first.isRemoved() ? second : first;
        check(merged.getValue() == 31 && ((ExperienceOrbMergeAccess) (Object) merged).govnoshevanie2$getCount() == 1
                        && ExperienceOrbMerge.totalExperience(merged) == 31,
                "unequal native value/count stacks at 2.5 blocks merge to exact XP 31 with pickup count one");
        var saved = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        merged.saveWithoutId(saved);
        var reloaded = EntityTypes.EXPERIENCE_ORB.create(level, EntitySpawnReason.LOAD);
        orbs.add(reloaded);
        reloaded.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved.buildResult()));
        check(reloaded.getValue() == 31 && ((ExperienceOrbMergeAccess) (Object) reloaded).govnoshevanie2$getCount() == 1,
                "merged orb value/count survive native save and reload");
        reloaded.discard();
    }

    private void verifyOverflowPair() {
        check(!overflowFirst.isRemoved() && !overflowSecond.isRemoved()
                        && overflowFirst.getValue() == Integer.MAX_VALUE && overflowSecond.getValue() == 1,
                "aggregate above the int payout limit remains as separate orbs");
    }

    private void verifyPickup(MinecraftServer server) {
        var merged = first.isRemoved() ? second : first;
        var player = player(server, "OrbMergePickup");
        merged.playerTouch(player);
        check(merged.isRemoved() && player.totalExperience == 31,
                "one native pickup grants the merged orb's exact 31 XP");
        player.discard();
    }

    private void verifyMending(MinecraftServer server) {
        var player = player(server, "OrbMergeMending");
        var sword = new ItemStack(Items.DIAMOND_SWORD);
        sword.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.MENDING), 1);
        sword.setDamageValue(20);
        player.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, sword);
        var orb = orb(new Vec3(8.5, 80, 8.5), 8);
        check(level.addFreshEntity(orb), "Mending orb added to world");
        orb.playerTouch(player);
        check(player.getMainHandItem().getDamageValue() == 16 && player.totalExperience == 0,
                "eight XP repairs four durability at the existing four-times Mending cost");
        player.discard();
    }

    private void verifyCountedPickup(MinecraftServer server) {
        var player = player(server, "CountedOrbPickup");
        var counted = orb(new Vec3(8.5, 250, 8.5), 1);
        setCount(counted, 512);
        check(level.addFreshEntity(counted), "counted native spawn orb added");
        counted.playerTouch(player);
        check(counted.isRemoved() && player.totalExperience == 512,
                "one native pickup grants all 512 XP stored in a small counted orb");
        player.discard();
        player = player(server, "LargeCountedOrbPickup");
        counted = orb(new Vec3(8.5, 250, 8.5), 2477);
        setCount(counted, 100);
        var saved = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        counted.saveWithoutId(saved);
        var reloaded = EntityTypes.EXPERIENCE_ORB.create(level, EntitySpawnReason.LOAD);
        orbs.add(reloaded);
        reloaded.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved.buildResult()));
        check(ExperienceOrbMerge.totalExperience(reloaded) == 247700,
                "large counted orb survives native save without short overflow");
        check(level.addFreshEntity(reloaded), "large counted orb added");
        reloaded.playerTouch(player);
        check(reloaded.isRemoved() && player.totalExperience == 247700,
                "one native pickup grants all 247700 XP stored in a counted orb");
        var wide = orb(new Vec3(8.5, 250, 8.5), 1_000_003);
        saved = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        wide.saveWithoutId(saved);
        reloaded = EntityTypes.EXPERIENCE_ORB.create(level, EntitySpawnReason.LOAD);
        orbs.add(reloaded);
        reloaded.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved.buildResult()));
        check(reloaded.getValue() == 1_000_003 && ExperienceOrbMerge.totalExperience(reloaded) == 1_000_003,
                "wide merged value survives native save without truncation");
        var delayed = orb(new Vec3(8.5, 250, 8.5), 3);
        setCount(delayed, 50);
        player.takeXpDelay = 2;
        delayed.playerTouch(player);
        check(ExperienceOrbMerge.totalExperience(delayed) == 150 && player.totalExperience == 247700,
                "pickup delay never consumes counted XP before native acceptance");
        player.discard();
    }

    private void verifyDrillDrops(MinecraftServer server) {
        var output = new Vec3(4, 230, 4);
        var area = new AABB(0, 225, 0, 7, 234, 7);
        var tool = new ItemStack(Items.NETHERITE_PICKAXE);
        try (var scope = MiningDrops.open(level, output, stack -> true)) {
            for (int i = 0; i < 128; i++)
                Blocks.COAL_ORE.defaultBlockState().spawnAfterBreak(level, new BlockPos(1, 200, 1), tool, true);
        }
        var drops = level.getEntitiesOfClass(ExperienceOrb.class, area);
        long total = drops.stream().mapToLong(ExperienceOrbMerge::totalExperience).sum();
        check(total > 50, "living drill native coal XP path produces routed experience");
        check(drops.stream().allMatch(drop -> drop.getValue() == ExperienceOrbMerge.totalExperience(drop)),
                "spawn-merged drill XP exposes its full value to the vanilla client");
        var player = player(server, "DrillXPCollector");
        for (var drop : drops) {
            player.takeXpDelay = 0;
            drop.playerTouch(player);
            check(drop.isRemoved(), "one pickup fully consumes each native drill XP orb");
        }
        check(player.totalExperience == total, "native drill XP total is preserved through pickup");
        player.discard();
    }

    private void createPiglinDeaths(MinecraftServer server) {
        var killer = player(server, "GearedPiglinKill");
        int i = 0;
        for (var type : List.of(EntityTypes.PIGLIN, EntityTypes.ZOMBIFIED_PIGLIN)) {
            Mob mob = type.create(level, EntitySpawnReason.COMMAND);
            mobs.add(mob);
            mob.setPos(5 + i++ * 7, 260, 5);
            mob.setNoAi(true);
            mob.setPersistenceRequired();
            check(level.addFreshEntity(mob), "native piglin fixture added");
            for (var slot : EquipmentSlot.values()) mob.setItemSlot(slot, ItemStack.EMPTY);
            mob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.NETHERITE_HELMET));
            mob.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.NETHERITE_CHESTPLATE));
            mob.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.NETHERITE_LEGGINGS));
            mob.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.NETHERITE_BOOTS));
            var sword = new ItemStack(Items.NETHERITE_SWORD);
            sword.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS), 100);
            mob.setItemSlot(EquipmentSlot.MAINHAND, sword);
            for (var slot : EquipmentSlot.values()) mob.setDropChance(slot, 2.0F);
            int expected = MobEquipmentScaling.scaleExperience(mob, 5);
            int actual = mob.getExperienceReward(level, killer);
            check(expected > 100 && actual == expected,
                    "species XP override respects gear multiplier for " + type + ": expected=" + expected + ", actual=" + actual);
            expectedDeathExperience += expected;
            mob.hurtServer(level, level.damageSources().playerAttack(killer), 100_000);
            check(mob.isDeadOrDying(), "native player attack kills geared piglin");
        }
    }

    private ServerPlayer player(MinecraftServer server, String name) {
        var profile = new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(java.nio.charset.StandardCharsets.UTF_8)), name);
        var player = ProbeActors.create(server.overworld(), profile);
        players.add(player);
        return player;
    }

    private void check(boolean passed, String name) {
        checks.add((passed ? "PASS: " : "FAIL: ") + name);
        if (!passed) throw new AssertionError(name);
    }

    private void finish(MinecraftServer server) {
        done = true;
        for (var orb : orbs) if (!orb.isRemoved()) orb.discard();
        if (level != null) {
            for (var orb : level.getEntitiesOfClass(ExperienceOrb.class, DEATH_AREA)) orb.discard();
            for (var item : level.getEntitiesOfClass(ItemEntity.class, DEATH_AREA)) item.discard();
        }
        for (var mob : mobs) if (!mob.isRemoved()) mob.discard();
        for (var player : players) if (!player.isRemoved()) player.discard();
        if (!wasForced && level != null) level.setChunkForced(0, 0, false);
        var report = new LinkedHashMap<String, Object>();
        report.put("status", checks.stream().noneMatch(entry -> entry.startsWith("FAIL:")) ? "PASS" : "FAIL");
        report.put("checks", checks);
        try {
            Path output = Path.of(System.getProperty("gv2.orbMergeResult", ".tools/xp-orb-merge.json"))
                    .toAbsolutePath().normalize();
            if (output.getParent() != null) Files.createDirectories(output.getParent());
            Files.writeString(output, new GsonBuilder().setPrettyPrinting().create().toJson(report) + "\n");
            System.out.println("GV2_EXPERIENCE_ORB_MERGE " + new GsonBuilder().create().toJson(Map.of("status", report.get("status"), "checks", checks)));
        } catch (Exception outputError) { outputError.printStackTrace(); }
        if (!Boolean.getBoolean("gv2.probesNoHalt")) server.halt(false);
    }
}
