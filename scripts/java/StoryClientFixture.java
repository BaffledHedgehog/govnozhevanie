package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Disposable fixture for the isolated GV2RenderTest client; never enabled in normal play. */
public final class StoryClientFixture implements ModInitializer {
    private static final String PLAYER_NAME = "GV2RenderTest";
    private static final int CHUNK_X = -38;
    private static final int CHUNK_Z = 30;
    private static final int PLAYER_X = -600;
    private static final int PLAYER_Z = 480;
    private static final BlockPos SUPPORT = new BlockPos(-600, 317, 480);
    private static final BlockPos TARGET = new BlockPos(-600, 318, 480);
    private static final int MAX_WAIT_TICKS = 3600;

    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private ServerLevel level;
    private MinecraftServer server;
    private ServerPlayer player;
    private ItemStack[] oldHotbar;
    private GameType oldGameType;
    private BlockPos oldPosition;
    private float oldYRot;
    private float oldXRot;
    private int oldSelectedSlot;
    private long chunkKey;
    private boolean wasForced;
    private boolean fixtureWritten;
    private boolean initialized;
    private boolean done;
    private int ticks;
    private int targetStateId = -1;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            this.server = server;
            level = server.overworld();
            ChunkPos chunk = new ChunkPos(CHUNK_X, CHUNK_Z);
            chunkKey = chunk.pack();
            wasForced = level.getForceLoadedChunks().contains(chunkKey);
            if (!wasForced) level.setChunkForced(CHUNK_X, CHUNK_Z, true);
            ServerTickEvents.END_SERVER_TICK.register(this::tick);
            ServerPlayConnectionEvents.DISCONNECT.register((handler, ignored) -> {
                if (handler.player == player) server.execute(this::cleanup);
            });
            ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
                if (stopping == server) cleanup();
            });
            logNativeLodestone();
        });
    }

    private void tick(MinecraftServer tickingServer) {
        if (done || tickingServer != server) return;
        if (++ticks > MAX_WAIT_TICKS) {
            System.err.println("GV2_STORY_FIXTURE_TIMEOUT waiting_for=" + PLAYER_NAME);
            cleanup();
            return;
        }
        if (!initialized) {
            ServerPlayer connected = server.getPlayerList().getPlayerByName(PLAYER_NAME);
            if (connected == null || level.getChunkSource().getChunkNow(CHUNK_X, CHUNK_Z) == null) return;
            try {
                initializeFor(connected);
            } catch (Throwable failure) {
                System.err.println("GV2_STORY_FIXTURE_SETUP_FAILED " + failure);
                cleanup();
            }
            return;
        }

        BlockState observed = level.getBlockState(TARGET);
        int stateId = Block.getId(observed);
        if (!observed.isAir() && stateId != targetStateId) {
            targetStateId = stateId;
            System.out.println("GV2_STORY_FIXTURE_TARGET block=" + BuiltInRegistries.BLOCK.getKey(observed.getBlock())
                    + " state_id=" + stateId + " state=" + observed);
        }
    }

    private void initializeFor(ServerPlayer connected) {
        player = connected;
        int floorY = 314;
        List<BlockPos> fixture = new ArrayList<>(11);
        for (int x = PLAYER_X - 1; x <= PLAYER_X + 1; x++) {
            for (int z = PLAYER_Z; z <= PLAYER_Z + 2; z++) fixture.add(new BlockPos(x, floorY, z));
        }
        fixture.add(SUPPORT);
        fixture.add(TARGET);

        for (BlockPos pos : fixture) {
            if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) {
                throw new IllegalStateException("fixture cell is not loaded: " + pos);
            }
            BlockState state = level.getBlockState(pos);
            if (!state.isAir() || level.getBlockEntity(pos) != null) {
                throw new IllegalStateException("fixture cell is occupied: " + pos + " = " + state);
            }
            originals.put(pos.immutable(), state);
        }

        Inventory inventory = player.getInventory();
        oldHotbar = new ItemStack[]{inventory.getItem(0).copy(), inventory.getItem(1).copy(), inventory.getItem(2).copy()};
        oldSelectedSlot = inventory.getSelectedSlot();
        oldGameType = player.gameMode.getGameModeForPlayer();
        oldPosition = player.blockPosition().immutable();
        oldYRot = player.getYRot();
        oldXRot = player.getXRot();

        fixtureWritten = true;
        for (int x = PLAYER_X - 1; x <= PLAYER_X + 1; x++) {
            for (int z = PLAYER_Z; z <= PLAYER_Z + 2; z++) {
                level.setBlock(new BlockPos(x, floorY, z), Blocks.STONE.defaultBlockState(), 2);
            }
        }
        level.setBlock(SUPPORT, Blocks.STONE.defaultBlockState(), 2);

        player.setGameMode(GameType.CREATIVE);
        player.teleportTo(level, PLAYER_X + .5, 315.0, PLAYER_Z + .5, java.util.Set.of(), 0, 0, false);
        inventory.setItem(0, Content.ALCHEMIST_JOURNAL.getDefaultInstance());
        inventory.setItem(1, StoryMaps.instruction(level, Content.MAGNETIC_GENERATOR_INSTRUCTION));
        inventory.setItem(2, new ItemStack(Items.LODESTONE));
        inventory.setSelectedSlot(0);
        inventoryMenuBroadcast(player);
        player.connection.send(new ClientboundSetHeldSlotPacket(0));
        initialized = true;
        logNativeLodestone();
        System.out.println("GV2_STORY_FIXTURE_READY player=" + PLAYER_NAME + " position="
                + PLAYER_X + ",315," + PLAYER_Z + " book_slot=0 instruction_map_slot=1 lodestone_slot=2"
                + " support=" + SUPPORT + " target=" + TARGET);
    }

    private static void inventoryMenuBroadcast(ServerPlayer player) {
        player.inventoryMenu.broadcastChanges();
    }

    private void logNativeLodestone() {
        BlockState lodestone = Blocks.LODESTONE.defaultBlockState();
        BlockState crying = Blocks.CRYING_OBSIDIAN.defaultBlockState();
        System.out.println("GV2_LODESTONE_DIAG native_state_id=" + Block.getId(lodestone)
                + " block_key=" + BuiltInRegistries.BLOCK.getKey(Blocks.LODESTONE)
                + " native_state=" + lodestone + " crying_obsidian_state_id=" + Block.getId(crying));
    }

    private void cleanup() {
        if (done || level == null) return;
        done = true;
        try {
            if (player != null) {
                player.releaseUsingItem();
                if (oldHotbar != null) {
                    for (int slot = 0; slot < oldHotbar.length; slot++) player.getInventory().setItem(slot, oldHotbar[slot]);
                    player.getInventory().setSelectedSlot(oldSelectedSlot);
                    player.inventoryMenu.broadcastChanges();
                }
                if (oldGameType != null) player.setGameMode(oldGameType);
                if (oldPosition != null && player.isAlive()) {
                    player.teleportTo(level, oldPosition.getX() + .5, oldPosition.getY(), oldPosition.getZ() + .5,
                            java.util.Set.of(), oldYRot, oldXRot, false);
                }
            }
            if (fixtureWritten) {
                for (var entry : originals.entrySet()) {
                    BlockPos pos = entry.getKey();
                    if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null) {
                        level.setBlock(pos, entry.getValue(), 2);
                    }
                }
                fixtureWritten = false;
            }
        } catch (Throwable failure) {
            System.err.println("GV2_STORY_FIXTURE_CLEANUP_FAILED " + failure);
        } finally {
            if (!wasForced && level.getForceLoadedChunks().contains(chunkKey)) {
                level.setChunkForced(CHUNK_X, CHUNK_Z, false);
            }
            System.out.println("GV2_STORY_FIXTURE_CLEANED");
        }
    }
}
