package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Temporary, guarded actual-client fixture for stack defaults, storm-map rendering, and drill cracks. */
public final class MechanicsClientFixture implements ModInitializer {
    private static final String PLAYER_NAME = "GV2RenderTest";
    private static final int CHUNK_X = -38, CHUNK_Z = 30;
    private static final int MIN_X = -600, MAX_X = -597, ORE_Y = 314, MIN_Z = 484, MAX_Z = 485;
    private static final BlockPos DRILL = new BlockPos(-600, 315, 484);
    private static final int MAX_WAIT_TICKS = 1800;

    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private ServerLevel level;
    private MinecraftServer server;
    private ServerPlayer player;
    private ItemStack[] oldInventory;
    private GameType oldGameType;
    private Vec3 oldPosition;
    private float oldYaw, oldPitch;
    private int oldSelectedSlot;
    private long chunkKey;
    private boolean wasForced, fixtureWritten, initialized, done;
    private int ticks;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            this.server = server;
            level = server.overworld();
            chunkKey = ChunkPos.pack(CHUNK_X, CHUNK_Z);
            wasForced = level.getForceLoadedChunks().contains(chunkKey);
            if (!wasForced) level.setChunkForced(CHUNK_X, CHUNK_Z, true);
            ServerTickEvents.END_SERVER_TICK.register(this::tick);
            ServerPlayConnectionEvents.DISCONNECT.register((handler, ignored) -> {
                if (handler.player == player) server.execute(this::cleanup);
            });
            ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
                if (stopping == server) cleanup();
            });
        });
    }

    private void tick(MinecraftServer tickingServer) {
        if (done || tickingServer != server) return;
        if (++ticks > MAX_WAIT_TICKS) {
            System.err.println("GV2_MECHANICS_FIXTURE_TIMEOUT player=" + PLAYER_NAME);
            cleanup();
            return;
        }
        if (initialized) return;
        ServerPlayer connected = server.getPlayerList().getPlayerByName(PLAYER_NAME);
        if (connected == null || level.getChunkSource().getChunkNow(CHUNK_X, CHUNK_Z) == null) return;
        try {
            setup(connected);
        } catch (Throwable failure) {
            System.err.println("GV2_MECHANICS_FIXTURE_SETUP_FAILED " + failure);
            cleanup();
        }
    }

    private void setup(ServerPlayer connected) {
        player = connected;
        ArrayList<BlockPos> fixture = new ArrayList<>();
        for (int x = MIN_X; x <= MAX_X; x++) {
            for (int z = MIN_Z; z <= MAX_Z; z++) fixture.add(new BlockPos(x, ORE_Y, z));
        }
        fixture.add(DRILL);
        for (int x = -599; x <= -598; x++) {
            for (int z = 480; z <= 481; z++) fixture.add(new BlockPos(x, 314, z));
        }
        for (BlockPos pos : fixture) {
            if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null)
                throw new IllegalStateException("fixture cell is not loaded: " + pos);
            if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null)
                throw new IllegalStateException("fixture cell is occupied: " + pos + " = " + level.getBlockState(pos));
            originals.put(pos.immutable(), level.getBlockState(pos));
        }

        Inventory inventory = player.getInventory();
        oldInventory = new ItemStack[inventory.getContainerSize()];
        for (int slot = 0; slot < oldInventory.length; slot++) oldInventory[slot] = inventory.getItem(slot).copy();
        oldSelectedSlot = inventory.getSelectedSlot();
        oldGameType = player.gameMode.getGameModeForPlayer();
        oldPosition = player.position();
        oldYaw = player.getYRot();
        oldPitch = player.getXRot();

        fixtureWritten = true;
        clearTestProduction();
        for (int x = MIN_X; x <= MAX_X; x++) {
            for (int z = MIN_Z; z <= MAX_Z; z++) {
                BlockPos pos = new BlockPos(x, ORE_Y, z);
                level.setBlock(pos, Blocks.DIAMOND_ORE.defaultBlockState(), 3);
                OreOrigins.markNatural(level, pos);
            }
        }
        for (int x = -599; x <= -598; x++) {
            for (int z = 480; z <= 481; z++) level.setBlock(new BlockPos(x, 314, z), Blocks.STONE.defaultBlockState(), 3);
        }
        level.setBlock(DRILL, Content.LIVING_DRILL.defaultBlockState(), 3);

        OrePatch patch = new OrePatch(level, new BlockPos(MIN_X, ORE_Y, MIN_Z), false);
        OrePatch.Status status = patch.step(256);
        if (status != OrePatch.Status.READY || patch.positions.size() != 8 || patch.drills.isEmpty())
            throw new IllegalStateException("unexpected natural patch: status=" + status + " ores="
                    + patch.positions.size() + " drills=" + patch.drills.size());
        long now = level.getGameTime();
        DrillProductionData.adopt(level, Long.MIN_VALUE, patch.patchKey(), now, now - 420);

        player.setGameMode(GameType.CREATIVE);
        player.teleportTo(level, -598.5, 315.0, 480.5, java.util.Set.of(), 0.0F, 15.0F, false);
        inventory.setItem(0, new ItemStack(Items.ENDER_PEARL, 64));
        inventory.setItem(1, new ItemStack(Items.SNOWBALL, 64));
        inventory.setItem(2, new ItemStack(Items.BAMBOO_RAFT, 64));
        inventory.setItem(3, new ItemStack(Items.POTION, 64));
        inventory.setItem(4, new ItemStack(Items.WRITABLE_BOOK, 64));
        inventory.setItem(5, new ItemStack(Items.MUSIC_DISC_13, 64));
        inventory.setItem(6, new ItemStack(Items.DIAMOND_HORSE_ARMOR, 64));
        inventory.setItem(7, StoryMaps.instruction(level, Content.STORM_SAFETY_INSTRUCTION));
        inventory.setItem(8, new ItemStack(Items.WOLF_ARMOR));
        inventory.setSelectedSlot(0);
        player.inventoryMenu.broadcastChanges();
        player.connection.send(new ClientboundSetHeldSlotPacket(0));
        initialized = true;
        System.out.println("GV2_MECHANICS_FIXTURE_READY player=" + PLAYER_NAME + " patch=" + patch.patchKey()
                + " ores=8 credit=" + DrillProductionData.update(level, patch.patchKey(), now, 8, patch.averageHardnessMilli()).credit()
                + " position=-598.5,315,480.5 facing=south pitch=15 items=slots0-8");
    }

    private void cleanup() {
        if (done || level == null) return;
        done = true;
        try {
            boolean online = player != null && server.getPlayerList().getPlayer(player.getUUID()) == player;
            if (player != null) {
                player.releaseUsingItem();
                if (oldInventory != null) {
                    for (int slot = 0; slot < oldInventory.length; slot++) player.getInventory().setItem(slot, oldInventory[slot]);
                    player.getInventory().setSelectedSlot(oldSelectedSlot);
                    if (online) player.inventoryMenu.broadcastChanges();
                }
                if (oldGameType != null) player.setGameMode(oldGameType);
                if (online && oldPosition != null && player.isAlive())
                    player.teleportTo(level, oldPosition.x, oldPosition.y, oldPosition.z,
                            java.util.Set.of(), oldYaw, oldPitch, false);
            }
            if (fixtureWritten) {
                for (var entry : originals.entrySet()) {
                    BlockPos pos = entry.getKey();
                    if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null)
                        level.setBlock(pos, entry.getValue(), 3);
                }
                AABB cleanupArea = new AABB(MIN_X - 2, ORE_Y - 2, MIN_Z - 2, MAX_X + 3, ORE_Y + 4, MAX_Z + 3);
                for (ItemEntity entity : level.getEntitiesOfClass(ItemEntity.class, cleanupArea)) entity.discard();
                for (ExperienceOrb orb : level.getEntitiesOfClass(ExperienceOrb.class, cleanupArea)) orb.discard();
                fixtureWritten = false;
                clearTestProduction();
            }
        } catch (Throwable failure) {
            System.err.println("GV2_MECHANICS_FIXTURE_CLEANUP_FAILED " + failure);
        } finally {
            if (!wasForced && level.getForceLoadedChunks().contains(chunkKey))
                level.setChunkForced(CHUNK_X, CHUNK_Z, false);
            System.out.println("GV2_MECHANICS_FIXTURE_CLEANED");
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void clearTestProduction() {
        var chunk = level.getChunkSource().getChunkNow(CHUNK_X, CHUNK_Z);
        if (chunk == null) return;
        var target = (net.fabricmc.fabric.impl.attachment.AttachmentTargetImpl) chunk;
        var attachments = target.fabric_getAttachments();
        if (attachments == null) return;
        var type = attachments.keySet().stream().filter(t -> t.identifier().equals(
                Govnoshevanie2.id("living_drill_production"))).findFirst().orElse(null);
        if (type == null) return;
        com.mojang.serialization.Codec codec = type.persistenceCodec();
        var encoded = (com.google.gson.JsonElement)codec.encodeStart(com.mojang.serialization.JsonOps.INSTANCE,
                attachments.get(type)).getOrThrow();
        long testPatch = new BlockPos(MIN_X, ORE_Y, MIN_Z).asLong();
        var kept = new com.google.gson.JsonArray();
        for (var entry : encoded.getAsJsonArray()) {
            if (entry.getAsJsonObject().get("patch").getAsLong() != testPatch) kept.add(entry);
        }
        if (kept.isEmpty()) target.removeAttached(type);
        else target.setAttached((net.fabricmc.fabric.api.attachment.v1.AttachmentType)type,
                codec.parse(com.mojang.serialization.JsonOps.INSTANCE, kept).getOrThrow());
        chunk.markUnsaved();
    }
}
