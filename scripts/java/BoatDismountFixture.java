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
import net.minecraft.world.entity.vehicle.boat.Boat;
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

/** Temporary one-block-deep water fixture for a real vanilla client boat dismount trace. */
public final class BoatDismountFixture implements ModInitializer {
    private static final int ORIGIN_X = 32;
    private static final int ORIGIN_Z = 32;
    private static final int FLOOR_Y = 62;
    private static final int WATER_Y = 63;
    private static final BlockPos BOAT_POS = new BlockPos(ORIGIN_X + 4, WATER_Y, ORIGIN_Z + 4);
    private static final Path OUTPUT = Path.of("../.tools/boat-check/server.csv");

    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final List<String> rows = new ArrayList<>(96);
    private ServerPlayer player;
    private net.minecraft.server.level.ServerLevel level;
    private Vec3 returnPosition;
    private float returnYaw;
    private float returnPitch;
    private Boat boat;
    private boolean mounted;
    private boolean tracing;
    private boolean finished;
    private boolean addedForceload;
    private boolean playerPlaced;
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
            age = 0;
            player = handler.player;
            setup(server.overworld());
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            if (handler.player == player && !finished) finish("DISCONNECTED");
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> tick());
        System.out.println("[boat-dismount-fixture] waiting for GV2BoatTest");
    }

    private void setup(net.minecraft.server.level.ServerLevel level) {
        this.level = level;
        returnPosition = player.position();
        returnYaw = player.getYRot();
        returnPitch = player.getXRot();
        player.setHealth(player.getMaxHealth());
        player.clearFire();
        player.getFoodData().setFoodLevel(20);
        player.getFoodData().setSaturation(5.0F);
        player.closeContainer();
        player.setGameMode(GameType.SURVIVAL);
        AABB fixtureArea = new AABB(ORIGIN_X, FLOOR_Y, ORIGIN_Z,
                ORIGIN_X + 9, WATER_Y + 6, ORIGIN_Z + 9);
        List<Boat> staleBoats = level.getEntitiesOfClass(Boat.class, fixtureArea, candidate -> true);
        for (Boat stale : staleBoats) stale.discard();
        if (!staleBoats.isEmpty()) {
            System.out.println("[boat-dismount-fixture] removed " + staleBoats.size() + " stale boats in isolated fixture area");
        }
        ChunkPos fixtureChunk = ChunkPos.containing(BOAT_POS);
        addedForceload = level.setChunkForced(fixtureChunk.x(), fixtureChunk.z(), true);
        for (int x = ORIGIN_X; x < ORIGIN_X + 9; x++) for (int z = ORIGIN_Z; z < ORIGIN_Z + 9; z++) {
            saveAndSet(level, new BlockPos(x, FLOOR_Y, z), Blocks.STONE.defaultBlockState());
            saveAndSet(level, new BlockPos(x, WATER_Y, z), Blocks.WATER.defaultBlockState());
            for (int y = WATER_Y + 1; y <= WATER_Y + 5; y++) {
                saveAndSet(level, new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
            }
        }
        boat = (Boat) BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("oak_boat"))
                .create(level, EntitySpawnReason.TRIGGERED);
        if (boat == null) { finish("BOAT_CREATE_FAILED"); return; }
        boat.setPos(BOAT_POS.getX() + 0.5, WATER_Y + 0.8, BOAT_POS.getZ() + 0.5);
        boat.setCustomName(Component.literal("GV2BoatFixture"));
        boat.setCustomNameVisible(false);
        level.addFreshEntity(boat);
        rows.add("tick,phase,player_x,player_y,player_z,on_ground,fall_distance,passenger,boat_x,boat_y,boat_z,boat_min_y,boat_max_y,boat_removed");
        System.out.println("[boat-dismount-fixture] created one-layer water tank and oak boat at " + BOAT_POS
                + " y=" + boat.getY() + "; waiting 100 ticks for buoyancy before teleporting player");
    }

    private void saveAndSet(net.minecraft.server.level.ServerLevel level, BlockPos pos, BlockState state) {
        originals.putIfAbsent(pos, level.getBlockState(pos));
        level.setBlock(pos, state, 3);
    }

    private void tick() {
        if (player == null || finished) return;
        age++;
        if (age > 1200) { finish("TIMEOUT"); return; }
        if (!playerPlaced && age >= 100 && boat != null) {
            player.teleportTo(level, BOAT_POS.getX() + 0.5, WATER_Y + 1.3, BOAT_POS.getZ() + 2.5,
                    Set.of(), 180.0F, 0.0F, true);
            playerPlaced = true;
            System.out.println("[boat-dismount-fixture] water/boat settled; teleported player at " + player.position()
                    + " health=" + player.getHealth() + " boat=" + boat.position() + " box=" + boat.getBoundingBox());
        }
        if (!playerPlaced) return;
        if (player.getVehicle() == boat) mounted = true;
        if (mounted && !player.isPassenger() && !tracing) {
            tracing = true;
            System.out.println("[boat-dismount-fixture] server observed dismount at tick " + age);
        }
        if (!tracing) return;
        AABB bb = boat == null ? AABB.ofSize(player.position(), 0, 0, 0) : boat.getBoundingBox();
        rows.add(age + "," + (player.isPassenger() ? "riding" : "dismounted") + ","
                + player.getX() + "," + player.getY() + "," + player.getZ() + ","
                + player.onGround() + "," + player.fallDistance + "," + player.isPassenger() + ","
                + (boat == null ? "NaN,NaN,NaN,NaN,NaN,true" : boat.getX() + "," + boat.getY() + "," + boat.getZ() + ","
                + bb.minY + "," + bb.maxY + "," + boat.isRemoved()));
        if (rows.size() >= 81) finish("CAPTURED");
    }

    private void finish(String status) {
        if (finished) return;
        finished = true;
        if (boat != null && !boat.isRemoved()) boat.discard();
        if (player != null && player.connection != null) {
            player.teleportTo(level, returnPosition.x, returnPosition.y, returnPosition.z,
                    Set.of(), returnYaw, returnPitch, true);
        }
        for (Map.Entry<BlockPos, BlockState> entry : originals.entrySet()) {
            level.setBlock(entry.getKey(), entry.getValue(), 3);
        }
        if (addedForceload) {
            ChunkPos fixtureChunk = ChunkPos.containing(BOAT_POS);
            level.setChunkForced(fixtureChunk.x(), fixtureChunk.z(), false);
        }
        try {
            Files.createDirectories(OUTPUT.getParent());
            Files.writeString(OUTPUT, "status=" + status + System.lineSeparator() + String.join(System.lineSeparator(), rows));
        } catch (Exception exception) {
            exception.printStackTrace();
        }
        System.out.println("GV2_BOAT_DISMOUNT_SERVER " + status + " ticks=" + age + " mounted=" + mounted + " rows=" + (rows.size() - 1));
    }
}
