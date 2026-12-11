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
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.hurtingprojectile.DragonFireball;
import net.minecraft.world.level.*;
import net.minecraft.world.phys.*;
import dev.govnoshevanie2.endprobe.mixin.EndDragonProjectileAccess;
import dev.govnoshevanie2.endprobe.mixin.EndDragonContactAccess;
import dev.govnoshevanie2.endprobe.mixin.EndDragonStrafeAccess;
import dev.govnoshevanie2.endprobe.mixin.EndDragonCombatFightAccess;
import dev.govnoshevanie2.endprobe.mixin.EndDragonFightCrystalsProbeAccess;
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
    private int chargeRuntimeTicks;
    private int miteWatchTicks;
    private int chargeMotionTicks;
    private boolean chargePhaseSeen;
    private boolean chargeMotionVerified;
    private boolean chargeReachedTarget;
    private boolean landingPhaseSeen;
    private Vec3 chargeTarget;
    private Vec3 chargeStart;
    private double chargeStartDistance;
    private EnderDragon chargeProbe;
    private net.minecraft.world.level.dimension.end.EnderDragonFight chargeFight;
    private Endermite dragonMite;
    private Enderman miteWatcher;
    private static final double BASE_X = 1288.5, BASE_Y = 110, BASE_Z = 1288.5;
    private final AABB area = new AABB(BASE_X-80, 65, BASE_Z-80, BASE_X+80, 180, BASE_Z+80);
    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done) return;
            try {
                if (++ticks == 80) {
                    level = server.getLevel(Level.END);
                    for (int x = 76; x <= 84; x++) for (int z = 76; z <= 84; z++) {
                        // Dedicated probe footprint: retire tickets from an interrupted fixture first.
                        level.setChunkForced(x, z, false);
                        if (level.setChunkForced(x, z, true)) forced.add(new ChunkPos(x, z));
                        level.getChunk(x, z);
                    }
                } else if (ticks == 100) {
                    actor = ProbeActors.create(level, new GameProfile(UUID.randomUUID(), "GV2DragonProbe"));
                    server.getPlayerList().getPlayers().add(actor);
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
                    add(boss);
                    // Initialize dragon part positions once before the explicit native strafe-phase check.
                    boss.setNoAi(false);
                    boss.aiStep();
                    boss.setNoAi(true);
                } else if (ticks == 105) testCopies();
                else if (ticks == 110) {
                    testFireballs(); testMites(); testEndermanMiteTargeting(); startNaturalChargeCheck();
                } else if (chargeProbe != null) tickNaturalCombatChecks(server);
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
        require(boss.distanceToSqr(actor) < 4096, "native strafe fixture places target inside the 64-block firing range");
        require(boss.hasLineOfSight(actor), "native strafe fixture gives the dragon line of sight to its player target");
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
            require(Math.acos(dot) <= Math.toRadians(22.501), "additional fireball stays in 22.5-degree cone");
            ball.discard();
        }
    }
    private void testMites() {
        Endermite mite = EndDragonMechanics.launchMite(level, boss, actor);
        require(mite != null && EndDragonMechanics.isDragonMite(mite), "native dragon endermite spawns");
        dragonMite = mite;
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

    private void testEndermanMiteTargeting() {
        Enderman enderman = EntityTypes.ENDERMAN.create(level, EntitySpawnReason.TRIGGERED);
        require(enderman != null, "native enderman can be created for the dragon-mite target check");
        enderman.snapTo(BASE_X + 3, BASE_Y, BASE_Z + 3, 0, 0);
        add(enderman);
        miteWatcher = enderman;
        require(dragonMite != null && EndDragonMechanics.isDragonMite(dragonMite), "target check uses the dragon mite variant");
        require(!enderman.canAttack(dragonMite), "enderman combat targeting rejects dragon-spawned mites");
    }

    private void startNaturalChargeCheck() {
        boss.discard();
        BlockPos origin = new BlockPos((int)BASE_X, 0, (int)BASE_Z);
        chargeFight = new net.minecraft.world.level.dimension.end.EnderDragonFight(false, false, false,
                java.util.Optional.empty(), 0, java.util.Optional.empty(), java.util.Optional.empty(),
                List.of(), List.of());
        chargeFight.init(level, 0L, origin);
        ((EndDragonFightCrystalsProbeAccess)(Object)chargeFight).gv2$setCrystalsAlive(10);
        chargeProbe = ((EndDragonCombatFightAccess) (Object) chargeFight).gv2$createNativeFightDragon();
        require(chargeProbe != null, "native dragon can be created for the live AI charge check");
        spawned.add(chargeProbe);
        require(chargeProbe.getPhaseManager().getCurrentPhase().getPhase() == EnderDragonPhase.HOLDING_PATTERN,
                "native fight dragon factory initializes its first dragon into holding pattern");
    }

    private void tickNaturalCombatChecks(net.minecraft.server.MinecraftServer server) {
        chargeRuntimeTicks++;
        ((EndDragonFightCrystalsProbeAccess)(Object)chargeFight).gv2$setCrystalsAlive(10);
        require(chargeFight.aliveCrystals() == 10,
                "native combat test keeps all ten End crystals alive during the phase cycle");
        if (miteWatcher != null && !miteWatcher.isRemoved() && dragonMite != null && !dragonMite.isRemoved()) {
            miteWatchTicks++;
            require(miteWatcher.getTarget() != dragonMite,
                    "live enderman AI never targets the dragon-spawned mite (tick=" + miteWatchTicks + ")");
            if (miteWatchTicks >= 40) {
                miteWatcher.discard();
                miteWatcher = null;
                require(true, "dragon mite stayed excluded from native enderman target AI for 40 ticks");
            }
        }
        if (chargeProbe.getPhaseManager().getCurrentPhase().getPhase() == EnderDragonPhase.CHARGING_PLAYER) {
            Vec3 position = chargeProbe.position();
            if (!chargePhaseSeen) {
                chargePhaseSeen = true;
                chargeTarget = chargeProbe.getPhaseManager().getPhase(EnderDragonPhase.CHARGING_PLAYER).getFlyTargetLocation();
                chargeStart = position;
                chargeStartDistance = position.distanceTo(chargeTarget);
                require(chargeTarget.distanceTo(actor.getBoundingBox().getCenter()) < .001,
                        "live dragon AI charge phase targets the nearby survival player");
                require(chargeRuntimeTicks <= 1_000,
                        "live dragon AI enters its charge phase within 1,000 gameplay ticks (actual=" + chargeRuntimeTicks + ")");
            } else if (!chargeMotionVerified && ++chargeMotionTicks >= 5) {
                Vec3 movement = position.subtract(chargeStart);
                Vec3 towardTarget = chargeTarget.subtract(chargeStart).normalize();
                double finalDistance = position.distanceTo(chargeTarget);
                require(movement.dot(towardTarget) > 0 && finalDistance < chargeStartDistance,
                        "native charging phase moves the dragon toward its target (start=" + chargeStartDistance
                                + ", end=" + finalDistance + ")");
                chargeMotionVerified = true;
            }
            if (chargeMotionVerified && position.distanceTo(chargeTarget) <= 12) chargeReachedTarget = true;
        } else if (chargePhaseSeen && !chargeReachedTarget) {
            throw new IllegalStateException("native charge ended before reaching its player target; distance="
                    + chargeProbe.position().distanceTo(chargeTarget));
        }
        var current = chargeProbe.getPhaseManager().getCurrentPhase();
        if (current.getPhase() == EnderDragonPhase.LANDING_APPROACH || current.getPhase() == EnderDragonPhase.LANDING)
            landingPhaseSeen = true;
        if (chargeReachedTarget && current.isSitting()) {
            require(landingPhaseSeen, "native landing approach progresses to the dragon's sitting perch phase");
            finish(server, null);
        } else if (chargeRuntimeTicks >= 5000) {
            throw new IllegalStateException("native charge/perch cycle did not complete within 5,000 ticks; phase="
                    + chargeProbe.getPhaseManager().getCurrentPhase().getPhase());
        }
    }
    private void add(Entity entity) { if (!level.addFreshEntity(entity)) throw new AssertionError("spawn rejected"); spawned.add(entity); }
    private void require(boolean valid, String text) { if (!valid) throw new AssertionError(text); if (!checks.contains(text)) checks.add(text); }
    private boolean done;
    private void finish(net.minecraft.server.MinecraftServer server, Throwable failure) {
        if (done) return; done = true;
        if (level != null) {
            for (var copy : copies()) copy.discard();
            for (var entity : level.getEntitiesOfClass(Entity.class, area)) {
                if (EndDragonMechanics.isDragonMite(entity)
                        || entity instanceof DragonFireball ball && ball.getOwner() instanceof EnderDragon) {
                    entity.discard();
                }
            }
            for (var entity : spawned) entity.discard();
            if (actor != null) { server.getPlayerList().getPlayers().remove(actor); level.removePlayerImmediately(actor, Entity.RemovalReason.DISCARDED); }
            for (var chunk : forced) level.setChunkForced(chunk.x(), chunk.z(), false);
        }
        try {
            var result = new LinkedHashMap<String,Object>(); result.put("status", failure == null ? "PASS" : "FAIL");
            result.put("checks", checks); if (failure != null) result.put("error", failure.toString());
            Files.writeString(Path.of(System.getProperty("gv2.dragonResult")), new GsonBuilder().setPrettyPrinting().create().toJson(result));
            System.out.println("GV2_DRAGON_PROBE " + result);
        } catch (Exception output) { output.printStackTrace(); }
    }
}
