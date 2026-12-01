package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Disposable native copper shock/pathfinding probe. Diagnostics are console and JSON only. */
public final class CopperGolemPathProbe implements ModInitializer {
    private static final int Y = 100;
    private static final int LANE_Z = 8, WIRE_START_X = 5, WIRE_END_X = 11;
    private static final BlockPos HEART = new BlockPos(WIRE_START_X, Y - 1, LANE_Z + 1);
    private static final BlockPos MAGNET = new BlockPos(WIRE_START_X, Y - 1, LANE_Z - 1);
    private static final BlockPos CONTACT = new BlockPos(WIRE_START_X + 2, Y - 1, LANE_Z);
    private static final BlockPos GRATE = new BlockPos(CONTACT.getX(), Y - 1, LANE_Z + 1);
    private static final BlockPos START = new BlockPos(3, Y, LANE_Z);
    private static final BlockPos GOAL = new BlockPos(13, Y, LANE_Z);
    private final LinkedHashMap<BlockPos, net.minecraft.world.level.block.state.BlockState> originals = new LinkedHashMap<>();
    private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
    private final List<Entity> actors = new ArrayList<>();
    private ServerLevel level;
    private CopperNetworks.Network network;
    private Entity actor;
    private boolean wasForced, written, pathsDone, playerAdded, done;
    private int ticks, actorIndex;
    private float actorHealth;
    private static final net.minecraft.world.entity.EntityType<?>[] ACTOR_TYPES = {
            EntityTypes.IRON_GOLEM, EntityTypes.COPPER_GOLEM, EntityTypes.SNOW_GOLEM, EntityTypes.COW
    };

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> start(server)));
    }

    private void start(MinecraftServer server) {
        level = server.overworld();
        long chunkKey = new net.minecraft.world.level.ChunkPos(0, 0).pack();
        wasForced = level.getForceLoadedChunks().contains(chunkKey);
        if (!wasForced) level.setChunkForced(0, 0, true);
        ServerTickEvents.START_LEVEL_TICK.register(world -> {
            if (world == level && network != null && written && level.getGameTime() % 10 == 1) network.pulse(MAGNET);
        });
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
            if (stopping == server && !done) { fail("server stopped before probe completion"); finish(server); }
        });
        System.out.println("GV2_COPPER_GOLEM_PATH waiting for fixture chunk");
    }

    private void tick(MinecraftServer server) {
        if (done || level == null) return;
        if (++ticks > 500) { fail("probe timed out"); finish(server); return; }
        if (level.getChunkSource().getChunkNow(0, 0) == null) return;
        try {
            if (!written) { prepare(); return; }
            if (!pathsDone) {
                if (network.members.get(new BlockPos(WIRE_START_X, Y - 1, LANE_Z).asLong()) == null
                        || network.members.get(new BlockPos(WIRE_START_X, Y - 1, LANE_Z).asLong()).dirty) return;
                Path unpowered = findPath();
                require(unpowered != null && crossesWire(unpowered), "native path uses direct copper lane when unpowered");
                network.pulse(MAGNET); network.tick();
                require(CopperNetworks.voltage(level, new BlockPos(WIRE_START_X, Y - 1, LANE_Z)) > 10,
                        "native copper network is energized above shock threshold");
                require(CopperNetworks.voltage(level, GRATE) == 1,
                        "grate-limited branch keeps native one-point voltage");
                var testMob = EntityTypes.COW.create(level, EntitySpawnReason.COMMAND);
                var testRegion = new PathNavigationRegion(level, START.offset(-2, -2, -2), GOAL.offset(2, 2, 2));
                require(CopperNetworks.dangerousForPathfinding(testRegion,
                        new BlockPos(CONTACT.getX(), Y, LANE_Z), testMob),
                        "native candidate query detects only the currently charged contact lane");
                require(candidateMalus(testRegion, testMob, CONTACT.getX(), Y, LANE_Z) >= 16,
                        "native walk evaluator assigns at least 16 malus to charged contact candidate");
                var component = network.members.get(CONTACT.asLong());
                require(component != null && component.power != null, "grate branch uses the native bounded-flow network");
                component.power.begin(component);
                int consumerSupply = component.power.available(CONTACT.asLong());
                require(consumerSupply > 10 && component.power.reserve(CONTACT.asLong(), consumerSupply),
                        "native consumer reservation can take the full available pulse");
                component.power.consumed(CONTACT.asLong(), consumerSupply);
                component.power.finish(); component.voltage = 0;
                require(CopperNetworks.voltage(level, CONTACT) <= 10,
                        "fully reserved circuit has no post-consumer voltage");
                require(CopperNetworks.dangerousForPathfinding(new PathNavigationRegion(level, START.offset(-2, -2, -2), GOAL.offset(2, 2, 2)),
                        new BlockPos(CONTACT.getX(), Y, LANE_Z), testMob),
                        "path hazard retains shock-stage voltage after a consumer drains the pulse");
                Path energized = findPath();
                require(energized != null && detoursWire(energized), "native pathfinder detours around copper charged before consumer allocation");
                for (int x = WIRE_START_X; x <= WIRE_END_X; x++) level.setBlock(new BlockPos(x, Y - 1, LANE_Z),
                        Blocks.CHISELED_COPPER.waxed().unaffected().defaultBlockState(), 3);
                for (int i = 0; i < 12; i++) network.tick();
                Path waxed = findPath();
                require(waxed != null && crossesWire(waxed), "native path uses direct lane beside waxed copper");
                pathsDone = true;
                for (int x = WIRE_START_X; x <= WIRE_END_X; x++) level.setBlock(new BlockPos(x, Y - 1, LANE_Z),
                        Blocks.CHISELED_COPPER.weathering().unaffected().defaultBlockState(), 3);
                return;
            }
            var contactComponent = network.members.get(CONTACT.asLong());
            if (contactComponent == null || contactComponent.dirty) { network.tick(); return; }
            if (actor == null) {
                if (actorIndex >= ACTOR_TYPES.length) {
                    if (playerAdded) { finish(server); return; }
                    playerAdded = true;
                    actor = new VulnerableProbePlayer(level,
                            new GameProfile(UUID.nameUUIDFromBytes("gv2-copper-path-probe".getBytes()), "CopperPathProbe"));
                    actor.setNoGravity(true);
                    actor.setPos(CONTACT.getX() - actor.getBbWidth() / 2.0, Y - 0.5, CONTACT.getZ() + .5);
                    if (!level.addFreshEntity(actor)) throw new IllegalStateException("failed to add fake player");
                    actorHealth = ((net.minecraft.world.entity.LivingEntity) actor).getHealth();
                    actors.add(actor); verifyShockCandidate(actor);
                    return;
                }
                actor = createActor(ACTOR_TYPES[actorIndex++]);
                if (actor instanceof Mob mob) mob.setNoAi(true);
                actor.setNoGravity(true);
                actor.setPos(CONTACT.getX() - actor.getBbWidth() / 2.0,
                        Y - 0.5, CONTACT.getZ() + 0.5);
                if (!level.addFreshEntity(actor)) throw new IllegalStateException("failed to add " + actor.getType());
                actorHealth = ((net.minecraft.world.entity.LivingEntity) actor).getHealth();
                actors.add(actor);
                verifyShockCandidate(actor);
                return;
            }
        } catch (Throwable error) { fail(error.toString()); finish(server); }
    }

    private void verifyShockCandidate(Entity candidate) {
        var conductor = CONTACT;
        var component = network.members.get(conductor.asLong());
        if (component == null || component.power == null || component.dirty)
            throw new IllegalStateException("charged bounded-flow contact component is missing");
        network.pulse(MAGNET);
        component.power.begin(component);
        int supply = component.power.available(conductor.asLong());
        require(supply > 10, "native pulse supplies dangerous contact voltage");
        boolean contactPriority = network.shock(component, supply, level.getGameTime());
        float after = ((net.minecraft.world.entity.LivingEntity) candidate).getHealth();
        if (CopperNetworks.isShockImmune(candidate)) {
            require(!contactPriority, candidate.getType() + " is excluded from native shock energy priority");
            require(after == actorHealth, candidate.getType() + " is not damaged by energized contact");
            require(component.power.available(conductor.asLong()) == supply,
                    candidate.getType() + " leaves the native consumer energy budget available");
        } else {
            require(contactPriority, candidate instanceof Player
                    ? "player remains included in native shock energy priority"
                    : "ordinary mob remains included in native shock energy priority");
            require(after < actorHealth, candidate instanceof Player
                    ? "player remains affected by live copper" : "ordinary mob remains affected by live copper");
        }
        candidate.discard(); actor = null;
    }

    private void prepare() {
        var area = new AABB(1, Y - 2, 5, 16, Y + 4, 12);
        if (!level.getEntitiesOfClass(Entity.class, area).isEmpty()) throw new IllegalStateException("probe fixture area contains entities");
        for (int x = 1; x <= 15; x++) for (int z = 5; z <= 11; z++) saveAndSet(new BlockPos(x, Y - 1, z), Blocks.STONE.defaultBlockState());
        for (int x = WIRE_START_X; x <= WIRE_END_X; x++) saveAndSet(new BlockPos(x, Y - 1, LANE_Z), Blocks.CHISELED_COPPER.weathering().unaffected().defaultBlockState());
        saveAndSet(GRATE, Blocks.COPPER_GRATE.weathering().unaffected().defaultBlockState());
        saveAndSet(HEART, Content.MECHANISM_HEART.defaultBlockState());
        saveAndSet(MAGNET, Blocks.LODESTONE.defaultBlockState());
        network = CopperNetworks.get(level);
        if (network == null) throw new IllegalStateException("CopperNetworks is unavailable");
        written = true;
    }

    private void saveAndSet(BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        originals.putIfAbsent(pos.immutable(), level.getBlockState(pos));
        level.setBlock(pos, state, 3);
    }

    private Path findPath() {
        Cow cow = EntityTypes.COW.create(level, EntitySpawnReason.COMMAND);
        cow.setNoAi(true); cow.setNoGravity(true); cow.setPos(START.getX() + .5, START.getY(), START.getZ() + .5);
        var region = new PathNavigationRegion(level, START.offset(-2, -2, -2), GOAL.offset(2, 2, 2));
        return new PathFinder(new WalkNodeEvaluator(), 2048).findPath(region, cow, Set.of(GOAL), 32.0F, 0, 1.0F);
    }

    private static float candidateMalus(PathNavigationRegion region, Mob mob, int x, int y, int z) {
        var evaluator = new WalkNodeEvaluator();
        evaluator.prepare(region, mob);
        try {
            var adjacent = new net.minecraft.world.level.pathfinder.Node[32];
            var source = new net.minecraft.world.level.pathfinder.Node(x - 1, y, z);
            int count = evaluator.getNeighbors(adjacent, source);
            for (int i = 0; i < count; i++) {
                var node = adjacent[i];
                if (node.x == x && node.y == y && node.z == z) return node.costMalus;
            }
            return -1;
        } finally { evaluator.done(); }
    }

    private static boolean crossesWire(Path path) {
        for (int i = 0; i < path.getNodeCount(); i++) {
            var p = path.getNodePos(i);
            if (p.getZ() == LANE_Z && p.getX() >= WIRE_START_X && p.getX() <= WIRE_END_X) return true;
        }
        return false;
    }

    private static boolean detoursWire(Path path) {
        for (int i = 0; i < path.getNodeCount(); i++) {
            var p = path.getNodePos(i);
            if (p.getZ() == LANE_Z && p.getX() >= WIRE_START_X && p.getX() <= WIRE_END_X) return false;
        }
        return true;
    }

    private Entity createActor(net.minecraft.world.entity.EntityType<?> type) {
        return type.create(level, EntitySpawnReason.COMMAND);
    }

    private void require(boolean condition, String check) {
        if (condition) checks.add(check); else failures.add(check);
    }

    private void fail(String message) { failures.add(message); }

    private void finish(MinecraftServer server) {
        if (done) return;
        done = true;
        for (Entity entity : actors) if (!entity.isRemoved()) entity.discard();
        if (level != null) {
            originals.forEach((pos, state) -> level.setBlock(pos, state, 3));
            if (!wasForced) level.setChunkForced(0, 0, false);
            if (network != null) for (int i = 0; i < 16; i++) network.tick();
        }
        var report = new LinkedHashMap<String, Object>();
        report.put("status", failures.isEmpty() ? "PASS" : "FAIL");
        report.put("checks", checks); report.put("failures", failures);
        try { Files.writeString(java.nio.file.Path.of(System.getProperty("gv2.copperGolemPathResult", "copper-golem-path-result.json")),
                new GsonBuilder().setPrettyPrinting().create().toJson(report)); }
        catch (Exception error) { failures.add(error.toString()); }
        System.out.println("GV2_COPPER_GOLEM_PATH " + (failures.isEmpty() ? "PASS" : "FAIL") + " " + failures);
        server.halt(false);
    }
}
