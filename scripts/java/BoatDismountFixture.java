package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.world.phys.Vec3;

/** Temporary four-block-deep source-water fixture for a real vanilla client boat dismount trace. */
public final class BoatDismountFixture implements ModInitializer {
    private static final int ORIGIN_X = 32;
    private static final int ORIGIN_Z = 32;
    private static final int FLOOR_Y = 79;
    private static final int WATER_BOTTOM_Y = 80;
    private static final int WATER_TOP_Y = 83;
    private static final int WATER_SURFACE_Y = 84;
    private static final BlockPos BOAT_POS = new BlockPos(ORIGIN_X + 4, WATER_BOTTOM_Y, ORIGIN_Z + 4);
    private static final Path WORK = Path.of(System.getProperty("gv2.boatWork", "../.tools/boat-check"));
    private static final Path OUTPUT = WORK.resolve("server.csv");
    private static final Path CLIENT_READY = OUTPUT.resolveSibling("client-ready");
    private static final String[] CASES = {"oak", "chest"};
    private static final String[] BOAT_TYPES = {"oak_boat", "oak_chest_boat"};

    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final List<String> rows = new ArrayList<>(96);
    private ServerPlayer player;
    private net.minecraft.server.level.ServerLevel level;
    private Vec3 returnPosition;
    private float returnYaw;
    private float returnPitch;
    private float returnHealth;
    private float returnSaturation;
    private int returnFood;
    private GameType returnGameType;
    private AbstractBoat boat;
    private boolean mounted;
    private boolean tracing;
    private boolean finished;
    private boolean addedForceload;
    private boolean playerPlaced;
    private boolean fixtureReady;
    private int caseIndex;
    private int age;

    @Override public void onInitialize() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (!handler.player.getGameProfile().name().startsWith("GV2BoatTest")) return;
            if (player != null && !finished) finish("REPLACED");
            originals.clear();
            rows.clear();
            mounted = false;
            tracing = false;
            finished = false;
            addedForceload = false;
            playerPlaced = false;
            fixtureReady = false;
            caseIndex = 0;
            age = 0;
            boat = null;
            player = handler.player;
            try {
                Files.createDirectories(OUTPUT.getParent());
                Files.deleteIfExists(CLIENT_READY);
                Files.deleteIfExists(OUTPUT.resolveSibling("server.csv"));
                Files.deleteIfExists(OUTPUT.resolveSibling("server-finished"));
                for (String testCase : CASES) {
                    Files.deleteIfExists(OUTPUT.resolveSibling(testCase + "-ready"));
                    Files.deleteIfExists(OUTPUT.resolveSibling(testCase + "-done"));
                }
            } catch (Exception exception) {
                throw new RuntimeException(exception);
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            if (handler.player == player && !finished) finish("DISCONNECTED");
        });
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        System.out.println("[boat-dismount-fixture] waiting for GV2BoatTest");
    }

    private void setup(net.minecraft.server.level.ServerLevel level) {
        this.level = level;
        returnPosition = player.position();
        returnYaw = player.getYRot();
        returnPitch = player.getXRot();
        returnHealth = player.getHealth();
        returnFood = player.getFoodData().getFoodLevel();
        returnSaturation = player.getFoodData().getSaturationLevel();
        returnGameType = player.gameMode.getGameModeForPlayer();
        player.setHealth(player.getMaxHealth());
        player.getFoodData().setFoodLevel(20);
        player.getFoodData().setSaturation(5.0F);
        player.closeContainer();
        player.setGameMode(GameType.SURVIVAL);
        AABB fixtureArea = new AABB(ORIGIN_X, FLOOR_Y, ORIGIN_Z,
                ORIGIN_X + 9, WATER_SURFACE_Y + 6, ORIGIN_Z + 9);
        List<AbstractBoat> staleBoats = level.getEntitiesOfClass(AbstractBoat.class, fixtureArea, candidate -> true);
        for (AbstractBoat stale : staleBoats) stale.discard();
        if (!staleBoats.isEmpty()) {
            System.out.println("[boat-dismount-fixture] removed " + staleBoats.size() + " stale boats in isolated fixture area");
        }
        ChunkPos fixtureChunk = ChunkPos.containing(BOAT_POS);
        addedForceload = level.setChunkForced(fixtureChunk.x(), fixtureChunk.z(), true);
        for (int x = ORIGIN_X; x < ORIGIN_X + 9; x++) for (int z = ORIGIN_Z; z < ORIGIN_Z + 9; z++) {
            saveAndSet(level, new BlockPos(x, FLOOR_Y, z), Blocks.STONE.defaultBlockState());
            for (int y = WATER_BOTTOM_Y; y <= WATER_TOP_Y; y++) {
                saveAndSet(level, new BlockPos(x, y, z), Blocks.WATER.defaultBlockState());
            }
            for (int y = WATER_SURFACE_Y; y <= WATER_SURFACE_Y + 5; y++) {
                saveAndSet(level, new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
            }
        }
        createCaseBoat();
        rows.add("case,tick,phase,player_x,player_y,player_z,player_min_y,on_ground,fall_distance,passenger,boat_x,boat_y,boat_z,boat_min_y,boat_max_y,boat_removed,hull_gap,intersects_hull");
    }

    private void createCaseBoat() {
        boat = (AbstractBoat) BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace(BOAT_TYPES[caseIndex]))
                .create(level, EntitySpawnReason.TRIGGERED);
        if (boat == null) { finish("BOAT_CREATE_FAILED"); return; }
        boat.setPos(BOAT_POS.getX() + 0.5, WATER_SURFACE_Y - 0.2, BOAT_POS.getZ() + 0.5);
        boat.setCustomName(Component.literal("GV2BoatFixture"));
        boat.setCustomNameVisible(false);
        level.addFreshEntity(boat);
        System.out.println("[boat-dismount-fixture] created 4-layer source-water tank and " + BOAT_TYPES[caseIndex] + " at " + BOAT_POS
                + " surfaceY=" + WATER_SURFACE_Y + "; waiting 100 ticks for buoyancy before teleporting player");
    }

    private void saveAndSet(net.minecraft.server.level.ServerLevel level, BlockPos pos, BlockState state) {
        originals.putIfAbsent(pos, level.getBlockState(pos));
        level.setBlock(pos, state, 3);
    }

    private void tick(net.minecraft.server.MinecraftServer server) {
        if (player == null || finished) return;
        if (!fixtureReady) {
            if (++age > 600) { finish("AUTH_READY_TIMEOUT"); return; }
            if (!Files.exists(CLIENT_READY)) return;
            setup(server.overworld());
            fixtureReady = true;
            age = 0;
            return;
        }
        age++;
        if (age > 1200) { finish("TIMEOUT"); return; }
        if (!playerPlaced && age >= 100 && boat != null) {
            player.teleportTo(level, BOAT_POS.getX() + 0.5, WATER_SURFACE_Y + 0.3, BOAT_POS.getZ() + 2.5,
                    Set.of(), 180.0F, 0.0F, true);
            playerPlaced = true;
            System.out.println("[boat-dismount-fixture] water/boat settled; teleported player at " + player.position()
                    + " health=" + player.getHealth() + " boat=" + boat.position() + " box=" + boat.getBoundingBox());
            try { Files.writeString(OUTPUT.resolveSibling(CASES[caseIndex] + "-ready"), "ready"); }
            catch (Exception exception) { throw new RuntimeException(exception); }
        }
        if (!playerPlaced) return;
        if (player.getVehicle() == boat) mounted = true;
        if (mounted && !player.isPassenger() && !tracing) {
            tracing = true;
            System.out.println("[boat-dismount-fixture] server observed dismount at tick " + age);
        }
        if (!tracing) return;
        AABB bb = boat == null ? AABB.ofSize(player.position(), 0, 0, 0) : boat.getBoundingBox();
        boolean intersectsHull = boat != null && player.getBoundingBox().intersects(bb);
        rows.add(CASES[caseIndex] + "," + age + "," + (player.isPassenger() ? "riding" : "dismounted") + ","
                + player.getX() + "," + player.getY() + "," + player.getZ() + ","
                + player.getBoundingBox().minY + "," + player.onGround() + "," + player.fallDistance + ","
                + player.isPassenger() + "," + (boat == null ? "NaN,NaN,NaN,NaN,NaN,true,NaN,false"
                : boat.getX() + "," + boat.getY() + "," + boat.getZ() + "," + bb.minY + "," + bb.maxY + ","
                + boat.isRemoved() + "," + (player.getY() - bb.maxY) + "," + intersectsHull));
        if (Files.exists(OUTPUT.resolveSibling(CASES[caseIndex] + "-done"))) {
            if (caseIndex + 1 >= CASES.length) { finish("CAPTURED"); return; }
            boat.discard();
            caseIndex++;
            age = 0;
            mounted = false;
            tracing = false;
            playerPlaced = false;
            createCaseBoat();
        }
    }

    private void finish(String status) {
        if (finished) return;
        finished = true;
        if (boat != null && !boat.isRemoved()) boat.discard();
        if (level != null && player != null && player.connection != null && returnPosition != null) {
            player.teleportTo(level, returnPosition.x, returnPosition.y, returnPosition.z,
                    Set.of(), returnYaw, returnPitch, true);
            player.setGameMode(returnGameType);
            player.setHealth(Math.min(returnHealth, player.getMaxHealth()));
            player.getFoodData().setFoodLevel(returnFood);
            player.getFoodData().setSaturation(returnSaturation);
        }
        if (level != null) for (Map.Entry<BlockPos, BlockState> entry : originals.entrySet()) {
            level.setBlock(entry.getKey(), entry.getValue(), 3);
        }
        if (level != null && addedForceload) {
            ChunkPos fixtureChunk = ChunkPos.containing(BOAT_POS);
            level.setChunkForced(fixtureChunk.x(), fixtureChunk.z(), false);
        }
        try {
            Files.createDirectories(OUTPUT.getParent());
            Files.writeString(OUTPUT, "status=" + status + System.lineSeparator() + String.join(System.lineSeparator(), rows));
            Files.writeString(OUTPUT.resolveSibling("server-finished"), status);
        } catch (Exception exception) {
            exception.printStackTrace();
        }
        System.out.println("GV2_BOAT_DISMOUNT_SERVER " + status + " ticks=" + age + " mounted=" + mounted + " rows=" + (rows.size() - 1));
    }
}
