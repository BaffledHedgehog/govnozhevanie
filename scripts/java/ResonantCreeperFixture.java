package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Temporary real-player fixture: native AI, hitbox/damage, timed attacks and model tracking. */
public final class ResonantCreeperFixture implements ModInitializer {
    private static final Vec3 ORIGIN = new Vec3(-600.5, 281, 480.5);
    private final List<BlockPos> floor = new ArrayList<>();
    private final List<Long> forced = new ArrayList<>();
    private final List<String> checks = new ArrayList<>();
    private final List<String> failures = new ArrayList<>();
    private final List<Integer> starts = new ArrayList<>(), detonations = new ArrayList<>();
    private final IdentityHashMap<WarningSphere, Integer> warnings = new IdentityHashMap<>();
    private final Set<WarningSphere> seen = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<WarningSphere> spheresAtDeath = Collections.newSetFromMap(new IdentityHashMap<>());
    private MinecraftServer server;
    private ServerLevel level;
    private ServerPlayer player;
    private Creeper creeper;
    private Vec3 first, previousPosition, observationPosition = ORIGIN;
    private GameType previousMode;
    private int age, warmup, ticks;
    private boolean done, setup, aggro, retreat, approach, hurt, followup, concurrentFleeFire;
    private boolean deathStarted, deathSphereSurvived;
    private int deathAge;
    private double maxMovement, initialApproachDistance, nearestApproachDistance = Double.POSITIVE_INFINITY;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s; level = s.overworld();
            for (int x = -39; x <= -37; x++) for (int z = 28; z <= 31; z++) {
                long key = net.minecraft.world.level.ChunkPos.pack(x,z);
                if (!level.getForceLoadedChunks().contains(key)) {
                    forced.add(key); level.setChunkForced(x,z,true);
                }
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> { if (!done) finish("server stopped before fixture completed"); });
        ServerPlayConnectionEvents.DISCONNECT.register((handler,s) -> {
            if (handler.player == player) s.execute(() -> {
                if (!done) finish(!followup ? "client left before fixture completed"
                        : !deathStarted || !deathSphereSurvived ? "client left before death sphere persistence was verified" : null);
            });
        });
    }

    private void tick(MinecraftServer s) {
        if (done || server != s) return;
        if (++ticks > 6000) { finish("fixture timeout"); return; }
        try {
            if (player == null) {
                var candidate = s.getPlayerList().getPlayerByName("GV2RenderTest");
                if (candidate == null || !candidate.isAlive()) return;
                player = candidate;
                previousPosition = player.position(); previousMode = player.gameMode.getGameModeForPlayer();
                player.setGameMode(GameType.SURVIVAL);
                player.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 2000, 4, false, false));
                player.teleportTo(level, ORIGIN.x, ORIGIN.y, ORIGIN.z, Set.of(), 180, 0, false);
            }
            if (++warmup < 120) return;
            if (!setup) { prepare(); return; }
            age++;
            if (!deathStarted) creeper.setHealth(creeper.getMaxHealth());
            player.setHealth(player.getMaxHealth()); player.getFoodData().setFoodLevel(20);
            // Keep the real player on the observation position despite the intentionally strong blast knockback.
            player.setDeltaMovement(Vec3.ZERO);
            if (age == 160) {
                var direction = creeper.position().subtract(ORIGIN).multiply(1,0,1).normalize();
                var next = creeper.position().subtract(direction.scale(15.5));
                observationPosition = new Vec3(next.x,281,next.z);
                player.teleportTo(level,next.x,281,next.z,Set.of(),player.getYRot(),0,false);
                initialApproachDistance = creeper.distanceTo(player);
                checks.add("player moved beyond ranged holding distance to test approach");
            } else if (age > 160 && age < 260) {
                nearestApproachDistance = Math.min(nearestApproachDistance,creeper.distanceTo(player));
                approach |= nearestApproachDistance < initialApproachDistance - 1;
            }
            if (age == 260) {
                var next = creeper.position().add(3,0,0);
                observationPosition = new Vec3(next.x,281,next.z);
                player.teleportTo(level,next.x,281,next.z,Set.of(),90,0,false);
            }
            pin(observationPosition);
            faceMob();
            aggro |= creeper.getTarget() == player;
            maxMovement = Math.max(maxMovement, creeper.position().distanceTo(first));
            double targetDistance = creeper.distanceTo(player);
            if (age > 40 && age < 160 && targetDistance >= 10) retreat = true;
            var outward = creeper.position().subtract(player.position()).multiply(1,0,1).normalize();
            concurrentFleeFire |= age > 40 && age < 160 && targetDistance < 12
                    && creeper.getTarget() == player && !activeSpheres().isEmpty()
                    && creeper.getDeltaMovement().multiply(1,0,1).dot(outward) > .01;
            if (age == 100) {
                float before = creeper.getHealth();
                creeper.hurtServer(level,level.damageSources().playerAttack(player),3);
                hurt = creeper.getHealth() < before;
            }
            var activeSpheres = activeSpheres();
            for (var sphere : activeSpheres) if (seen.add(sphere)) {
                warnings.put(sphere,age); starts.add(age);
            }
            for (var it = warnings.entrySet().iterator(); it.hasNext();) {
                var entry = it.next();
                if (!activeSpheres.contains(entry.getKey())) {
                    int duration = age-entry.getValue();
                    // Already emitted warnings survive lost line of sight; uninterrupted ones detonate at 40.
                    if (duration == 40) detonations.add(age);
                    else if (creeper.getTarget() == player && creeper.getSensing().hasLineOfSight(player))
                        throw new AssertionError("unexpected warning lifetime " + duration);
                    it.remove();
                }
            }
            if (!deathStarted && age >= 351 && activeSpheres.stream()
                    .anyMatch(sphere -> age - warnings.getOrDefault(sphere, age) < 30)) {
                for (var sphere : activeSpheres)
                    if (age - warnings.getOrDefault(sphere, age) < 30) spheresAtDeath.add(sphere);
                creeper.setHealth(1);
                creeper.hurtServer(level,level.damageSources().playerAttack(player),2);
                deathStarted = true;
                deathAge = age;
                System.out.println("GV2_CREEPER_FIXTURE lethal hit with active_spheres="+spheresAtDeath.size());
            }
            if (deathStarted && age > deathAge)
                deathSphereSurvived |= activeSpheres().stream().anyMatch(spheresAtDeath::contains);
            if (age == 350) {
                require(aggro,"native target selector acquired the real survival player");
                require(maxMovement >= 3,"native AI moved at least three blocks without manual ticking");
                require(retreat,"AI retreated beyond ten blocks when the player was too close");
                require(concurrentFleeFire,"native velocity moved away from its target while an emitted warning was active");
                require(approach,"AI approached after the player moved beyond holding distance");
                require(hurt,"the native creeper hitbox receives player damage");
                require(creeper.isAlive() && !creeper.isNoAi(),"native mob remains alive with AI enabled");
                require(creeper.getSwellDir() == -1 && !creeper.isIgnited(),"creeper never starts a native fuse");
                require(starts.size() >= 10,"at least two full five-sphere waves were observed");
                for (int wave=0;wave+4<starts.size();wave+=5)
                    for (int shot=1;shot<5;shot++)
                        if(starts.get(wave+shot)-starts.get(wave+shot-1)!=5)
                            throw new AssertionError("sphere spacing is not uniformly five ticks");
                require(true,"every neighboring sphere within every full wave is exactly five ticks apart");
                require(detonations.size() >= 5,"at least five warnings detonate after forty actual server ticks");
                for (int wave=5;wave<starts.size();wave+=5)
                    if(starts.get(wave)-starts.get(wave-5)!=50)
                        throw new AssertionError("wave spacing is not uniformly fifty ticks");
                require(true,"every five-shot wave begins exactly fifty ticks after the previous wave");
                require(floor.stream().allMatch(p -> level.getBlockState(p).is(Blocks.STONE)),"blasts never destroy the arena floor");
                followup=true;
                System.out.println("GV2_CREEPER_FIXTURE checks passed; waiting for client observations");
            }
            if (age >= 520 && followup) {
                require(deathStarted,"lethal probe hit was delivered while at least one fresh warning existed");
                require(deathSphereSurvived,"a sphere emitted before death remained active afterward");
                finish(null);
            }
        } catch (Throwable error) { error.printStackTrace(); finish(error.toString()); }
    }

    private List<WarningSphere> activeSpheres() {
        return WorldAttacks.active(level).stream()
                .filter(effect -> effect instanceof ResonantCreeper.SphereAttack attack && attack.owner == creeper)
                .map(effect -> ((ResonantCreeper.SphereAttack) effect).sphere)
                .toList();
    }

    private void prepare() {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"time set day");
        for (int x=-621;x<=-579;x++) for (int z=459;z<=501;z++) {
            var pos = new BlockPos(x,280,z);
            if (!level.hasChunkAt(pos) || !level.getBlockState(pos).isAir()) throw new IllegalStateException("occupied arena: "+pos);
        }
        for (int x=-621;x<=-579;x++) for (int z=459;z<=501;z++) {
            var pos = new BlockPos(x,280,z); floor.add(pos); level.setBlock(pos,Blocks.STONE.defaultBlockState(),2);
        }
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),
                "summon gv2:resonant_creeper -600.5 281 474.5 {PersistenceRequired:1b}");
        var found = level.getEntitiesOfClass(Creeper.class,new net.minecraft.world.phys.AABB(ORIGIN,ORIGIN).inflate(10));
        if (found.size()!=1) throw new AssertionError("native summon did not create exactly one creeper");
        creeper = found.getFirst(); first = creeper.position();
        require(ResonantCreeper.isResonant(creeper) && creeper.getHealth()==75,"summon selects a live 75 HP variant");
        require(Math.abs(creeper.getAttributeValue(Attributes.MOVEMENT_SPEED)-.75)<1e-6,"movement attribute is three times vanilla");
        require(!creeper.isNoAi(),"summoned mob has native AI enabled");
        creeper.getRandom().setSeed(42);
        setup=true;
        System.out.println("GV2_CREEPER_FIXTURE ready native_id="+creeper.getId());
    }

    private void faceMob() {
        var delta=creeper.getEyePosition().subtract(player.getEyePosition());
        player.connection.teleport(player.getX(),player.getY(),player.getZ(),
                (float)Math.toDegrees(Math.atan2(-delta.x,delta.z)),(float)-Math.toDegrees(Math.atan2(delta.y,delta.horizontalDistance())));
    }
    private void pin(Vec3 at) {
        if (player.position().distanceToSqr(at)>.01) player.teleportTo(level,at.x,at.y,at.z,Set.of(),player.getYRot(),player.getXRot(),false);
    }
    private void require(boolean ok,String text) { if(!ok)throw new AssertionError(text); checks.add(text); }
    private void finish(String error) {
        if(done)return; done=true;
        if(error!=null)failures.add(error);
        if(creeper!=null)creeper.discard();
        if(level!=null) {
            for(var pos:floor)level.setBlock(pos,Blocks.AIR.defaultBlockState(),2);
            for(long key:forced)level.setChunkForced(net.minecraft.world.level.ChunkPos.getX(key),net.minecraft.world.level.ChunkPos.getZ(key),false);
        }
        if(player!=null && server.getPlayerList().getPlayer(player.getUUID())==player) {
            player.removeEffect(MobEffects.RESISTANCE);
            player.setGameMode(previousMode);
            player.teleportTo(level,previousPosition.x,previousPosition.y,previousPosition.z,Set.of(),0,0,false);
        }
        var report=new LinkedHashMap<String,Object>();
        report.put("status",failures.isEmpty()?"PASS":"FAIL"); report.put("checks",checks); report.put("failures",failures);
        report.put("movement",maxMovement); report.put("warning_start_ticks",starts);report.put("detonation_ticks",detonations);
        report.put("initial_approach_distance",initialApproachDistance);
        report.put("nearest_approach_distance",Double.isFinite(nearestApproachDistance)?nearestApproachDistance:-1);
        report.put("concurrent_flee_fire",concurrentFleeFire); report.put("death_started",deathStarted);
        report.put("death_sphere_survived",deathSphereSurvived);
        try { Files.writeString(Path.of("../.tools/creeper-server-result.json"),new Gson().toJson(report)); }
        catch(Exception e) { e.printStackTrace(); }
        System.out.println("GV2_CREEPER_FIXTURE "+new Gson().toJson(report));
    }
}
