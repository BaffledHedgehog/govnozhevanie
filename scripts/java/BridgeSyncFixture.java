package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Disposable real-client sneak-bridging fixture. Diagnostics are console/file only. */
public final class BridgeSyncFixture implements ModInitializer {
    private static final int X = 8, Y = 200, Z = 8, LANE_GAP = 8, BLOCKS_PER_PHASE = 12;
    private static final int TIMEOUT = 1600;
    private static final boolean CORNER = Boolean.getBoolean("gv2.bridgeCorner");
    private static final Path OUTPUT = Path.of("bridge-sync-server.csv");
    private final Map<BlockPos, net.minecraft.world.level.block.state.BlockState> originals = new LinkedHashMap<>();
    private final Set<BlockPos> placed = new LinkedHashSet<>();
    private final List<String> rows = new ArrayList<>(1200);
    private final List<ChunkPos> forced = new ArrayList<>(2);
    private ServerPlayer player;
    private ServerLevel level;
    private net.minecraft.world.phys.Vec3 returnPos;
    private float returnYaw, returnPitch;
    private GameType returnMode;
    private boolean returnFlying, started, done;
    private final long createdAt = System.currentTimeMillis();
    private int age;
    private int awaitingPhase = -1;
    private long phasePreparedAt;
    private static final BlockPos REMOVAL_FLOOR = new BlockPos(14, Y, Z + 3 * LANE_GAP);
    private static final BlockPos REMOVAL_WALL = REMOVAL_FLOOR.above();
    private int wallPlacedAt = -1, wallStoneCount = -1;
    private boolean wallRemoved;

    @Override public void onInitialize() {
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (player != null && !done) finish("STOPPED");
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (!handler.player.getGameProfile().name().equals(System.getProperty("gv2.bridgeUser", "GV2BridgeTest"))) return;
            if (player != null && !done) finish("REPLACED");
            reset(); player = handler.player; level = server.overworld(); setup();
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            if (handler.player == player) server.execute(() -> finish("DISCONNECTED"));
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> tick());
        System.out.println("[bridge-sync-fixture] waiting for GV2BridgeTest");
    }

    private void reset() { originals.clear(); placed.clear(); rows.clear(); forced.clear(); age = 0; started = false; done = false; wallPlacedAt = -1; wallStoneCount = -1; wallRemoved = false; }

    private void setup() {
        returnPos = player.position(); returnYaw = player.getYRot(); returnPitch = player.getXRot();
        returnMode = player.gameMode.getGameModeForPlayer(); returnFlying = player.getAbilities().flying;
        player.closeContainer(); player.getInventory().clearContent(); player.setGameMode(GameType.SPECTATOR);
        for (int cx = X >> 4; cx <= (X + 23) >> 4; cx++) for (int cz=Z>>4;cz<=(Z+3*LANE_GAP)>>4;cz++) {
            ChunkPos chunk = new ChunkPos(cx, cz);
            if (!level.getForceLoadedChunks().contains(chunk.pack())) { level.setChunkForced(cx, chunk.z(), true); forced.add(chunk); }
        }
        player.setHealth(player.getMaxHealth()); player.clearFire(); player.getFoodData().setFoodLevel(20);
        player.getAbilities().flying = CORNER; player.onUpdateAbilities();
        rows.add("tick,phase,x,y,z,on_ground,foot_collision,inventory_total,placed_ack,placed_positions_intact,wall_ack,wall_stone_count,wall_removed,wall_block_air");
        System.out.println("[bridge-sync-fixture] prepared at " + X + "," + Y + "," + Z);
    }

    private void preparePhase(int phase) {
        int laneX = X, laneZ=Z+phase*LANE_GAP;
        for (int x=laneX;x<=laneX+17;x++) put(new BlockPos(x,Y,laneZ),
                x<=laneX+4?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState());
        var item=phase==0?Items.STONE:phase==1?Items.NOTE_BLOCK:Content.MINER_CORE_ITEM;
        player.getInventory().clearContent(); player.getInventory().setItem(0, new ItemStack(item,64));
        player.getInventory().setSelectedSlot(0);
        player.setGameMode(CORNER ? GameType.SPECTATOR : GameType.SURVIVAL);
        player.teleportTo(level, laneX + 4.5, Y + 1, laneZ + (CORNER ? 1.295 : .5), Set.of(), 0, 0, false);
        if (CORNER) { awaitingPhase = phase;phasePreparedAt = System.currentTimeMillis(); }
        player.inventoryMenu.broadcastFullState();
    }

    private void prepareRemovalPhase() {
        for (int x = X; x <= X + 22; x++) put(new BlockPos(x, Y, Z + 3 * LANE_GAP), Blocks.STONE.defaultBlockState());
        put(REMOVAL_WALL, Blocks.AIR.defaultBlockState());
        player.getInventory().clearContent(); player.getInventory().setItem(0, new ItemStack(Items.STONE, 64));
        player.getInventory().setSelectedSlot(0); player.setGameMode(GameType.SURVIVAL);
        player.teleportTo(level, 12.5, Y + 1, Z + 3 * LANE_GAP + .5, Set.of(), 0, 0, false);
        if (CORNER) { player.setGameMode(GameType.SPECTATOR);awaitingPhase = 3;phasePreparedAt = System.currentTimeMillis(); }
        player.inventoryMenu.broadcastFullState();
    }

    private void put(BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        originals.putIfAbsent(pos.immutable(), level.getBlockState(pos)); level.setBlock(pos, state, 3);
    }

    private void tick() {
        if (done || player == null) return;
        if (!started) {
            if (CORNER) {
                try {
                    Path ready = Path.of(System.getProperty("gv2.bridgeWork")).resolve("bridge-client-ready");
                    if (!Files.exists(ready) || Files.getLastModifiedTime(ready).toMillis() < createdAt) return;
                } catch (Exception error) { throw new RuntimeException(error); }
            }
            for (ChunkPos c:forced) if(level.getChunkSource().getChunkNow(c.x(),c.z())==null) return;
            preparePhase(0);started=true;
        }
        if (CORNER && awaitingPhase >= 0) {
            try {
                Path ready = Path.of(System.getProperty("gv2.bridgeWork")).resolve("bridge-phase-ready-" + awaitingPhase);
                if (!Files.exists(ready) || Files.getLastModifiedTime(ready).toMillis() < phasePreparedAt) return;
                player.setGameMode(GameType.SURVIVAL);
                player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
                player.teleportTo(level, X + 4.5, Y + 1,
                        Z + awaitingPhase * LANE_GAP + (awaitingPhase == 3 ? .5 : 1.295), Set.of(), 0, 0, false);
                awaitingPhase = -1;
            } catch (Exception error) { throw new RuntimeException(error); }
        }
        age++;
        if (age > TIMEOUT) { finish("TIMEOUT"); return; }
        if (!started || !player.isAlive()) return;
        int phase = Math.min(3, age / 320);
        if (phase > 0 && phase < 3 && age % 320 == 0) preparePhase(phase);
        if (phase == 3 && age == 960) prepareRemovalPhase();
        if (phase < 3) for (int i = 0; i < 12; i++) {
            BlockPos pos = new BlockPos(X + 5 + i, Y, Z+phase*LANE_GAP);
            if (!level.getBlockState(pos).isAir()) placed.add(pos);
        }
        if (phase == 3 && wallPlacedAt < 0 && !level.getBlockState(REMOVAL_WALL).isAir()) {
            wallPlacedAt = age;
            wallStoneCount = stoneCount();
        }
        if (phase == 3 && wallPlacedAt >= 0 && !wallRemoved && age >= wallPlacedAt + 8) {
            level.setBlock(REMOVAL_WALL, Blocks.AIR.defaultBlockState(), 3);
            wallRemoved = true;
        }
        BlockPos foot = BlockPos.containing(player.getX(), player.getY() - .01, player.getZ());
        int count = 0; for (int i=0;i<player.getInventory().getContainerSize();i++) count+=player.getInventory().getItem(i).getCount();
        boolean intact = placed.stream().allMatch(pos -> !level.getBlockState(pos).isAir());
        rows.add(age + "," + phase + "," + player.getX() + "," + player.getY() + "," + player.getZ() + ","
                + player.onGround() + "," + !level.getBlockState(foot).getCollisionShape(level, foot).isEmpty()
                + "," + count + "," + placed.size() + "," + intact + "," + (wallPlacedAt >= 0)
                + "," + wallStoneCount + "," + wallRemoved + "," + level.getBlockState(REMOVAL_WALL).isAir());
        if (age >= 1400) finish("TIMEOUT");
    }

    private int stoneCount() {
        int count = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            var stack = player.getInventory().getItem(i);
            if (stack.is(Items.STONE)) count += stack.getCount();
        }
        return count;
    }

    private void finish(String status) {
        if (done) return;
        done = true;
        boolean intact = placed.stream().allMatch(pos -> !level.getBlockState(pos).isAir());
        if (level != null) {
            for (var e : originals.entrySet()) level.setBlock(e.getKey(), e.getValue(), 3);
            if (player != null && player.connection != null) {
                player.getInventory().clearContent();
                if (returnPos != null) player.teleportTo(level, returnPos.x, returnPos.y, returnPos.z, Set.of(), returnYaw, returnPitch, false);
                player.setGameMode(returnMode); player.getAbilities().flying = returnFlying; player.onUpdateAbilities();
            }
            for (ChunkPos c : forced) level.setChunkForced(c.x(), c.z(), false);
        }
        rows.add(0, "status=" + status + ",placed=" + placed.size() + ",all_placed_positions_intact=" + intact);
        try { if (OUTPUT.getParent()!=null) Files.createDirectories(OUTPUT.getParent()); Files.write(OUTPUT, rows); }
        catch (Exception e) { e.printStackTrace(); }
        System.out.println("GV2_BRIDGE_SYNC_SERVER " + status + " age=" + age + " placed=" + placed.size()
                + " intact=" + intact + " wallStoneCount=" + wallStoneCount + " wallRemoved=" + wallRemoved);
    }
}
