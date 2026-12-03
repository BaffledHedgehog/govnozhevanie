package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Real world ticks prove that emitted attacks survive aggro reset, caster death/removal and still hit. */
public final class EmittedAttackProbe implements ModInitializer {
    private ServerLevel level;
    private Creeper creeper;
    private WitherSkeleton skeleton;
    private Mob sphereVictim, circleVictim;
    private ResonantCreeper.SphereAttack sphere;
    private CrimsonCircle circle;
    private final List<Entity> actors = new ArrayList<>();
    private final List<BlockPos> blocks = new ArrayList<>();
    private final List<net.minecraft.world.level.ChunkPos> forced = new ArrayList<>();
    private final List<String> checks = new ArrayList<>();
    private int age, stage, clock;
    private float beforeBlast;
    private boolean done;

    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || ++age < 40) return;
            try {
                level = server.overworld();
                if (stage == 0) {
                    for (int x = 11; x <= 12; x++) for (int z = 11; z <= 12; z++) {
                        var chunk = new net.minecraft.world.level.ChunkPos(x, z);
                        if (!level.getForceLoadedChunks().contains(chunk.pack())) { level.setChunkForced(x,z,true); forced.add(chunk); }
                        level.getChunk(x,z);
                    }
                    for (BlockPos pos : List.of(new BlockPos(192,200,192), new BlockPos(180,200,180),
                            new BlockPos(190,201,192), new BlockPos(190,202,192), new BlockPos(190,203,192)))
                        require(level.getBlockState(pos).isAir(), "fixture cell occupied");
                    place(new BlockPos(192,200,192), Blocks.STONE.defaultBlockState());
                    place(new BlockPos(180,200,180), Blocks.STONE.defaultBlockState());
                    sphereVictim = victim(new Vec3(192.5,201,192.5));
                    circleVictim = victim(new Vec3(180.5,201,180.5));
                    creeper = EntityTypes.CREEPER.create(level, EntitySpawnReason.COMMAND);
                    var tag = new CompoundTag(); ResonantCreeper.prepareSummon(tag);
                    creeper.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),tag));
                    creeper.setPos(188.5,201,192.5); creeper.setNoAi(true); add(creeper);
                    ResonantCreeper.prepareTracking(creeper);
                    creeper.setNoAi(false); creeper.setTarget(sphereVictim);
                    ResonantCreeper.tick(creeper);
                    sphere = WorldAttacks.active(level).stream().filter(e -> e instanceof ResonantCreeper.SphereAttack s && s.owner == creeper)
                            .map(e -> (ResonantCreeper.SphereAttack)e).findFirst().orElseThrow();
                    creeper.setTarget(circleVictim); ResonantCreeper.tick(creeper);
                    require(WorldAttacks.active(level).contains(sphere), "retarget removed emitted sphere");
                    creeper.setTarget(sphereVictim);
                    for (int y = 201; y <= 203; y++) place(new BlockPos(190,y,192), Blocks.STONE.defaultBlockState());
                    creeper.getSensing().tick(); ResonantCreeper.tick(creeper);
                    require(WorldAttacks.active(level).contains(sphere), "lost sight removed emitted sphere");
                    creeper.setTarget(null); ResonantCreeper.tick(creeper); creeper.setNoAi(true);
                    require(WorldAttacks.active(level).contains(sphere), "lost target removed emitted sphere");
                    sphereVictim.setPos(sphere.sphere.center());
                    skeleton = EntityTypes.WITHER_SKELETON.create(level, EntitySpawnReason.COMMAND);
                    tag = new CompoundTag(); CrimsonWitherSkeleton.prepareSummon(tag);
                    skeleton.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),tag));
                    skeleton.setPos(180.5,201,178.5); skeleton.setNoAi(true); add(skeleton);
                    CrimsonWitherSkeleton.prepareTracking(skeleton);
                    var casting = new CrimsonWitherSkeleton.State(skeleton);
                    casting.circle(new CrimsonPatterns.Point(180.5,180.5), 2, 201);
                    circle = WorldAttacks.active(level).stream().filter(e -> e instanceof CrimsonCircle c && c.owner() == skeleton)
                            .map(e -> (CrimsonCircle)e).findFirst().orElseThrow();
                    casting.close();
                    require(WorldAttacks.active(level).contains(circle), "casting reset removed emitted circle");
                    checks.add("emitted spheres survive retarget, lost sight and lost target; circles survive casting reset");
                    stage = 1; clock = 0;
                } else {
                    clock++;
                    if (clock == 10) {
                        creeper.hurtServer(level, level.damageSources().genericKill(), 10000);
                        skeleton.hurtServer(level, level.damageSources().genericKill(), 10000);
                        require(!creeper.isAlive() && !skeleton.isAlive(), "native death fixture failed");
                    }
                    // This headless fixture has no nearby player, so ServerCore may skip
                    // entity activation even in forced chunks. Advance native corpse ticks
                    // explicitly; attack timers still advance only with real world ticks.
                    if (clock > 10) {
                        if (!creeper.isRemoved()) creeper.tick();
                        if (!skeleton.isRemoved()) skeleton.tick();
                    }
                    if (clock == 25) require(WorldAttacks.active(level).contains(sphere) && WorldAttacks.active(level).contains(circle),
                            "caster death canceled attacks before their deadline");
                    if (clock == 35) {
                        require(creeper.isRemoved() && skeleton.isRemoved(), "dead casters were not removed natively");
                        require(circleVictim.getHealth() < 100 && !WorldAttacks.active(level).contains(circle), "circle did not complete and damage after death");
                        require(WorldAttacks.active(level).contains(sphere), "sphere did not survive native caster removal");
                        beforeBlast = sphereVictim.getHealth();
                    }
                    if (clock >= 42) {
                        require(sphereVictim.getHealth() < beforeBlast, "sphere did not detonate after caster removal");
                        require(!WorldAttacks.active(level).contains(sphere), "completed sphere leaked in scheduler");
                        require(WorldAttacks.active(level).stream().noneMatch(e -> e instanceof CrimsonCircle c && c.owner()==skeleton
                                || e instanceof ResonantCreeper.SphereAttack s && s.owner==creeper), "completed owned attacks leaked");
                        checks.add("actual caster deaths/removal preserve attack deadlines and damage; completed attacks clean up");
                        finish(null);
                    }
                }
                require(age < 150, "emitted attack fixture timeout");
            } catch (Throwable failure) { failure.printStackTrace(); finish(failure); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> { if (!done && level != null) finish(new AssertionError("early stop")); });
    }
    private Mob victim(Vec3 at) {
        Mob mob = EntityTypes.COW.create(level, EntitySpawnReason.COMMAND);
        mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100); mob.setHealth(100);
        mob.setPos(at); mob.setNoAi(true); mob.setNoGravity(true); add(mob); return mob;
    }
    private void add(Entity entity) { actors.add(entity); level.addFreshEntity(entity); }
    private void place(BlockPos at, net.minecraft.world.level.block.state.BlockState state) { blocks.add(at); level.setBlock(at,state,3); }
    private void finish(Throwable failure) {
        if (done) return; done = true;
        actors.forEach(Entity::discard);
        for (BlockPos pos : blocks) level.setBlock(pos,Blocks.AIR.defaultBlockState(),3);
        for (var chunk : forced) level.setChunkForced(chunk.x(),chunk.z(),false);
        try { Files.writeString(Path.of(System.getProperty("gv2.emittedAttackResult")), new Gson().toJson(Map.of(
                "status", failure==null ? "PASS" : "FAIL", "error",failure==null ? "" : failure.toString(), "checks",checks))); }
        catch (Exception output) { throw new RuntimeException(output); }
    }
    private static void require(boolean valid,String message) { if (!valid) throw new AssertionError(message); }
}
