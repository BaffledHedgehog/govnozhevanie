package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Disposable water tank for real-client boat-item placement traces. */
public final class BoatPlacementFixture implements ModInitializer {
    private static final Path WORK = Path.of(System.getProperty("gv2.boatWork", "../.tools/boat-placement"));
    private static final int FLOOR_Y = 79;
    private static final int WATER_BOTTOM = 80;
    private static final int WATER_TOP = 83;
    private static final int SURFACE_Y = 84;
    private static final int MIN_X = 51, MAX_X = 60, MIN_Z = 51, MAX_Z = 60;
    private static final AABB TANK = new AABB(50, FLOOR_Y, 50, 61, SURFACE_Y + 5, 61);
    private static final String[] CASES = {"above_oak", "above_chest", "under_oak", "under_chest"};
    private static final String[] ITEMS = {"oak_boat", "oak_chest_boat", "oak_boat", "oak_chest_boat"};

    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final List<String> rows = new ArrayList<>(360);
    private ServerPlayer player;
    private ServerLevel level;
    private Vec3 returnPosition;
    private float returnYaw, returnPitch;
    private GameType returnGameType;
    private boolean returnFlying, returnMayfly, addedForceload, finished;
    private int phase = -1, phaseTicks, traceTicks;
    private ItemStack returnSelectedStack;
    private ItemStack returnSlotZeroStack;
    private int returnSelectedSlot;

    @Override public void onInitialize() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (!handler.player.getGameProfile().name().equals("GV2BoatPlace")) return;
            if (player != null && !finished) cleanup();
            reset();
            player = handler.player;
            prepareFiles();
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            if (handler.player == player && !finished) server.execute(this::cleanup);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> cleanup());
        ServerTickEvents.END_SERVER_TICK.register(server -> tick());
        System.out.println("[boat-placement-fixture] waiting for GV2BoatPlace");
    }

    private void reset() {
        originals.clear(); rows.clear(); phase = -1; phaseTicks = 0;
        finished = false; addedForceload = false;
        returnPosition=null;
    }

    private void prepareFiles() {
        try {
            Files.createDirectories(WORK);
            for (String testCase : CASES) {
                Files.deleteIfExists(WORK.resolve(testCase + "-ready"));
                Files.deleteIfExists(WORK.resolve(testCase + "-used"));
                Files.deleteIfExists(WORK.resolve(testCase + "-observed"));
            }
            Files.deleteIfExists(WORK.resolve("server.csv"));
            Files.deleteIfExists(WORK.resolve("finished"));
            Files.deleteIfExists(WORK.resolve("client.json"));
            Files.deleteIfExists(WORK.resolve("client-finished"));
            Files.deleteIfExists(WORK.resolve("client-ready"));
        } catch (Exception e) { throw new RuntimeException(e); }
    }
    private void setup(ServerLevel world) {
        level = world;
        returnPosition = player.position(); returnYaw = player.getYRot(); returnPitch = player.getXRot();
        returnGameType = player.gameMode.getGameModeForPlayer();
        returnFlying = player.getAbilities().flying; returnMayfly = player.getAbilities().mayfly;
        returnSelectedSlot = player.getInventory().getSelectedSlot();
        returnSelectedStack = player.getInventory().getItem(returnSelectedSlot).copy();
        returnSlotZeroStack = player.getInventory().getItem(0).copy();

        ChunkPos chunk = new ChunkPos(MIN_X >> 4, MIN_Z >> 4);
        addedForceload = !level.getForceLoadedChunks().contains(chunk.pack());
        if (addedForceload) level.setChunkForced(chunk.x(), chunk.z(), true);

        for (int x = MIN_X; x <= MAX_X; x++) for (int z = MIN_Z; z <= MAX_Z; z++) {
            set(new BlockPos(x, FLOOR_Y, z), Blocks.STONE.defaultBlockState());
            boolean wall = x == MIN_X || x == MAX_X || z == MIN_Z || z == MAX_Z;
            for (int y = WATER_BOTTOM; y <= SURFACE_Y + 3; y++) {
                set(new BlockPos(x, y, z), wall ? Blocks.GLASS.defaultBlockState()
                        : y <= WATER_TOP ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState());
            }
        }

        phase = 0;
        prepareCase();
    }

    private void prepareCase() {
        discardTestBoats();
        player.closeContainer();
        player.setHealth(player.getMaxHealth()); player.clearFire();
        player.setGameMode(GameType.SURVIVAL);
        player.getAbilities().mayfly = true; player.getAbilities().flying = true; player.onUpdateAbilities();

        boolean above = phase < 2;
        float pitch = above ? 35.0F : 0.0F;
        double x = 55.5;
        double y = above ? 85.1 : 81.1;
        double z = above ? 55.5 : 54.5;
        player.teleportTo(level, x, y, z, Set.of(), 0.0F, above ? 80.0F : pitch, true);

        var item = BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(ITEMS[phase]));
        player.getInventory().setSelectedSlot(0);
        player.getInventory().setItem(0, new ItemStack(item, 64));
        player.inventoryMenu.broadcastFullState();
        phaseTicks = 0;
        traceTicks = 0;
        try { Files.deleteIfExists(WORK.resolve(CASES[phase] + "-used")); }
        catch (Exception e) { throw new RuntimeException(e); }
        writeMarker(CASES[phase] + "-ready", "ready");
        System.out.println("[boat-placement-fixture] case=" + CASES[phase] + " player=" + player.position()
                + " eye=" + player.getEyePosition() + " held=" + ITEMS[phase] + "x64");
    }

    private void tick() {
        if (player == null || finished) return;
        if(phase<0){if(Files.exists(WORK.resolve("client-ready")))setup(player.level());return;}
        if (++phaseTicks > 600) { finish("TIMEOUT_" + CASES[phase]); return; }
        if (!Files.exists(WORK.resolve(CASES[phase] + "-used"))) return;

        AABB area = TANK.inflate(0.2);
        List<AbstractBoat> boats = level.getEntitiesOfClass(AbstractBoat.class, area, boat -> true);
        int stackCount = player.getMainHandItem().getCount();
        if (++traceTicks <= 100) {
            if (boats.isEmpty()) {
                rows.add(CASES[phase] + "," + traceTicks + ",none," + stackCount + ",NaN,NaN,NaN,false,false");
            } else {
                for (AbstractBoat boat : boats) rows.add(CASES[phase] + "," + traceTicks + "," + boat.getUUID()
                        + "," + stackCount + "," + boat.getX() + "," + boat.getY() + "," + boat.getZ()
                        + "," + boat.isInWater() + "," + boat.isUnderWater());
            }
        }
        if (traceTicks < 100 || !Files.exists(WORK.resolve(CASES[phase]+"-observed"))) return;
        if (phase == CASES.length - 1) { finish("CAPTURED"); return; }
        phase++;
        prepareCase();
    }

    private void set(BlockPos pos, BlockState state) {
        originals.putIfAbsent(pos.immutable(), level.getBlockState(pos));
        level.setBlock(pos, state, 3);
    }

    private void discardTestBoats() {
        if (level == null) return;
        for (AbstractBoat boat : level.getEntitiesOfClass(AbstractBoat.class, TANK, candidate -> true)) boat.discard();
    }

    private void writeMarker(String name, String value) {
        try { Files.writeString(WORK.resolve(name), value); }
        catch (Exception e) { throw new RuntimeException(e); }
    }

    private void finish(String status) {
        if (finished) return;
        finished = true;
        try {
            Files.writeString(WORK.resolve("server.csv"), "status=" + status + System.lineSeparator()
                    + "case,tick,boat_id,held_count,x,y,z,in_water,under_water" + System.lineSeparator()
                    + String.join(System.lineSeparator(), rows));
            Files.writeString(WORK.resolve("finished"), status);
        } catch (Exception e) { e.printStackTrace(); }
        cleanup();
        System.out.println("GV2_BOAT_PLACEMENT_FIXTURE " + status + " rows=" + rows.size());
    }

    private void cleanup() {
        if (finished && level == null) return;
        finished = true;
        discardTestBoats();
        if (level != null) {
            for (Map.Entry<BlockPos, BlockState> entry : originals.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
            if (addedForceload) {
                ChunkPos chunk = new ChunkPos(MIN_X >> 4, MIN_Z >> 4);
                level.setChunkForced(chunk.x(), chunk.z(), false);
            }
        }
        if (player != null && !player.isRemoved() && returnPosition!=null) {
            player.setGameMode(returnGameType);
            player.getAbilities().mayfly = returnMayfly; player.getAbilities().flying = returnFlying;
            player.onUpdateAbilities();
            player.getInventory().setItem(0, returnSlotZeroStack == null ? ItemStack.EMPTY : returnSlotZeroStack);
            if (returnSelectedSlot != 0) player.getInventory().setItem(returnSelectedSlot,
                    returnSelectedStack == null ? ItemStack.EMPTY : returnSelectedStack);
            player.getInventory().setSelectedSlot(returnSelectedSlot); player.inventoryMenu.broadcastFullState();
            player.teleportTo(level, returnPosition.x, returnPosition.y, returnPosition.z, Set.of(), returnYaw, returnPitch, true);
        }
        originals.clear(); player = null; level = null;
    }
}
