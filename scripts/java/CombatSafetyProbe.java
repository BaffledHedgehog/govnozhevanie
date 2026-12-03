package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.ChunkPos;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Internal one-shot native combat safety probe. */
public final class CombatSafetyProbe implements ModInitializer {
    private static final int X = 30_004, Y = 200, Z = 30_004;
    private final Path result = Path.of(System.getProperty("gv2.combatResult", "combat-safety-result.json"));
    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final Map<ChunkPos, Boolean> forcedBefore = new LinkedHashMap<>();
    private final List<net.minecraft.server.level.ServerPlayer> fakePlayers = new ArrayList<>();
    private final List<String> checks = new ArrayList<>(), errors = new ArrayList<>();
    private MinecraftServer server;
    private ServerLevel level;
    private boolean done;
    private boolean checksComplete;
    private int cleanupTicks;
    private int warmupTicks;
    private VulnerableProbePlayer aimedVictim;
    private float aimedHealth;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s; level = s.overworld();
            ServerTickEvents.END_SERVER_TICK.register(this::tick);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> { if (s == server && !done) cleanup(); });
    }

    private void tick(MinecraftServer tickingServer) {
        if (done || tickingServer != server) return;
        if (checksComplete) {
            if (--cleanupTicks <= 0) {
                try {
                    require(aimedVictim != null && aimedVictim.getHealth() < aimedHealth,
                            "native wand onUseTick aims at and damages a survival player after charge");
                    finish("PASS");
                } catch (Throwable failure) {
                    errors.add(failure.toString());
                    finish("FAIL");
                }
            }
            return;
        }
        try {
            forceChunk(X >> 4, Z >> 4);
            forceChunk((X + 8) >> 4, Z >> 4);
            forceChunk(-600 >> 4, 480 >> 4);
            // Synchronous chunk access precedes native entity-ticking visibility.
            // Let forced chunks integrate before querying newly added actors.
            if (++warmupTicks < 60) return;
            wandDurability();
            circleTargets();
            VulnerableProbePlayer player = vulnerablePlayer("combat-probe");
            ResonanceChecks.blast(level, player);
            checks.add("native resonant creeper blast target and block/container safety");
            ResonanceChecks.creeperTargetIsolation(level);
            checks.add("two creepers keep separate player targets through friendly explosions and still retaliate against other mobs");
            wandPlayerTarget();
            checksComplete = true;
            cleanupTicks = CrimsonCircle.CHARGE_TICKS + 3;
        } catch (Throwable failure) {
            errors.add(failure.getClass().getSimpleName() + ": " + failure.getMessage());
            failure.printStackTrace();
            finish("FAIL");
        }
    }

    private void wandDurability() {
        var floor = new BlockPos(X + 8, Y - 1, Z);
        save(floor);
        level.setBlock(floor, Blocks.STONE.defaultBlockState(), 3);
        var player = fakePlayer("wand-probe");
        player.setPos(X + 8.5, Y, Z + .5);
        player.setYRot(0); player.setXRot(90);
        var stack = Content.BLOOD_WAND.getDefaultInstance();
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        player.startUsingItem(InteractionHand.MAIN_HAND);
        int before = stack.getDamageValue();
        try {
            for (int elapsed = 0; elapsed <= 22; elapsed++)
                Content.BLOOD_WAND.onUseTick(level, player, stack, 72_000 - elapsed);
            int emitted = stack.getDamageValue() - before;
            require(emitted == 2, "wand onUseTick emits at use ticks 20 and 22 with one durability per circle");
            require(BloodWandItem.circleInLine(19) == -1 && BloodWandItem.circleInLine(20) == 0
                    && BloodWandItem.circleInLine(21) == -1 && BloodWandItem.circleInLine(22) == 1,
                    "wand startup and two-tick cadence match native callbacks");
        } finally {
            player.stopUsingItem(); removeFakePlayer(player); restore(floor);
        }
    }

    private void circleTargets() {
        var center = new Vec3(X + .5, Y, Z + .5);
        var owner = vulnerablePlayer("circle-owner"); owner.setPos(center.add(-4, 0, 0));
        var victim = new Zombie(level); victim.setNoAi(true); victim.setPos(center.add(1.5, 0, 0));
        var player = vulnerablePlayer("circle-victim"); player.setPos(center);
        var item = new ItemEntity(level, center.x, center.y, center.z, new ItemStack(Items.DIAMOND, 3));
        item.setNoGravity(true);
        var stand = EntityTypes.ARMOR_STAND.create(level, EntitySpawnReason.TRIGGERED);
        var mannequin = EntityTypes.MANNEQUIN.create(level, EntitySpawnReason.TRIGGERED);
        var chestPos = new BlockPos(X, Y, Z + 1);
        save(chestPos);
        if (stand == null || mannequin == null) throw new AssertionError("decorative entity construction failed");
        stand.setPos(center); mannequin.setPos(center);
        level.addFreshEntity(victim); level.addFreshEntity(item);
        level.addFreshEntity(stand); level.addFreshEntity(mannequin);
        level.setBlock(chestPos, Blocks.CHEST.defaultBlockState(), 3);
        boolean oldPvp = level.getGameRules().get(net.minecraft.world.level.gamerules.GameRules.PVP);
        level.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.PVP, true, server);
        try {
            var container = level.getBlockEntity(chestPos);
            if (!(container instanceof net.minecraft.world.Container inventory))
                throw new AssertionError("circle fixture chest has no container");
            inventory.setItem(0, new ItemStack(Items.DIAMOND, 3));
            float mobHealth = victim.getHealth(), playerHealth = player.getHealth();
            var mobSource = BloodWandItem.damageSource(owner, Content.BLOOD_WAND.getDefaultInstance());
            var circle = new CrimsonCircle(owner, center, 2, mobSource, 7, false, 0);
            try {
                boolean ended = false;
                for (int tick = 0; tick < CrimsonCircle.CHARGE_TICKS; tick++) ended = circle.tick();
                if (ended) throw new AssertionError("circle ended before its 32-tick charge");
            } finally { circle.close(); }
            require(victim.getHealth() < mobHealth, "wand circle damages a mob after 32 charge ticks");
            require(player.getHealth() < playerHealth, "wand circle damages a survival player after 32 charge ticks");
            float playerAfter = player.getHealth(), mobAfter = victim.getHealth();
            try (var next = new CrimsonCircle(owner, center, 2, mobSource, 7, false, 0)) {
                for (int tick = 0; tick < CrimsonCircle.CHARGE_TICKS; tick++) next.tick();
            }
            require(player.getHealth() < playerAfter && victim.getHealth() < mobAfter,
                    "wand damage bypasses existing hit cooldown for both players and mobs");
            player.setHealth(20);
            level.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.PVP, false, server);
            strike(owner, center, mobSource);
            require(player.getHealth() == 20, "native PvP-disabled rule rejects wand damage to another player");
            level.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.PVP, true, server);
            var board = level.getScoreboard();
            var oldOwnerTeam = board.getPlayersTeam(owner.getScoreboardName());
            var oldVictimTeam = board.getPlayersTeam(player.getScoreboardName());
            var team = board.addPlayerTeam("gv2_" + UUID.randomUUID().toString().substring(0, 8));
            team.setAllowFriendlyFire(false);
            try {
                board.addPlayerToTeam(owner.getScoreboardName(), team);
                board.addPlayerToTeam(player.getScoreboardName(), team);
                strike(owner, center, mobSource);
                require(player.getHealth() == 20, "native team friendly-fire rule rejects wand damage");
            } finally {
                board.removePlayerFromTeam(owner.getScoreboardName(), team);
                board.removePlayerFromTeam(player.getScoreboardName(), team);
                if (oldOwnerTeam != null) board.addPlayerToTeam(owner.getScoreboardName(), oldOwnerTeam);
                if (oldVictimTeam != null) board.addPlayerToTeam(player.getScoreboardName(), oldVictimTeam);
                board.removePlayerTeam(team);
            }
            require(item.isAlive() && item.getItem().getCount() == 3, "crimson circle leaves dropped items untouched");
            require(stand.isAlive() && mannequin.isAlive(), "crimson circle leaves armor stands and mannequins untouched");
            require(level.getBlockEntity(chestPos) instanceof net.minecraft.world.Container contents
                    && contents.getItem(0).is(Items.DIAMOND) && contents.getItem(0).getCount() == 3,
                    "crimson circle leaves container block entities untouched");
        } finally {
            level.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.PVP, oldPvp, server);
            removeFakePlayer(owner); removeFakePlayer(player);
            victim.discard(); item.discard(); stand.discard(); mannequin.discard();
            restore(chestPos);
        }
    }

    private static void strike(net.minecraft.server.level.ServerPlayer owner, Vec3 center,
                               net.minecraft.world.damagesource.DamageSource source) {
        try (var circle = new CrimsonCircle(owner, center, 2, source, 7, false, 0)) {
            for (int tick = 0; tick < CrimsonCircle.CHARGE_TICKS; tick++) circle.tick();
        }
    }

    private void wandPlayerTarget() {
        var caster = fakePlayer("wand-pvp-caster");
        caster.setPos(X + .5, Y, Z - 7.5);
        caster.setYRot(0); caster.setXRot(0);
        aimedVictim = vulnerablePlayer("wand-pvp-target");
        aimedVictim.setPos(X + .5, Y, Z + .5);
        var floor = new BlockPos(X, Y - 1, Z);
        save(floor);
        level.setBlock(floor, Blocks.STONE.defaultBlockState(), 3);
        var aim = LoadedRay.aim(caster);
        require(aim.distanceTo(aimedVictim.getBoundingBox().getCenter()) < 2,
                "loaded-only wand ray stops at another player rather than passing through");
        aimedHealth = aimedVictim.getHealth();
        var wand = Content.BLOOD_WAND.getDefaultInstance();
        caster.setItemInHand(InteractionHand.MAIN_HAND, wand);
        Content.BLOOD_WAND.onUseTick(level, caster, wand, 72_000 - 22);
    }

    private void save(BlockPos pos) { originals.putIfAbsent(pos.immutable(), level.getBlockState(pos)); }
    private FakePlayer fakePlayer(String name) {
        var player = FakePlayer.get(level, new GameProfile(UUID.randomUUID(), name));
        player.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
        level.addNewPlayer(player);
        fakePlayers.add(player);
        return player;
    }
    private VulnerableProbePlayer vulnerablePlayer(String name) {
        var player = new VulnerableProbePlayer(level, new GameProfile(UUID.randomUUID(), name));
        player.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
        level.addNewPlayer(player);
        fakePlayers.add(player);
        return player;
    }
    private void removeFakePlayer(net.minecraft.server.level.ServerPlayer player) {
        if (fakePlayers.remove(player)) level.removePlayerImmediately(player,
                net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
    }
    private void forceChunk(int x, int z) {
        var chunk = new ChunkPos(x, z);
        boolean wasForced = level.getForceLoadedChunks().contains(chunk.pack());
        forcedBefore.putIfAbsent(chunk, wasForced);
        if (!wasForced) level.setChunkForced(x, z, true);
        level.getChunk(x, z);
    }
    private void restore(BlockPos pos) {
        BlockState state = originals.remove(pos);
        if (state != null) level.setBlock(pos, state, 3);
    }
    private void require(boolean passed, String name) {
        if (!passed) throw new AssertionError(name);
        checks.add(name);
    }
    private void finish(String status) {
        done = true;
        cleanup();
        var json = new com.google.gson.JsonObject();
        json.addProperty("status", status);
        json.add("checks", new com.google.gson.Gson().toJsonTree(checks));
        json.add("errors", new com.google.gson.Gson().toJsonTree(errors));
        try { Files.writeString(result, json.toString()); }
        catch (Exception e) { System.err.println("GV2_COMBAT_RESULT_WRITE_FAILED " + e); }
        System.out.println("GV2_COMBAT_SAFETY " + json);
        if (server != null) server.halt(false);
    }
    private void cleanup() {
        if (level != null) originals.forEach((pos, state) -> level.setBlock(pos, state, 3));
        originals.clear();
        if (level != null) for (var player : List.copyOf(fakePlayers)) removeFakePlayer(player);
        if (level != null) forcedBefore.forEach((chunk, wasForced) -> {
            if (!wasForced) level.setChunkForced(chunk.x(), chunk.z(), false);
        });
        forcedBefore.clear();
    }
}
