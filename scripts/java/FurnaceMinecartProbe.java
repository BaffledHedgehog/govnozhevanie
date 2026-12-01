package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import dev.govnoshevanie2.furnaceprobe.mixin.FurnaceMinecartProbeFuelAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.entity.vehicle.minecart.MinecartFurnace;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PoweredRailBlock;
import net.minecraft.world.level.block.RailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Disposable native-physics check for fueled carts on ordinary rails. */
public final class FurnaceMinecartProbe implements ModInitializer {
    private static final Path RESULT = Path.of(System.getProperty("gv2.beamWork", ".tools/beam-check"))
            .resolve("furnace-minecart.json");
    private static final int X0 = 48, X1 = 128, RAIL_Y = 200;
    private static final int ACCEL_Z = 96, REFERENCE_Z = 99, SINGLE_Z = 102, TRAIN_Z = 105, WALL_Z = 108;
    private static final int WALL_X = X0 + 28;
    private final Map<BlockPos, BlockState> originalBlocks = new LinkedHashMap<>();
    private final Map<ChunkPos, Boolean> forcedChunks = new LinkedHashMap<>();
    private final List<Entity> entities = new ArrayList<>();
    private final List<Map<String, Object>> accelerationTrace = new ArrayList<>();
    private final List<Map<String, Object>> singleCollisionTrace = new ArrayList<>();
    private final List<Map<String, Object>> trainCollisionTrace = new ArrayList<>();
    private final List<Map<String, Object>> wallTrace = new ArrayList<>();
    private final Map<String, Object> output = new LinkedHashMap<>();
    private ServerLevel level;
    private MinecraftServer server;
    private MinecartFurnace furnace;
    private AbstractMinecart referenceCart, pushedCart, trainRear, trainFront;
    private Entity passenger;
    private int returnMaxSpeed, phase, phaseTicks, initialFuel, warmupTicks, entityWarmupTicks;
    private boolean changedMaxSpeed, setup, finished;
    private boolean entityWarmupComplete;
    private double furnaceMinSpeed, furnaceStartX, singleStartX, rearStartX, frontStartX, wallMaxX;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> this.server = server);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> cleanup());
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (finished || !Boolean.getBoolean("gv2.furnaceProbe")) return;
            try {
                if (!setup) setup(server);
                else tickProbe(server);
            } catch (Throwable error) {
                output.put("error", error.toString());
                error.printStackTrace();
                finish(server, false);
            }
        });
    }

    private void setup(MinecraftServer server) throws Exception {
        this.server = server;
        level = server.overworld();
        if (!AbstractMinecart.useExperimentalMovement(level)) {
            throw new IllegalStateException("world does not enable minecraft:minecart_improvements");
        }
        Files.createDirectories(RESULT.getParent());
        Files.deleteIfExists(RESULT);
        for (int cx = X0 >> 4; cx <= X1 >> 4; cx++) {
            ChunkPos chunk = new ChunkPos(cx, ACCEL_Z >> 4);
            forcedChunks.put(chunk, level.getForceLoadedChunks().contains(chunk.pack()));
            level.setChunkForced(cx, chunk.z(), true);
            level.getChunk(cx, chunk.z());
        }
        returnMaxSpeed = level.getGameRules().get(GameRules.MAX_MINECART_SPEED);
        level.getGameRules().set(GameRules.MAX_MINECART_SPEED, 50, server);
        changedMaxSpeed = true;
        makeTrack(ACCEL_Z, false);
        makeTrack(REFERENCE_Z, true);
        makeTrack(SINGLE_Z, false);
        makeTrack(TRAIN_Z, false);
        makeTrack(WALL_Z, false);
        for (int y = RAIL_Y; y <= RAIL_Y + 2; y++) {
            put(new BlockPos(WALL_X, y, WALL_Z), Blocks.STONE.defaultBlockState());
        }
        setup = true;
        output.put("experiment", "minecraft:minecart_improvements");
        output.put("maxMinecartSpeed", 50);
        output.put("rail", "ordinary furnace lane; powered-rail reference lane");
        output.put("controller", "NewMinecartBehavior");
        output.put("corridor", Map.of("x0", X0, "x1", X1, "y", RAIL_Y,
                "forcedChunksX", List.of(X0 >> 4, X1 >> 4), "forcedChunkZ", ACCEL_Z >> 4));
    }

    private void makeTrack(int z, boolean poweredReference) {
        for (int x = X0; x <= X1; x++) {
            put(new BlockPos(x, RAIL_Y - 1, z), poweredReference ? Blocks.REDSTONE_BLOCK.defaultBlockState()
                    : Blocks.STONE.defaultBlockState());
            BlockState rail = poweredReference
                    ? Blocks.POWERED_RAIL.defaultBlockState().setValue(PoweredRailBlock.SHAPE, RailShape.EAST_WEST)
                    .setValue(PoweredRailBlock.POWERED, true)
                    : Blocks.RAIL.defaultBlockState().setValue(RailBlock.SHAPE, RailShape.EAST_WEST);
            put(new BlockPos(x, RAIL_Y, z), rail);
            for (int y = RAIL_Y + 1; y <= RAIL_Y + 3; y++) put(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
        }
    }

    private void spawnAccelerationPair() {
        furnace = spawn(EntityTypes.FURNACE_MINECART, X0 + 5.5, ACCEL_Z);
        referenceCart = spawn(EntityTypes.MINECART, X0 + 5.5, REFERENCE_Z);
        referenceCart.setDeltaMovement(Vec3.ZERO);
        fuel(furnace);
        initialFuel = fuelTicks(furnace);
        phase = 0;
        phaseTicks = 0;
    }

    private void tickProbe(MinecraftServer server) throws Exception {
        if (phase == 0 && furnace == null) {
            if (++warmupTicks >= 20) {
                output.put("chunkWarmupTicks", warmupTicks);
                spawnAccelerationPair();
            }
            return;
        }
        phaseTicks++;
        if (phase == 0) {
            if (!entityWarmupComplete) {
                entityWarmupTicks++;
                if (furnace.tickCount < 15 || referenceCart.tickCount < 15) {
                    if (entityWarmupTicks > 200) throw new IllegalStateException("minecarts did not begin entity ticking");
                    return;
                }
                entityWarmupComplete = true;
                phaseTicks = 0;
                furnace.setPos(X0 + 5.5, RAIL_Y + 0.1001, ACCEL_Z + 0.5);
                referenceCart.setPos(X0 + 5.5, RAIL_Y + 0.1001, REFERENCE_Z + 0.5);
                furnace.setDeltaMovement(new Vec3(0.02, 0.0, 0.0));
                referenceCart.setDeltaMovement(new Vec3(0.02, 0.0, 0.0));
                furnace.setOldPosAndRot();
                referenceCart.setOldPosAndRot();
                initialFuel = fuelTicks(furnace);
                output.put("entityWarmupTicks", entityWarmupTicks);
                output.put("furnaceEntityTicksAtStart", furnace.tickCount);
                output.put("referenceEntityTicksAtStart", referenceCart.tickCount);
                output.put("sharedInitialDeltaX", 0.02);
                return;
            }
            if (!furnace.isOnRails() || !referenceCart.isOnRails()) {
                throw new IllegalStateException("acceleration carts left rails: furnace=" + furnace.isOnRails()
                        + " reference=" + referenceCart.isOnRails());
            }
            if (furnace != null && referenceCart != null) {
                accelerationTrace.add(sample(phaseTicks, furnace, referenceCart));
                if (phaseTicks == 1) furnaceStartX = furnace.getX();
            }
            if (phaseTicks >= 40) {
                int remainingFuel = fuelTicks(furnace);
                output.put("fuelTicksAtStart", initialFuel);
                output.put("fuelTicksAfter40", remainingFuel);
                output.put("fuelConsumedNatively", initialFuel - remainingFuel);
                output.put("accelerationTrace", accelerationTrace);
                discardScenario();
                spawnSingleCollision();
                phase = 1;
                phaseTicks = 0;
            }
        } else if (phase == 1) {
            if (furnace != null && pushedCart != null) {
                Vec3 velocity = furnace.getDeltaMovement();
                furnaceMinSpeed = Math.min(furnaceMinSpeed, velocity.x);
                singleCollisionTrace.add(sample(phaseTicks, furnace, pushedCart));
                if (phaseTicks == 1) {
                    furnaceStartX = furnace.getX();
                    singleStartX = pushedCart.getX();
                }
            }
            if (phaseTicks >= 24) {
                output.put("singleCollisionTrace", singleCollisionTrace);
                output.put("singlePusherMinDeltaX", furnaceMinSpeed);
                output.put("singlePusherProgress", furnace.getX() - furnaceStartX);
                output.put("singleCartProgress", pushedCart.getX() - singleStartX);
                discardScenario();
                spawnTrainCollision();
                phase = 2;
                phaseTicks = 0;
            }
        } else if (phase == 2) {
            if (furnace != null && trainRear != null && trainFront != null) {
                Vec3 velocity = furnace.getDeltaMovement();
                furnaceMinSpeed = Math.min(furnaceMinSpeed, velocity.x);
                Map<String, Object> trace = sample(phaseTicks, furnace, trainRear);
                trace.put("frontX", trainFront.getX());
                trace.put("frontDeltaX", trainFront.getDeltaMovement().x);
                trace.put("passengerX", passenger.getX());
                trainCollisionTrace.add(trace);
                if (phaseTicks == 1) {
                    furnaceStartX = furnace.getX();
                    rearStartX = trainRear.getX();
                    frontStartX = trainFront.getX();
                }
            }
            if (phaseTicks >= 40) {
                output.put("trainCollisionTrace", trainCollisionTrace);
                output.put("trainPusherMinDeltaX", furnaceMinSpeed);
                output.put("trainPusherProgress", furnace.getX() - furnaceStartX);
                output.put("trainRearProgress", trainRear.getX() - rearStartX);
                output.put("trainFrontProgress", trainFront.getX() - frontStartX);
                output.put("trainPassengerMounted", passenger != null && passenger.getVehicle() == trainFront);
                output.put("trainFrontMaxDeltaX", trainCollisionTrace.stream()
                        .mapToDouble(row -> ((Number) row.get("frontDeltaX")).doubleValue()).max().orElse(0.0));
                discardScenario();
                spawnWallStop();
                phase = 3;
                phaseTicks = 0;
            }
        } else if (phase == 3) {
            if (furnace != null) {
                wallMaxX = Math.max(wallMaxX, furnace.getX());
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("tick", phaseTicks);
                row.put("cartX", furnace.getX());
                row.put("deltaX", furnace.getDeltaMovement().x);
                row.put("horizontalCollision", furnace.horizontalCollision);
                wallTrace.add(row);
            }
            if (phaseTicks >= 60) {
                output.put("wallTrace", wallTrace);
                output.put("wallX", WALL_X);
                output.put("wallMaxCartX", wallMaxX);
                output.put("wallCollisionObserved", wallTrace.stream()
                        .anyMatch(row -> Boolean.TRUE.equals(row.get("horizontalCollision"))));
                finish(server, evaluate());
            }
        }
    }

    private void spawnSingleCollision() {
        furnace = spawn(EntityTypes.FURNACE_MINECART, X0 + 5.5, SINGLE_Z);
        pushedCart = spawn(EntityTypes.MINECART, X0 + 8.5, SINGLE_Z);
        fuel(furnace);
        furnaceMinSpeed = Double.POSITIVE_INFINITY;
    }

    private void spawnTrainCollision() {
        furnace = spawn(EntityTypes.FURNACE_MINECART, X0 + 5.5, TRAIN_Z);
        trainRear = spawn(EntityTypes.MINECART, X0 + 8.5, TRAIN_Z);
        trainFront = spawn(EntityTypes.MINECART, X0 + 9.6, TRAIN_Z);
        Cow cow = EntityTypes.COW.create(level, EntitySpawnReason.COMMAND);
        if (cow == null) throw new IllegalStateException("native cow entity type unavailable");
        cow.setPos(trainFront.getX(), RAIL_Y + 0.1001, TRAIN_Z + 0.5);
        if (!level.addFreshEntity(cow)) throw new IllegalStateException("could not add passenger");
        entities.add(cow);
        if (!cow.startRiding(trainFront)) throw new IllegalStateException("native passenger failed to mount cart");
        passenger = cow;
        fuel(furnace);
        furnaceMinSpeed = Double.POSITIVE_INFINITY;
    }

    private void spawnWallStop() {
        furnace = spawn(EntityTypes.FURNACE_MINECART, X0 + 5.5, WALL_Z);
        fuel(furnace);
        furnace.setDeltaMovement(new Vec3(0.02, 0.0, 0.0));
        wallMaxX = furnace.getX();
    }

    private <T extends AbstractMinecart> T spawn(net.minecraft.world.entity.EntityType<T> type, double x, int z) {
        T cart = type.create(level, EntitySpawnReason.COMMAND);
        if (cart == null) throw new IllegalStateException("minecart type unavailable: " + type);
        cart.setPos(x, RAIL_Y + 0.1001, z + 0.5);
        if (!level.addFreshEntity(cart)) throw new IllegalStateException("could not add minecart");
        entities.add(cart);
        return cart;
    }

    private static void fuel(MinecartFurnace cart) {
        if (!cart.addFuel(cart.position().subtract(2.0, 0.0, 0.0), new ItemStack(Items.COAL))) {
            throw new IllegalStateException("native coal fuel rejected");
        }
    }

    private static int fuelTicks(MinecartFurnace cart) {
        return ((FurnaceMinecartProbeFuelAccess) (Object) cart).gv2$getFuelTicks();
    }

    private static Map<String, Object> sample(int tick, AbstractMinecart first, AbstractMinecart second) {
        Map<String, Object> sample = new LinkedHashMap<>();
        sample.put("tick", tick);
        sample.put("furnaceX", first.getX());
        sample.put("furnaceDeltaX", first.getDeltaMovement().x);
        sample.put("cartX", second.getX());
        sample.put("cartDeltaX", second.getDeltaMovement().x);
        sample.put("furnaceOnRails", first.isOnRails());
        sample.put("cartOnRails", second.isOnRails());
        return sample;
    }

    private boolean evaluate() {
        double furnace5 = ((Number) accelerationTrace.get(4).get("furnaceDeltaX")).doubleValue();
        double reference5 = ((Number) accelerationTrace.get(4).get("cartDeltaX")).doubleValue();
        double furnace20 = ((Number) accelerationTrace.get(19).get("furnaceDeltaX")).doubleValue();
        double reference20 = ((Number) accelerationTrace.get(19).get("cartDeltaX")).doubleValue();
        double furnace40 = ((Number) accelerationTrace.get(39).get("furnaceDeltaX")).doubleValue();
        double reference40 = ((Number) accelerationTrace.get(39).get("cartDeltaX")).doubleValue();
        boolean accelerationMatches = furnace20 >= 0.5 && reference20 >= 0.5
                && furnace40 >= 1.0 && reference40 >= 1.0
                && Math.abs(furnace5 - reference5) <= 0.03
                && Math.abs(furnace20 - reference20) <= 0.05;
        boolean singlePushed = ((Number) output.get("singlePusherMinDeltaX")).doubleValue() >= -0.02
                && ((Number) output.get("singlePusherProgress")).doubleValue() > 0.5
                && ((Number) output.get("singleCartProgress")).doubleValue() > 0.5;
        boolean trainPushed = ((Number) output.get("trainPusherMinDeltaX")).doubleValue() >= -0.02
                && ((Number) output.get("trainPusherProgress")).doubleValue() > 0.5
                && ((Number) output.get("trainFrontMaxDeltaX")).doubleValue() >= 0.3
                // Loaded trains need sustained acceleration, not identical unloaded
                // displacement: native cart collisions and entity tick order differ.
                && ((Number) output.get("trainRearProgress")).doubleValue() > 8.0
                && ((Number) output.get("trainFrontProgress")).doubleValue() > 8.0
                && Boolean.TRUE.equals(output.get("trainPassengerMounted"));
        output.put("furnaceVsPoweredRailAtTick5", List.of(furnace5, reference5));
        output.put("furnaceVsPoweredRailAtTick20", List.of(furnace20, reference20));
        output.put("furnaceVsPoweredRailAtTick40", List.of(furnace40, reference40));
        output.put("minimumRequiredSpeedTick20", 0.5);
        output.put("minimumRequiredSpeedTick40", 1.0);
        output.put("accelerationMatchesPoweredRail", accelerationMatches);
        output.put("singleCollisionPushesForwardWithoutReversing", singlePushed);
        output.put("twoCartRiderTrainAcceleratesForward", trainPushed);
        boolean wallStopsCart = Boolean.TRUE.equals(output.get("wallCollisionObserved"))
                && ((Number) output.get("wallMaxCartX")).doubleValue() < WALL_X;
        output.put("wallStillBlocksFurnaceCart", wallStopsCart);
        return accelerationMatches && singlePushed && trainPushed && wallStopsCart
                && ((Number) output.get("fuelConsumedNatively")).intValue() > 0;
    }

    private void put(BlockPos pos, BlockState state) {
        originalBlocks.putIfAbsent(pos.immutable(), level.getBlockState(pos));
        level.setBlock(pos, state, 3);
    }

    private void discardScenario() {
        if (passenger != null) {
            if (passenger.isPassenger()) passenger.stopRiding();
            passenger.discard();
            passenger = null;
        }
        for (Entity entity : entities) entity.discard();
        entities.clear();
        furnace = null;
        referenceCart = null;
        pushedCart = null;
        trainRear = null;
        trainFront = null;
    }

    private void finish(MinecraftServer server, boolean passed) {
        if (finished) return;
        finished = true;
        output.put("pass", passed);
        cleanup();
        try {
            Files.createDirectories(RESULT.getParent());
            Files.writeString(RESULT, new GsonBuilder().setPrettyPrinting().create().toJson(output));
        } catch (Exception error) { error.printStackTrace(); }
        System.out.println("GV2_FURNACE_MINECART_PROBE " + new com.google.gson.Gson().toJson(output));
        server.halt(false);
    }

    private void cleanup() {
        discardScenario();
        if (level != null) for (Map.Entry<BlockPos, BlockState> entry : originalBlocks.entrySet())
            level.setBlock(entry.getKey(), entry.getValue(), 3);
        if (level != null) for (Map.Entry<ChunkPos, Boolean> entry : forcedChunks.entrySet())
            level.setChunkForced(entry.getKey().x(), entry.getKey().z(), entry.getValue());
        if (level != null && server != null && changedMaxSpeed)
            level.getGameRules().set(GameRules.MAX_MINECART_SPEED, returnMaxSpeed, server);
        originalBlocks.clear();
        forcedChunks.clear();
        changedMaxSpeed = false;
    }
}
