package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import dev.govnoshevanie2.mixin.EnderDragonFightAccessor;
import dev.govnoshevanie2.rebirthprobe.mixin.EndDragonRebirthProbeAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.end.DragonRespawnStage;
import net.minecraft.world.level.dimension.end.EnderDragonFight;
import net.minecraft.world.level.levelgen.feature.EndSpikeFeature;
import net.minecraft.world.phys.AABB;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Complete, unaccelerated native ritual, with its only online witness in the Overworld. */
public final class EndDragonRebirthProbe implements ModInitializer {
    final List<String> checks = new ArrayList<>();
    final Set<DragonRespawnStage> stages = EnumSet.noneOf(DragonRespawnStage.class);
    final AABB arena = new AABB(-160, -64, -160, 160, 320, 160);
    MinecraftServer server; ServerLevel level; ServerPlayer witness; EnderDragonFight fight;
    EnderDragonFightAccessor access; EndDragonRebirth.Deadline deadline;
    UUID killed; boolean done, retained, fixtureCleared; int ticks, completed;
    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            this.server = server;
            try { setup(); } catch (Throwable failure) { finish(failure); }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done) return;
            try { tick(); } catch (Throwable failure) { finish(failure); }
        });
    }
    void setup() {
        level = Objects.requireNonNull(server.getLevel(Level.END)); fight = level.getDragonFight();
        access = (EnderDragonFightAccessor) (Object) fight;
        var fixture = (EndDragonRebirthProbeAccess) (Object) fight;
        require(EndDragonRebirth.DELAY_MILLIS == 7_200_000L, "exactly 120 real minutes after victory");
        var original = new EndDragonRebirth.Deadline(1_900_000_000_000L, true);
        var json = EndDragonRebirth.Deadline.CODEC.encodeStart(JsonOps.INSTANCE, original).getOrThrow();
        var copy = EndDragonRebirth.Deadline.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        require(copy.due == original.due && copy.automatic, "restart codec retains absolute deadline and running ritual");
        level.getChunkAt(BlockPos.ZERO);
        if(access.gv2$getRespawnStage()!=null) fixture.gv2$abortRespawn();
        if (fight.dragonUUID() != null && level.getEntity(fight.dragonUUID()) instanceof EnderDragon old) old.discard();
        fixture.gv2$setNeedsStateScanning(false); fixture.gv2$setDragonKilled(false);
        access.gv2$spawnExitPortal(true);
        var boss = Objects.requireNonNull(fixture.gv2$createDragon()); boss.setNoAi(true); killed = boss.getUUID();
        deadline = level.getDataStorage().computeIfAbsent(EndDragonRebirth.DATA); deadline.update(0, false);
        long before = System.currentTimeMillis(); fight.setDragonKilled(boss); long after = System.currentTimeMillis();
        require(deadline.due >= before + EndDragonRebirth.DELAY_MILLIS
                && deadline.due <= after + EndDragonRebirth.DELAY_MILLIS, "native main-dragon victory schedules deadline");
        long due = deadline.due;
        EndDragonRebirth.dragonDefeated(level, fight, boss);
        require(deadline.due == due, "repeated victory callback cannot delay resurrection");
        var unrelated = new EnderDragon(EntityTypes.ENDER_DRAGON, level);
        EndDragonRebirth.dragonDefeated(level, fight, unrelated);
        require(deadline.due == due, "unrelated dragon cannot change the main fight timer");
        boss.discard();
        BlockPos portal = access.gv2$getExitPortalLocation();
        for (Direction side : Direction.Plane.HORIZONTAL)
            for (var crystal : level.getEntitiesOfClass(EndCrystal.class, new AABB(portal.above().relative(side, 3)))) crystal.discard();
        EndDragonRebirth.tick(level, due - 1);
        require(access.gv2$getRespawnStage() == null && !deadline.automatic, "no resurrection before the two-hour deadline");
        EndDragonRebirth.tick(level, due);
        require(!EndDragonRebirth.keepsArenaActive(level) && !deadline.automatic, "empty server never acquires an automatic arena ticket");
        witness = ProbeActors.create(server.overworld(), new GameProfile(UUID.randomUUID(), "GV2Rebirth"));
        server.getPlayerList().getPlayers().add(witness);
        deadline.update(System.currentTimeMillis() - 1, false);
        EndDragonRebirth.tick(level, System.currentTimeMillis());
        require(EndDragonRebirth.keepsArenaActive(level) && level.players().isEmpty(),
                "due ritual activates with the only online player in another dimension");
    }
    void tick() {
        if(ticks%200==0) System.out.println("REBIRTH_PROGRESS ticks="+ticks+" stage="+access.gv2$getRespawnStage()+" nativeTime="+((EndDragonRebirthProbeAccess)(Object)fight).gv2$getRespawnTime()+" arena="+access.gv2$isArenaLoaded());
        if (++ticks > 2000) throw new AssertionError("ritual timed out, stage=" + access.gv2$getRespawnStage()
                + ", arenaLoaded=" + access.gv2$isArenaLoaded());
        var stage = access.gv2$getRespawnStage(); if (stage != null) stages.add(stage);
        if(!fixtureCleared && access.gv2$isArenaLoaded() && (stage==null || stage==DragonRespawnStage.START)){
            // Old probe bosses may load asynchronously after setup; retire them before this ritual starts.
            for(var prior:level.getEntitiesOfClass(EnderDragon.class,arena)) prior.discard();
            fixtureCleared=true;
        }
        // Keep only the already-loaded test arena available for the post-completion assertions.
        if(stage==DragonRespawnStage.SUMMONING_DRAGON && !retained){
            level.getChunkSource().addTicketWithRadius(net.minecraft.server.level.TicketType.FORCED,new net.minecraft.world.level.ChunkPos(0,0),9);
            retained=true;
        }
        if (access.gv2$isDragonKilled()) return;
        var entity = level.getEntity(fight.dragonUUID());
        if (!(entity instanceof EnderDragon boss) || EndDragonMechanics.isPhantom(boss)) return;
        boss.setNoAi(true);
        if (++completed == 1) {
            for (var spike : EndSpikeFeature.getSpikesForLevel(level)) {
                var pos = new BlockPos(spike.getCenterX(), spike.getHeight() + 1, spike.getCenterZ());
                require(level.getEntitiesOfClass(EndCrystal.class, new AABB(pos).inflate(.5)).size() == 1,
                        "exactly one restored crystal on pillar " + spike.getCenterX() + "," + spike.getCenterZ());
            }
        }
        if (completed < 30) return;
        require(stages.containsAll(List.of(DragonRespawnStage.PREPARING_TO_SUMMON_PILLARS,
                DragonRespawnStage.SUMMONING_PILLARS, DragonRespawnStage.SUMMONING_DRAGON)),
                "native ritual actually rebuilds pillars and summons the dragon through every stage");
        require(!boss.getUUID().equals(killed) && boss.getHealth() == boss.getMaxHealth(), "new main dragon has full health and a new identity");
        require(level.getEntitiesOfClass(EnderDragon.class, arena).stream().filter(d -> !EndDragonMechanics.isPhantom(d)).count() == 1,
                "only one real dragon exists after completion and thirty further ticks: "
                +level.getEntitiesOfClass(EnderDragon.class,arena).stream().map(d->d.getUUID().toString()).toList());
        require(deadline.due == 0 && !deadline.automatic && !EndDragonRebirth.keepsArenaActive(level),
                "completion clears the deadline and releases automatic arena ownership");
        BlockPos portal = access.gv2$getExitPortalLocation();
        require(level.getEntitiesOfClass(EndCrystal.class, new AABB(portal).inflate(5)).isEmpty(), "ritual crystals are consumed");
        finish(null);
    }
    void require(boolean valid, String text) { if (!valid) throw new AssertionError(text); checks.add(text); }
    void finish(Throwable failure) {
        if (done) return; done = true;
        if (failure != null) failure.printStackTrace();
        if (witness != null) { server.getPlayerList().getPlayers().remove(witness); witness.discard(); }
        if(failure!=null && access!=null && access.gv2$getRespawnStage()!=null)
            ((EndDragonRebirthProbeAccess)(Object)fight).gv2$abortRespawn();
        if(retained) level.getChunkSource().removeTicketWithRadius(net.minecraft.server.level.TicketType.FORCED,new net.minecraft.world.level.ChunkPos(0,0),9);
        if (deadline != null) deadline.update(0, false);
        try {
            var result = new LinkedHashMap<String,Object>(); result.put("status", failure == null ? "PASS" : "FAIL");
            result.put("checks", checks); result.put("native_ticks", ticks); result.put("native_stages", stages.toString());
            if (failure != null) result.put("error", failure.toString());
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), new GsonBuilder().setPrettyPrinting().create().toJson(result));
        } catch (Exception error) { throw new RuntimeException(error); }
    }
}
