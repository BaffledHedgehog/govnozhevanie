package dev.govnoshevanie2;

import com.google.gson.JsonObject;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import com.github.retrooper.packetevents.protocol.world.states.type.StateType;
import com.github.retrooper.packetevents.protocol.world.states.type.StateTypes;
import ac.grim.grimac.utils.collisions.CollisionData;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Real-client movement trace near copper-powered pistons moving lodestone and intangible wire. */
public final class CollisionSyncFixture implements ModInitializer {
    private static final int X = -574, FLOOR_Y = 250, Z = 514;
    private static final int[] LANES = {X, X + 4, X + 8};
    private static final int PISTON_X = X - 4, PISTON_Z = Z + 6, RIG_Y = FLOOR_Y + 1;
    private static final int PHASE_TICKS = 100;
    private static final Path OUTPUT = Path.of("../.tools/collision-check/server.csv");
    private static final Path CLIENT_READY = Path.of("../.tools/collision-check/client-ready.txt");
    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final List<String> rows = new ArrayList<>(360);
    private ServerPlayer player;
    private ServerLevel level;
    private net.minecraft.world.phys.Vec3 returnPosition;
    private float returnYaw, returnPitch;
    private GameType returnMode;
    private boolean returnFlying, setup, finished;
    private final List<ChunkPos> addedForceload = new ArrayList<>(2);
    private int age;

    @Override public void onInitialize() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (!handler.player.getGameProfile().name().startsWith("GV2Coll")) return;
            if (player != null && !finished) finish("REPLACED");
            reset();
            player = handler.player;
            setup(server.overworld());
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            var disconnected = handler.player;
            server.execute(() -> {
                if (disconnected == player && !finished) finish(age >= 230 ? "CAPTURED" : "DISCONNECTED");
            });
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> tick());
        System.out.println("[collision-sync-fixture] waiting for GV2CollisionTest");
    }

    private void reset() {
        originals.clear(); rows.clear(); age = 0; setup = false; finished = false; addedForceload.clear();
    }

    private void setup(ServerLevel level) {
        this.level = level;
        returnPosition = player.position(); returnYaw = player.getYRot(); returnPitch = player.getXRot();
        returnMode = player.gameMode.getGameModeForPlayer(); returnFlying = player.getAbilities().flying;
        player.setGameMode(GameType.SPECTATOR);
        for (int chunkX = (X - 8) >> 4; chunkX <= (X + 10) >> 4; chunkX++) {
            var chunk = new ChunkPos(chunkX, Z >> 4);
            if (!level.getForceLoadedChunks().contains(chunk.pack())) {
                level.setChunkForced(chunk.x(), chunk.z(), true);
                addedForceload.add(chunk);
            }
        }
    }

    private void prepare() {
        AABB area = new AABB(X - 8, FLOOR_Y, Z - 1, X + 11, FLOOR_Y + 5, Z + 13);
        for (BlockPos pos : BlockPos.betweenClosed(
                new BlockPos((int)area.minX, (int)area.minY, (int)area.minZ),
                new BlockPos((int)area.maxX - 1, (int)area.maxY - 1, (int)area.maxZ - 1))) {
            if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null) {
                finish("FIXTURE_OCCUPIED at " + pos);
                return;
            }
        }
        for (int lane : LANES) {
            for (int x = lane - 1; x <= lane + 1; x++) {
                for (int z = Z - 1; z <= Z + 12; z++) {
                    set(new BlockPos(x, FLOOR_Y, z), (lane == X + 4 ? Blocks.DIRT : Blocks.STONE).defaultBlockState());
                    for (int y = FLOOR_Y + 1; y <= FLOOR_Y + 4; y++) set(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
                }
            }
        }
        for (int z = Z + 2; z <= Z + 7; z++) {
            set(new BlockPos(X, FLOOR_Y + 1, z), Blocks.REDSTONE_WIRE.defaultBlockState());
            set(new BlockPos(X + 4, FLOOR_Y + 1, z), Blocks.SHORT_GRASS.defaultBlockState());
        }
        set(new BlockPos(X + 8, FLOOR_Y + 1, Z + 6), Blocks.STONE.defaultBlockState());
        set(new BlockPos(X + 8, FLOOR_Y + 2, Z + 6), Blocks.STONE.defaultBlockState());
        preparePiston();
        player.setGameMode(GameType.SURVIVAL);
        player.setHealth(player.getMaxHealth());
        player.clearFire();
        player.getFoodData().setFoodLevel(20);
        player.getAbilities().flying = false; player.onUpdateAbilities();
        player.teleportTo(level, X + 0.5, FLOOR_Y + 1, Z + 0.5, Set.of(), 0, 0, false);
        rows.add("tick,phase,x,y,z,no_collision,inside_block,collision_boxes,box_min_y,box_max_y,pe_name,pe_solid,grim_no_collision,cached_type,cached_no_collision,piston_state,lodestone1,lodestone2,lodestone3,grim_lodestone1,grim_lodestone2,grim_lodestone3");
        setup = true;
        System.out.println("[collision-sync-fixture] prepared wire/plant/wall lanes at " + X + "," + FLOOR_Y + "," + Z);
    }

    private void set(BlockPos pos, BlockState state) {
        originals.putIfAbsent(pos.immutable(), level.getBlockState(pos));
        level.setBlock(pos, state, 3);
    }

    private void tick() {
        if (finished || player == null || level == null) return;
        if (!setup) {
            if (level.getChunkSource().getChunkNow((X - 8) >> 4, Z >> 4) == null
                    || level.getChunkSource().getChunkNow((X + 10) >> 4, Z >> 4) == null) return;
            prepare();
            return;
        }
        if (!Files.exists(CLIENT_READY)) return;
        age++;
        if (age > 270) { finish("CAPTURED"); return; }
        if (age == 70) level.setBlock(clockInput(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
        if (age == 90) level.setBlock(clockInput(), Blocks.AIR.defaultBlockState(), 3);
        if (age == PHASE_TICKS || age == PHASE_TICKS * 2) {
            int lane = LANES[age / PHASE_TICKS];
            player.teleportTo(level, lane + 0.5, FLOOR_Y + 1, Z + 0.5, Set.of(), 0, 0, false);
            System.out.println("[collision-sync-fixture] starting lane " + (age / PHASE_TICKS));
        }
        if (age > 270) { finish("CAPTURED"); return; }
        String phase = age <= PHASE_TICKS ? "redstone_wire" : age <= PHASE_TICKS * 2 ? "short_grass" : "solid_wall";
        BlockPos feet = BlockPos.containing(player.getX(), player.getY(), player.getZ());
        BlockState state = level.getBlockState(feet);
        var shape = state.getCollisionShape(level, feet, CollisionContext.of(player));
        var box = player.getBoundingBox();
        String blockName = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        StateType peState = StateTypes.getByName(blockName);
        CollisionData grimShape = peState == null ? null : CollisionData.getData(peState);
        var grimPlayer = ac.grim.grimac.GrimAPI.INSTANCE.getPlayerDataManager().getPlayer(player.getUUID());
        var cached = grimPlayer == null ? null : grimPlayer.compensatedWorld.getBlock(feet.getX(), feet.getY(), feet.getZ());
        String pistonState = BuiltInRegistries.BLOCK.getKey(level.getBlockState(piston()).getBlock()).toString();
        rows.add(age + "," + phase + "," + player.getX() + "," + player.getY() + "," + player.getZ() + ","
                + level.noCollision(player, box) + "," + blockName + ","
                + shape.toAabbs().size() + "," + box.minY + "," + box.maxY + ","
                + (peState == null ? "null" : peState.getName()) + "," + (peState != null && peState.isSolid()) + ","
                + (grimShape == CollisionData.NO_COLLISION) + "," + (cached == null ? "null" : cached.getType().getName())
                + "," + (cached != null && CollisionData.getData(cached.getType()) == CollisionData.NO_COLLISION)
                + "," + pistonState + "," + nativeType(new BlockPos(PISTON_X + 1, RIG_Y, PISTON_Z))
                + "," + nativeType(new BlockPos(PISTON_X + 2, RIG_Y, PISTON_Z))
                + "," + nativeType(new BlockPos(PISTON_X + 3, RIG_Y, PISTON_Z))
                + "," + cachedType(grimPlayer, PISTON_X + 1, RIG_Y, PISTON_Z)
                + "," + cachedType(grimPlayer, PISTON_X + 2, RIG_Y, PISTON_Z)
                + "," + cachedType(grimPlayer, PISTON_X + 3, RIG_Y, PISTON_Z));
    }

    private void preparePiston() {
        for (int x = PISTON_X - 3; x <= PISTON_X + 5; x++) {
            for (int z = PISTON_Z; z <= PISTON_Z + 2; z++)
                set(new BlockPos(x, FLOOR_Y, z), Blocks.STONE.defaultBlockState());
        }
        set(piston(), Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST));
        set(conductor(), Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState());
        set(chain(), Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState());
        set(heart(), Content.MECHANISM_HEART.defaultBlockState());
        set(repeater(), Blocks.REPEATER.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
        for (int x = PISTON_X + 1; x <= PISTON_X + 3; x++)
            set(new BlockPos(x, RIG_Y, PISTON_Z), Blocks.LODESTONE.defaultBlockState());
        set(torchClock(), Blocks.REDSTONE_BLOCK.defaultBlockState());
    }

    private String nativeType(BlockPos pos) {
        return BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).toString();
    }

    private static String cachedType(ac.grim.grimac.player.GrimPlayer grimPlayer, int x, int y, int z) {
        var cached = grimPlayer == null ? null : grimPlayer.compensatedWorld.getBlock(x, y, z);
        return cached == null ? "null" : cached.getType().getName();
    }

    private BlockPos piston() { return new BlockPos(PISTON_X, RIG_Y, PISTON_Z); }
    private BlockPos conductor() { return new BlockPos(PISTON_X - 1, RIG_Y, PISTON_Z); }
    private BlockPos chain() { return new BlockPos(PISTON_X - 1, RIG_Y, PISTON_Z + 1); }
    private BlockPos heart() { return new BlockPos(PISTON_X - 1, RIG_Y, PISTON_Z + 2); }
    private BlockPos repeater() { return new BlockPos(PISTON_X - 2, RIG_Y, PISTON_Z); }
    private BlockPos clockInput() { return new BlockPos(PISTON_X - 3, RIG_Y, PISTON_Z); }
    private BlockPos torchClock() { return new BlockPos(PISTON_X - 3, RIG_Y, PISTON_Z + 2); }

    private void finish(String status) {
        if (finished) return;
        finished = true;
        if (level != null) {
            for (var entry : originals.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
            if (player != null && returnPosition != null && player.connection != null) {
                player.teleportTo(level, returnPosition.x, returnPosition.y, returnPosition.z,
                        Set.of(), returnYaw, returnPitch, false);
                player.setGameMode(returnMode);
                player.getAbilities().flying = returnFlying; player.onUpdateAbilities();
            }
            for (var chunk : addedForceload) level.setChunkForced(chunk.x(), chunk.z(), false);
        }
        try {
            Files.createDirectories(OUTPUT.getParent());
            Files.writeString(OUTPUT, "status=" + status + System.lineSeparator() + String.join(System.lineSeparator(), rows));
        } catch (Exception error) { error.printStackTrace(); }
        System.out.println("GV2_COLLISION_SYNC_SERVER " + status + " ticks=" + age + " rows=" + rows.size());
    }
}
