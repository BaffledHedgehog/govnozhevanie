package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import dev.govnoshevanie2.dragonprobe.mixin.DragonRepeatRewardsFightAccess;
import dev.govnoshevanie2.dragonprobe.mixin.DragonRepeatRewardsCountAccess;
import dev.govnoshevanie2.dragonprobe.mixin.DragonRepeatRewardsTickAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import com.mojang.authlib.GameProfile;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.end.EnderDragonFight;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Console-only disposable-world check for native Ender Dragon death rewards. */
public final class DragonRepeatRewardsProbe implements ModInitializer {
    private static final BlockPos ORIGIN = new BlockPos(800, 120, 800);
    private static final AABB AREA = new AABB(ORIGIN).inflate(48, 192, 48);
    private static final Path RESULT = Path.of(System.getProperty("gv2.dragonRewardsResult", "../.tools/dragon-rewards-probe/result.json"));

    private final Map<Long, BlockState> blocks = new HashMap<>(120_000);
    private final Map<ChunkPos, Boolean> forcedChunks = new LinkedHashMap<>();
    private final Set<Entity> preexistingEntities = new HashSet<>();
    private final List<String> checks = new ArrayList<>();
    private ServerLevel level;
    private MinecraftServer server;
    private EnderDragonFight fight;
    private ServerPlayer actor;
    private boolean done;

    @Override public void onInitialize() {
        if (!Boolean.getBoolean("gv2.dragonRewardsProbe")) return;
        ServerLifecycleEvents.SERVER_STARTED.register(started -> {
            server = started;
            level = started.getLevel(Level.END);
            if (level == null) finish(new IllegalStateException("End level unavailable"));
            else ServerTickEvents.END_SERVER_TICK.register(this::runOnce);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
            if (stopping == server && !done) finish(new IllegalStateException("server stopped before probe finished"));
        });
    }

    private void runOnce(MinecraftServer tickingServer) {
        if (done || tickingServer != server) return;
        try {
            runProbe();
            finish(null);
        } catch (Throwable failure) {
            finish(failure);
        }
    }

    private void runProbe() {
        if (!Boolean.TRUE.equals(level.getGameRules().get(net.minecraft.world.level.gamerules.GameRules.MOB_DROPS))) {
            throw new IllegalStateException("mobDrops must be enabled for an experience reward check");
        }
        forceSiteChunks();
        snapshotSite();
        require(findEggBlocks().isEmpty(), "isolated synthetic podium begins without dragon eggs");

        fight = new EnderDragonFight(false, false, false, java.util.Optional.empty(), 0,
                java.util.Optional.empty(), java.util.Optional.empty(), List.of(), List.of());
        fight.init(level, 0L, ORIGIN);
        var access = (DragonRepeatRewardsFightAccess) (Object) fight;

        EnderDragon first = createMainDragon(access);
        Set<ExperienceOrb> orbsBeforeFirst = new HashSet<>(level.getEntitiesOfClass(ExperienceOrb.class, AREA));
        require(orbsBeforeFirst.isEmpty(), "isolated synthetic arena has no pre-existing XP orbs");
        Set<ItemEntity> eggsBeforeFirst = eggItems();
        runNativeDeath(first);
        List<ExperienceOrb> firstOrbs = newExperienceOrbs(orbsBeforeFirst);
        int firstXp = totalExperience(firstOrbs);
        require(firstXp == 12_000, "first native death awards exactly 12,000 XP (actual=" + firstXp + ")");
        require(fight.hasPreviouslyKilledDragon(), "first native death records the persistent prior-victory flag");
        List<BlockPos> firstEggs = findEggBlocks();
        require(firstEggs.size() == 1, "first native death places exactly one podium egg (actual=" + firstEggs.size() + ")");
        require(newEggItems(eggsBeforeFirst).isEmpty(), "first kill does not create an extra egg item");
        discard(firstOrbs);

        EnderDragon repeat = createMainDragon(access);
        Set<ExperienceOrb> orbsBeforeRepeat = new HashSet<>(level.getEntitiesOfClass(ExperienceOrb.class, AREA));
        require(orbsBeforeRepeat.isEmpty(), "first reward orbs were removed before the repeat-kill sample");
        Set<ItemEntity> eggsBeforeRepeat = eggItems();
        runNativeDeath(repeat);
        List<ExperienceOrb> repeatOrbs = newExperienceOrbs(orbsBeforeRepeat);
        int repeatXp = totalExperience(repeatOrbs);
        require(repeatXp == 12_000, "repeat native death awards exactly 12,000 XP (actual=" + repeatXp + ")");
        require(fight.hasPreviouslyKilledDragon(), "repeat death preserves the persistent prior-victory flag");
        int newEggCount = newEggItems(eggsBeforeRepeat).stream().mapToInt(item -> item.getItem().getCount()).sum();
        int retainedEggBlocks = findEggBlocks().size();
        require(retainedEggBlocks + newEggCount == 2,
                "repeat native death preserves the first egg and grants one more (actualTotal="
                        + (retainedEggBlocks + newEggCount) + ")");
        discard(repeatOrbs);

        EnderDragon parent = EntityTypes.ENDER_DRAGON.create(level, EntitySpawnReason.TRIGGERED);
        if (parent == null) throw new IllegalStateException("could not create phantom parent");
        parent.snapTo(ORIGIN.getX(), ORIGIN.getY(), ORIGIN.getZ(), 0, 0);
        EndDragonMechanics.spawnCopies(parent, level, 1);
        List<EnderDragon> phantoms = level.getEntitiesOfClass(EnderDragon.class, AREA,
                dragon -> EndDragonMechanics.isPhantom(dragon) && !dragon.isRemoved());
        require(phantoms.size() == 1, "phantom control dragon is created");
        EnderDragon phantom = phantoms.getFirst();
        actor = ProbeActors.create(level, new GameProfile(UUID.randomUUID(), "GV2RewardProbe"));
        actor.setGameMode(GameType.SURVIVAL);
        actor.getAbilities().invulnerable = true;
        actor.setPos(ORIGIN.getX(), ORIGIN.getY(), ORIGIN.getZ() - 12);
        level.addNewPlayer(actor);
        Set<ExperienceOrb> orbsBeforePhantom = new HashSet<>(level.getEntitiesOfClass(ExperienceOrb.class, AREA));
        Set<ItemEntity> eggsBeforePhantom = eggItems();
        phantom.hurt(level, phantom.head, level.damageSources().playerAttack(actor), 2.0F);
        require(phantom.isRemoved(), "phantom death uses its immediate no-loot death path");
        require(newExperienceOrbs(orbsBeforePhantom).isEmpty(), "phantom death awards zero XP");
        require(newEggItems(eggsBeforePhantom).isEmpty(), "phantom death grants zero dragon eggs");
        parent.discard();
        checks.add("synthetic fight isolated from the End's registered primary fight");
    }

    private EnderDragon createMainDragon(DragonRepeatRewardsFightAccess access) {
        EnderDragon dragon = EntityTypes.ENDER_DRAGON.create(level, EntitySpawnReason.TRIGGERED);
        if (dragon == null) throw new IllegalStateException("could not create main dragon");
        dragon.snapTo(ORIGIN.getX(), ORIGIN.getY() + 80, ORIGIN.getZ(), 0, 0);
        dragon.setNoAi(true);
        dragon.setFightOrigin(ORIGIN);
        dragon.setDragonFight(fight);
        access.gv2$setDragonUUID(dragon.getUUID());
        if (!level.addFreshEntity(dragon)) throw new IllegalStateException("main dragon rejected by End level");
        return dragon;
    }

    private void runNativeDeath(EnderDragon dragon) {
        DragonRepeatRewardsTickAccess access = (DragonRepeatRewardsTickAccess) (Object) dragon;
        for (int tick = 0; tick < 200; tick++) access.gv2$tickDeath();
        if (!dragon.isRemoved()) throw new IllegalStateException("native tickDeath did not remove the dragon at tick 200");
    }

    private List<ExperienceOrb> newExperienceOrbs(Set<ExperienceOrb> before) {
        return level.getEntitiesOfClass(ExperienceOrb.class, AREA,
                orb -> !orb.isRemoved() && !before.contains(orb));
    }

    private int totalExperience(List<ExperienceOrb> orbs) {
        int total = 0;
        for (ExperienceOrb orb : orbs) {
            total += orb.getValue() * ((DragonRepeatRewardsCountAccess) (Object) orb).gv2$getCount();
        }
        return total;
    }

    private Set<ItemEntity> eggItems() {
        return new HashSet<>(level.getEntitiesOfClass(ItemEntity.class, AREA,
                item -> item.getItem().is(Items.DRAGON_EGG)));
    }

    private List<BlockPos> findEggBlocks() {
        BlockPos podium = EnderDragonFight.getPodiumLocation(ORIGIN);
        List<BlockPos> eggs = new ArrayList<>();
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            for (int y = level.getMinY(); y < level.getMaxY(); y++) {
                BlockPos pos = podium.offset(dx, y - podium.getY(), dz);
                if (level.getBlockState(pos).is(Blocks.DRAGON_EGG)) eggs.add(pos);
            }
        }
        return eggs;
    }

    private List<ItemEntity> newEggItems(Set<ItemEntity> before) {
        return level.getEntitiesOfClass(ItemEntity.class, AREA,
                item -> !before.contains(item) && item.getItem().is(Items.DRAGON_EGG));
    }

    private void discard(List<? extends Entity> entities) { entities.forEach(Entity::discard); }

    private void forceSiteChunks() {
        for (int x = 49; x <= 50; x++) for (int z = 49; z <= 50; z++) {
            ChunkPos chunk = new ChunkPos(x, z);
            forcedChunks.put(chunk, level.getForceLoadedChunks().contains(chunk.pack()));
            level.setChunkForced(x, z, true);
            level.getChunkAt(new BlockPos(x * 16, level.getMinY(), z * 16));
        }
    }

    private void snapshotSite() {
        preexistingEntities.addAll(level.getEntitiesOfClass(Entity.class, AREA));
        int minY = level.getMinY(), maxY = level.getMaxY();
        for (int x = ORIGIN.getX() - 8; x <= ORIGIN.getX() + 8; x++) {
            for (int z = ORIGIN.getZ() - 8; z <= ORIGIN.getZ() + 8; z++) {
                for (int y = minY; y < maxY; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (level.getBlockEntity(pos) != null) {
                        throw new IllegalStateException("probe site has a block entity at " + pos);
                    }
                    blocks.put(pos.asLong(), level.getBlockState(pos));
                }
            }
        }
    }

    private void restoreSite() {
        if (level == null || blocks.isEmpty()) return;
        for (Map.Entry<Long, BlockState> entry : blocks.entrySet()) {
            BlockPos pos = BlockPos.of(entry.getKey());
            if (!level.getBlockState(pos).equals(entry.getValue())) level.setBlock(pos, entry.getValue(), 2);
        }
        blocks.clear();
    }

    private void require(boolean valid, String text) {
        if (!valid) throw new IllegalStateException(text);
        checks.add(text);
    }

    private void finish(Throwable failure) {
        if (done) return;
        done = true;
        try {
            if (level != null) {
                if (actor != null) level.removePlayerImmediately(actor, Entity.RemovalReason.DISCARDED);
                for (Entity entity : level.getEntitiesOfClass(Entity.class, AREA)) {
                    if (preexistingEntities.contains(entity)) continue;
                    if (entity instanceof EnderDragon || entity instanceof ExperienceOrb
                            || entity instanceof ItemEntity item && item.getItem().is(Items.DRAGON_EGG)) {
                        entity.discard();
                    }
                }
                restoreSite();
                forcedChunks.forEach((chunk, wasForced) -> level.setChunkForced(chunk.x(), chunk.z(), wasForced));
                forcedChunks.clear();
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("status", failure == null ? "PASS" : "FAIL");
            result.put("checks", checks);
            if (failure != null) result.put("error", failure.toString());
            Files.createDirectories(RESULT.toAbsolutePath().getParent());
            Files.writeString(RESULT, new GsonBuilder().setPrettyPrinting().create().toJson(result));
            System.out.println("[dragon-repeat-rewards-probe] " + result);
        } catch (Throwable outputFailure) {
            if (failure != null) outputFailure.addSuppressed(failure);
            outputFailure.printStackTrace();
        }
        if (server != null) server.halt(false);
    }
}
