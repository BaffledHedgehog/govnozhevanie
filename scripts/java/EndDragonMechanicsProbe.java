package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.boss.enderdragon.*;
import net.minecraft.world.entity.boss.enderdragon.phases.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Endermite;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.hurtingprojectile.DragonFireball;
import net.minecraft.world.level.*;
import net.minecraft.world.phys.*;
import dev.govnoshevanie2.endprobe.mixin.EndDragonProjectileAccess;
import dev.govnoshevanie2.endprobe.mixin.EndDragonContactAccess;
import dev.govnoshevanie2.endprobe.mixin.EndDragonStrafeAccess;
import java.nio.file.*;
import java.util.*;

/** Native phases, entity lifetime, collision and damage checks; no player-facing command. */
public final class EndDragonMechanicsProbe implements ModInitializer {
    private ServerLevel level;
    private EnderDragon boss;
    private ServerPlayer actor;
    private final List<net.minecraft.world.level.ChunkPos> forced = new ArrayList<>();
    private final List<String> checks = new ArrayList<>();
    private final List<Entity> spawned = new ArrayList<>();
    private int ticks;
    private static final double BASE_X = 1288.5, BASE_Y = 110, BASE_Z = 1288.5;
    private final AABB area = new AABB(BASE_X-80, 65, BASE_Z-80, BASE_X+80, 180, BASE_Z+80);
    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            try {
                if (++ticks == 80) {
                    level = server.getLevel(Level.END);
                    for (int x = 78; x <= 82; x++) for (int z = 78; z <= 82; z++) {
                        if (level.setChunkForced(x, z, true)) forced.add(new ChunkPos(x, z));
                        level.getChunk(x, z);
                    }
                } else if (ticks == 100) {
                    actor = ProbeActors.create(level, new GameProfile(UUID.randomUUID(), "GV2DragonProbe"));
                    actor.setGameMode(GameType.SURVIVAL);
                    actor.getAbilities().invulnerable = true;
                    actor.updateOptions(new ClientInformation("en_us", 2, net.minecraft.world.entity.player.ChatVisiblity.FULL,
                            true, 0, net.minecraft.world.entity.HumanoidArm.RIGHT, false, true, ParticleStatus.ALL));
                    actor.setPos(BASE_X, BASE_Y, BASE_Z-20);
                    level.addNewPlayer(actor);
                    boss = EntityTypes.ENDER_DRAGON.create(level, EntitySpawnReason.TRIGGERED);
                    boss.snapTo(BASE_X, BASE_Y, BASE_Z, 0, 0);
                    boss.setFightOrigin(new BlockPos((int)BASE_X, 0, (int)BASE_Z));
                    boss.setNoAi(true);
                    boss.getPhaseManager().setPhase(EnderDragonPhase.HOVERING);
                    add(boss);
                    boss.setNoAi(false); boss.aiStep(); boss.setNoAi(true);
                } else if (ticks == 105) testCopies();
                else if (ticks == 110) { testFireballs(); testMites(); testCharge(); finish(server, null); }
            } catch (Throwable failure) { failure.printStackTrace(); finish(server, failure); }
        });
    }
    private void testCopies() {
        EndDragonMechanics.spawnCopies(boss, level, 5);
        var copies = copies();
        require(copies.size() == 5, "five copies are real native dragons");
        for (var copy : copies) {
            require(copy.getHealth() == 1 && copy.getMaxHealth() == 1, "phantom has one HP");
            require(copy.getDragonFight() == null && copy.nearestCrystal == null, "phantom has no fight, bossbar or healing crystal");
            copy.getPhaseManager().setPhase(EnderDragonPhase.STRAFE_PLAYER);
            require(copy.getPhaseManager().getCurrentPhase().getPhase() == EnderDragonPhase.HOLDING_PATTERN, "phantom rejects firing phase");
            copy.getPhaseManager().setPhase(EnderDragonPhase.LANDING_APPROACH);
            require(copy.getPhaseManager().getCurrentPhase().getPhase() == EnderDragonPhase.HOLDING_PATTERN, "phantom rejects portal approach");
        }
        var victim = copies.getFirst();
        int lootBefore = level.getEntitiesOfClass(ItemEntity.class, area).size();
        int xpBefore = level.getEntitiesOfClass(ExperienceOrb.class, area).size();
        victim.hurt(level, victim.head, level.damageSources().playerAttack(actor), 2);
        require(victim.isRemoved() && victim.dragonDeathTime == 0, "phantom disappears immediately without death animation");
        require(lootBefore == level.getEntitiesOfClass(ItemEntity.class, area).size()
                && xpBefore == level.getEntitiesOfClass(ExperienceOrb.class, area).size(), "phantom produces neither loot nor XP");
        boss.getPhaseManager().setPhase(EnderDragonPhase.LANDING_APPROACH);
        require(copies.stream().allMatch(Entity::isRemoved), "all copies disappear when real dragon approaches portal");
        boss.getPhaseManager().setPhase(EnderDragonPhase.HOVERING);
        EndDragonMechanics.spawnCopies(boss, level, 0);
        require(copies().isEmpty(), "zero-copy wave is supported");
    }
    private List<EnderDragon> copies() {
        return level.getEntitiesOfClass(EnderDragon.class, area,
                d -> !d.isRemoved() && EndDragonMechanics.isPhantom(d));
    }
    private void testFireballs() {
        boss.snapTo(BASE_X, BASE_Y, BASE_Z, 0, 0);
        actor.setPos(BASE_X, BASE_Y, BASE_Z-20);
        var strafe = boss.getPhaseManager().getPhase(EnderDragonPhase.STRAFE_PLAYER);
        strafe.setTarget(actor);
        ((EndDragonStrafeAccess)strafe).charge(5);
        ((EndDragonStrafeAccess)strafe).targetLocation(new Vec3(BASE_X, BASE_Y, BASE_Z-20));
        var before = new HashSet<>(level.getEntitiesOfClass(DragonFireball.class, area));
        strafe.doServerTick(level);
        var balls = level.getEntitiesOfClass(DragonFireball.class, area, b -> !before.contains(b));
        require(balls.size() == 8, "native dragon shot creates primary plus seven additional fireballs (actual " + balls.size() + ")");
        var first = balls.getFirst();
        var axis = new Vec3(actor.getX()-first.getX(), actor.getY(.5)-first.getY(), actor.getZ()-first.getZ()).normalize();
        for (var ball : balls) {
            require(ball.getOwner() == boss, "burst keeps native dragon ownership");
            require(!((EndDragonProjectileAccess)ball).canHit(boss), "fireball cannot collide with dragon entity");
            for (var part : boss.getSubEntities()) require(!((EndDragonProjectileAccess)ball).canHit(part), "fireball cannot collide with any dragon part");
            double dot = Math.clamp(axis.dot(ball.getDeltaMovement().normalize()), -1, 1);
            require(Math.acos(dot) <= Math.toRadians(15.001), "additional fireball stays in 15-degree cone");
            ball.discard();
        }
    }
    private void testMites() {
        Endermite mite = EndDragonMechanics.launchMite(level, boss, actor);
        require(mite != null && EndDragonMechanics.isDragonMite(mite), "native dragon endermite spawns");
        spawned.add(mite);
        require(Math.abs(mite.getDeltaMovement().length() - 1) < 1e-8, "endermite launches at unit speed");
        float hp = mite.getHealth(); Vec3 motion = mite.getDeltaMovement();
        require(!mite.hurtServer(level, level.damageSources().mobAttack(boss), 20) && mite.getHealth() == hp,
                "dragon cannot damage its endermites");
        ((EndDragonContactAccess)boss).gv2$knockBack(level, new ArrayList<>(List.of(mite)));
        require(mite.getDeltaMovement().equals(motion), "native dragon wing knockback leaves its endermites untouched");
        mite.hurtServer(level, level.damageSources().playerAttack(actor), 1);
        require(mite.getHealth() < hp, "dragon endermites remain vulnerable to players");
    }
    private void testCharge() {
        boss.setNoAi(false);
        boss.getPhaseManager().setPhase(EnderDragonPhase.HOLDING_PATTERN);
        long now = level.getGameTime();
        EndDragonMechanics.beforeTick(boss);
        try {
            level.getServer().getWorldData().overworldData().setGameTime(now + 1000);
            EndDragonMechanics.beforeTick(boss);
            require(boss.getPhaseManager().getCurrentPhase().getPhase() == EnderDragonPhase.CHARGING_PLAYER,
                    "real dragon selects native charging phase after its sparse cooldown");
            require(boss.getPhaseManager().getPhase(EnderDragonPhase.CHARGING_PLAYER).getFlyTargetLocation()
                    .distanceTo(actor.getBoundingBox().getCenter()) < .001, "charge aims at a real survival player");
        } finally { level.getServer().getWorldData().overworldData().setGameTime(now); boss.setNoAi(true); }
    }
    private void add(Entity entity) { if (!level.addFreshEntity(entity)) throw new AssertionError("spawn rejected"); spawned.add(entity); }
    private void require(boolean valid, String text) { if (!valid) throw new AssertionError(text); if (!checks.contains(text)) checks.add(text); }
    private boolean done;
    private void finish(net.minecraft.server.MinecraftServer server, Throwable failure) {
        if (done) return; done = true;
        if (level != null) {
            for (var copy : copies()) copy.discard();
            for (var entity : spawned) entity.discard();
            if (actor != null) level.removePlayerImmediately(actor, Entity.RemovalReason.DISCARDED);
            for (var chunk : forced) level.setChunkForced(chunk.x(), chunk.z(), false);
        }
        try {
            var result = new LinkedHashMap<String,Object>(); result.put("status", failure == null ? "PASS" : "FAIL");
            result.put("checks", checks); if (failure != null) result.put("error", failure.toString());
            Files.writeString(Path.of(System.getProperty("gv2.dragonResult")), new GsonBuilder().setPrettyPrinting().create().toJson(result));
            System.out.println("GV2_DRAGON_PROBE " + result);
        } catch (Exception output) { output.printStackTrace(); }
        server.halt(false);
    }
}
