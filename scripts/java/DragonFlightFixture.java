package dev.govnoshevanie2;

import eu.pb4.polymer.resourcepack.api.PolymerResourcePackUtils;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

/** Reversible server fixture for a native-client dragon-flight test. */
public final class DragonFlightFixture implements ModInitializer {
    private static final Path WORK = Path.of(System.getProperty("gv2.beamWork"));
    private static final BlockPos PLAYER_START = new BlockPos(0, 201, -8);
    private static final int FLOOR_Y = 200;
    private final long started = System.currentTimeMillis();
    private final LinkedHashMap<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final List<net.minecraft.world.level.ChunkPos> forced = new ArrayList<>();
    private ServerPlayer viewer;
    private ServerLevel level, originalLevel;
    private Vec3 originalPosition, originalVelocity;
    private float originalYaw, originalPitch, originalHealth, originalSaturation;
    private int originalFood;
    private GameType originalGameType;
    private ItemStack originalChest = ItemStack.EMPTY;
    private int ticks;
    private boolean prepared, activated, cleaned, chestRemoved;
    private boolean previousFallImmunity;

    @Override public void onInitialize() {
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, player, alive) -> {
            if (viewer == oldPlayer) {
                viewer = player;
                if (!prepared) {
                    originalLevel = player.level(); originalPosition = player.position();
                    originalHealth = player.getHealth(); originalVelocity = player.getDeltaMovement();
                }
            }
        });
        PolymerResourcePackUtils.addModAssets("gv2_dragon_flight_probe");
        try { Files.createDirectories(WORK); }
        catch (Exception failure) { throw new RuntimeException("could not create dragon-flight work directory", failure); }
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (!handler.player.getGameProfile().name().equals("GV2BloomTest")) return;
            viewer = handler.player;
            originalLevel = (ServerLevel)viewer.level();
            originalPosition = viewer.position();
            originalVelocity = viewer.getDeltaMovement();
            originalYaw = viewer.getYRot();
            originalPitch = viewer.getXRot();
            originalHealth = viewer.getHealth();
            originalFood = viewer.getFoodData().getFoodLevel();
            originalSaturation = viewer.getFoodData().getSaturationLevel();
            originalGameType = viewer.gameMode.getGameModeForPlayer();
            originalChest = viewer.getItemBySlot(EquipmentSlot.CHEST).copy();
            ticks = 0;
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            if (viewer == handler.player) server.execute(() -> {
                cleanup(true);
                viewer = null;
                server.halt(false);
            });
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> cleanup(true));
        ServerTickEvents.END_SERVER_TICK.register(server -> tick(server));
    }

    private void tick(MinecraftServer server) {
        try {
            if (fresh("dragon-flight-stop.flag")) {
                cleanup(true);
                server.halt(false);
                return;
            }
            if (cleaned) return;
            if (fresh("dragon-flight-client-done")) {
                cleanup(true);
                if (viewer == null || viewer.isRemoved()) server.halt(false);
                return;
            }
            if (cleaned && (viewer == null || viewer.isRemoved())) {
                server.halt(false);
                return;
            }
            if (++ticks > 1_800) {
                Files.writeString(WORK.resolve("dragon-flight-server-result.json"), "{\"status\":\"TIMEOUT\"}");
                cleanup(true);
                server.halt(false);
                return;
            }
            if (viewer == null || viewer.isRemoved()) return;
            if (!prepared && ticks >= 120 && fresh("dragon-flight-client-ready")) prepare(server);
            if (!prepared) return;
            if (!activated && fresh("dragon-flight-floor-seen")) activate();
            if (!activated) return;
            boolean immune = DragonChestplate.immuneToFall(viewer);
            if (immune != previousFallImmunity) {
                System.out.println("GV2_FLIGHT_IMMUNITY immune=" + immune + " y=" + viewer.getY()
                        + " ground=" + viewer.onGround() + " fall=" + viewer.fallDistance
                        + " health=" + viewer.getHealth());
                previousFallImmunity = immune;
            }
            if (!chestRemoved && fresh("dragon-flight-remove-chest")) {
                viewer.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
                viewer.inventoryMenu.broadcastFullState();
                chestRemoved = true;
                Files.writeString(WORK.resolve("dragon-flight-chest-removed"), "ready");
            }
        } catch (Exception failure) {
            try { Files.writeString(WORK.resolve("dragon-flight-server-error.txt"), failure.toString()); }
            catch (Exception ignored) { }
            cleanup(true);
            server.halt(false);
        }
    }

    private void prepare(MinecraftServer server) throws Exception {
        level = server.overworld();
        for (int cx = -1; cx <= 0; cx++) for (int cz = -1; cz <= 0; cz++) {
            if (level.setChunkForced(cx, cz, true)) forced.add(new net.minecraft.world.level.ChunkPos(cx, cz));
            level.getChunk(cx, cz);
        }
        for (int x = -6; x <= 6; x++) for (int z = -16; z <= 0; z++)
            put(new BlockPos(x, FLOOR_Y, z), Blocks.STONE.defaultBlockState());

        viewer.setGameMode(GameType.CREATIVE);
        viewer.setHealth(viewer.getMaxHealth());
        viewer.getFoodData().setFoodLevel(20);
        viewer.getFoodData().setSaturation(5.0F);
        viewer.setDeltaMovement(Vec3.ZERO);
        viewer.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Content.DRAGON_CHESTPLATE));
        viewer.inventoryMenu.broadcastFullState();
        viewer.teleportTo(level, PLAYER_START.getX() + .5, PLAYER_START.getY(), PLAYER_START.getZ() + .5,
                Set.of(), 0.0F, -40.0F, true);
        prepared = true;
        Files.writeString(WORK.resolve("dragon-flight-world-ready"), "position=" + viewer.position()
                + "\nhealth=" + viewer.getHealth() + "\ngameMode=" + viewer.gameMode.getGameModeForPlayer());
    }

    private void activate() throws Exception {
        viewer.setGameMode(GameType.SURVIVAL);
        viewer.setHealth(viewer.getMaxHealth());
        viewer.getFoodData().setFoodLevel(20);
        viewer.getFoodData().setSaturation(5.0F);
        viewer.setDeltaMovement(Vec3.ZERO);
        viewer.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Content.DRAGON_CHESTPLATE));
        viewer.inventoryMenu.broadcastFullState();
        activated = true;
        Files.writeString(WORK.resolve("dragon-flight-ready"), "position=" + viewer.position()
                + "\nhealth=" + viewer.getHealth() + "\ngameMode=" + viewer.gameMode.getGameModeForPlayer());
    }

    private void put(BlockPos pos, BlockState state) {
        originals.putIfAbsent(pos.immutable(), level.getBlockState(pos));
        level.setBlock(pos, state, Block.UPDATE_ALL);
    }

    private boolean fresh(String name) {
        Path path = WORK.resolve(name);
        try { return Files.getLastModifiedTime(path).toMillis() >= started; }
        catch (Exception missing) { return false; }
    }

    private void cleanup(boolean restorePlayer) {
        if (cleaned) return;
        cleaned = true;
        if (level != null) {
            for (var entry : originals.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), Block.UPDATE_ALL);
            originals.clear();
            for (var chunk : forced) level.setChunkForced(chunk.x(), chunk.z(), false);
            forced.clear();
        }
        if (restorePlayer && viewer != null && !viewer.isRemoved() && originalLevel != null) {
            viewer.setItemSlot(EquipmentSlot.CHEST, originalChest.copy());
            viewer.setGameMode(originalGameType);
            viewer.setHealth(Math.min(originalHealth, viewer.getMaxHealth()));
            viewer.getFoodData().setFoodLevel(originalFood);
            viewer.getFoodData().setSaturation(originalSaturation);
            viewer.teleportTo(originalLevel, originalPosition.x, originalPosition.y, originalPosition.z,
                    Set.of(), originalYaw, originalPitch, true);
            viewer.setDeltaMovement(originalVelocity);
            viewer.inventoryMenu.broadcastFullState();
        }
        try { Files.writeString(WORK.resolve("dragon-flight-server-cleaned"), "cleaned"); }
        catch (Exception ignored) { }
        level = null;
    }
}
