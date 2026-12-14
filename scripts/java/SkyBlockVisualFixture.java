package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Reversible world/player fixture for real-client sky-block rendering checks. */
public final class SkyBlockVisualFixture implements ModInitializer {
    private static final String PLAYER_NAME = "GV2SkyBlocks";
    private static final Path WORK = Path.of(System.getProperty("gv2.skyBlockWork"));
    private static final BlockPos PLAYER_FLOOR = new BlockPos(8, 278, 8);
    private static final boolean SHIELD_TEST = Boolean.getBoolean("gv2.skyBlockShield");
    private static final boolean MAP_TEST = Boolean.getBoolean("gv2.skyBlockMap");
    private static final boolean ANGULAR_TEST = SHIELD_TEST || MAP_TEST;
    private static final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private static final List<Long> newlyForced = new ArrayList<>();
    private final List<BlockPos> angularPanels = new ArrayList<>();
    private MinecraftServer server;
    private ServerLevel world;
    private ServerPlayer player;
    private long oldTime, baseTime;
    private Vec3 oldPosition;
    private ServerLevel oldLevel;
    private float oldYaw, oldPitch;
    private GameType oldGameMode;
    private boolean oldInvulnerable, oldNoGravity, changed, cleaned, cleanupOk, done;
    private ItemStack oldMainHand = ItemStack.EMPTY, oldOffHand = ItemStack.EMPTY;
    private int age, stage;
    private final Map<String, Object> skyValidation = new LinkedHashMap<>();

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(this::started);
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
            if (stopping == server) {
                if (!done) fail("server stopped before fixture completion");
                cleanup();
            }
        });
    }

    private void started(MinecraftServer started) {
        server = started;
        world = server.overworld();
        oldTime = world.getDefaultClockTime();
        baseTime = (Math.floorDiv(oldTime, 192_000L) + 2) * 192_000L;
        try {
            Files.createDirectories(WORK);
            for (String file : List.of("phase.json", "command.txt", "result.json", "server-result.json", "client-result.json"))
                Files.deleteIfExists(WORK.resolve(file));
            phase("waiting");
            long key = new ChunkPos(0, 0).pack();
            if (!world.getForceLoadedChunks().contains(key)) {
                newlyForced.add(key);
                world.setChunkForced(0, 0, true);
            }
            world.getChunk(0, 0);
            System.out.println("GV2_SKY_BLOCK waiting_for=" + PLAYER_NAME);
        } catch (Throwable error) { fail(error.toString()); }
    }

    private void tick(MinecraftServer ticking) {
        if (done || ticking != server) return;
        try {
            if (ANGULAR_TEST && player != null && stage >= 1 && stage <= 6) {
                player.setNoGravity(true);
                player.setDeltaMovement(Vec3.ZERO);
            }
            if (++age > 4800) throw new IllegalStateException("fixture timeout stage=" + stage);
            if (stage == 0) {
                if (player == null) player = server.getPlayerList().getPlayerByName(PLAYER_NAME);
                if (player == null || !player.connection.hasClientLoaded()) return;
                savePlayer();
                installScene();
                player.teleportTo(world, 8.5, 280, 8.5, Set.of(), 0, 0, false);
                player.setDeltaMovement(Vec3.ZERO);
                player.setNoGravity(true);
                setTime(baseTime + 6_000);
                validateSkyPacketClockPair(baseTime + 6_000);
                phase("day_pair");
                stage = 1;
                return;
            }
            if (stage == 1 && command("day_done")) {
                setTime(baseTime + 18_000);
                phase("night_pair");
                stage = 2;
                return;
            }
            if (stage == 2 && command("night_done")) {
                if (ANGULAR_TEST) {
                    clearSkyPanels();
                    installAngularPanels();
                    phase("night_angles");
                    stage = 6;
                    return;
                }
                // Stable native reference frame at the same camera pose with the opposite clock.
                world.setBlock(new BlockPos(6, 283, 13), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                world.setBlock(new BlockPos(8, 283, 13), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                world.setBlock(new BlockPos(6, 279, 13), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                world.setBlock(new BlockPos(8, 279, 13), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                setTime(baseTime + 6_000);
                phase("reference_day");
                stage = 3;
                return;
            }
            if (stage == 3 && command("reference_day_done")) {
                setTime(baseTime + 18_000);
                phase("reference_night");
                stage = 4;
                return;
            }
            if (stage == 4 && command("reference_night_done")) {
                world.setBlock(new BlockPos(12, 283, 13), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                world.setBlock(new BlockPos(12, 279, 13), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                phase("reference_end");
                stage = 5;
                return;
            }
            if (stage == 6 && command("night_angles_done")) {
                for (BlockPos pos : angularPanels) world.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                angularPanels.clear();
                setTime(baseTime + 6_000);
                phase("reference_day");
                stage = 3;
                return;
            }
            if (stage == 5 && command("finish")) {
                var client = com.google.gson.JsonParser.parseString(Files.readString(WORK.resolve("result.json"))).getAsJsonObject();
                if (!client.get("passed").getAsBoolean()) throw new AssertionError("client result failed: " + client);
                done = true;
                cleanup();
                boolean chunksRestored = newlyForced.stream().noneMatch(world.getForceLoadedChunks()::contains);
                Files.writeString(WORK.resolve("server-result.json"), new GsonBuilder().setPrettyPrinting().create().toJson(
                        Map.of("passed", cleanupOk && chunksRestored, "world_and_player_restored", cleanupOk,
                                "forced_chunks_restored", chunksRestored, "native_clock_pair_packet_verified", true,
                                "shield_angle_test", SHIELD_TEST,
                                "map_angle_test", MAP_TEST,
                                "paired_fields", "sky/fog/sunrise RGB, sun/moon/star angles, star brightness, fog distance, moon phase",
                                "packet_did_not_mutate_clock", true, "native_packet_values", skyValidation,
                                "client", client)));
            }
        } catch (Throwable error) { fail(error.toString()); }
    }

    private void savePlayer() {
        oldPosition = player.position(); oldLevel = (ServerLevel) player.level();
        oldYaw = player.getYRot(); oldPitch = player.getXRot(); oldGameMode = player.gameMode.getGameModeForPlayer();
        oldInvulnerable = player.isPermanentlyInvulnerable(); oldNoGravity = player.isNoGravity();
        player.setPermanentlyInvulnerable(true);
        if (ANGULAR_TEST) {
            oldMainHand = player.getMainHandItem().copy();
            oldOffHand = player.getOffhandItem().copy();
            player.setItemSlot(EquipmentSlot.MAINHAND,
                    MAP_TEST ? net.minecraft.world.item.MapItem.create(world, 8, 8, (byte) 0, false, false)
                            : new ItemStack(Items.DIRT));
            player.setItemSlot(EquipmentSlot.OFFHAND, SHIELD_TEST ? new ItemStack(Items.SHIELD) : ItemStack.EMPTY);
            player.setGameMode(GameType.SURVIVAL);
            if (SHIELD_TEST) player.startUsingItem(InteractionHand.OFF_HAND);
        } else {
            player.setGameMode(GameType.SPECTATOR);
        }
    }

    private void clearSkyPanels() {
        for (BlockPos pos : List.of(new BlockPos(6,283,13), new BlockPos(8,283,13), new BlockPos(12,283,13),
                new BlockPos(6,279,13), new BlockPos(8,279,13), new BlockPos(12,279,13)))
            world.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    private void installAngularPanels() {
        double eyeY = player.getEyeY();
        float[] pitches = {-60, 0, 60};
        for (float pitch : pitches) for (int step = 0; step < 8; step++) {
            float yaw = step * 45.0f;
            double horizontal = 4.0 * Math.cos(Math.toRadians(pitch));
            double x = 8.5 - Math.sin(Math.toRadians(yaw)) * horizontal;
            double y = eyeY - Math.sin(Math.toRadians(pitch)) * 4.0;
            double z = 8.5 + Math.cos(Math.toRadians(yaw)) * horizontal;
            BlockPos pos = new BlockPos((int)Math.floor(x), (int)Math.floor(y - 0.5), (int)Math.floor(z));
            if (angularPanels.contains(pos)) continue;
            if (world.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null)
                throw new IllegalStateException("angular fixture chunk unloaded at " + pos);
            if (!world.getBlockState(pos).isAir() || world.getBlockEntity(pos) != null)
                throw new IllegalStateException("angular fixture position occupied: " + pos);
            originals.putIfAbsent(pos.immutable(), world.getBlockState(pos));
            angularPanels.add(pos.immutable());
            world.setBlock(pos, Content.NIGHT_SKY_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    private void installScene() {
        // Front-facing sky panels are at eye level; paired lower panels sit below the horizon.
        // Ordinary terrain behind/below the panels makes horizon seams and occlusion visible.
        Map<BlockPos, BlockState> scene = new LinkedHashMap<>();
        scene.put(PLAYER_FLOOR, Blocks.STONE.defaultBlockState());
        for (int x = 4; x <= 12; x++) {
            scene.put(new BlockPos(x, 277, 11), Blocks.STONE.defaultBlockState());
            scene.put(new BlockPos(x, 278, 11), Blocks.DIRT.defaultBlockState());
            scene.put(new BlockPos(x, 277, 15), Blocks.STONE.defaultBlockState());
            scene.put(new BlockPos(x, 278, 15), Blocks.DIRT.defaultBlockState());
        }
        scene.put(new BlockPos(6, 283, 13), Content.DAY_SKY_BLOCK.defaultBlockState());
        scene.put(new BlockPos(8, 283, 13), Content.NIGHT_SKY_BLOCK.defaultBlockState());
        scene.put(new BlockPos(12, 283, 13), Content.END_SKY_BLOCK.defaultBlockState());
        scene.put(new BlockPos(10, 283, 13), net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(
                net.minecraft.resources.Identifier.withDefaultNamespace("red_concrete")).defaultBlockState());
        scene.put(new BlockPos(6, 279, 13), Content.DAY_SKY_BLOCK.defaultBlockState());
        scene.put(new BlockPos(8, 279, 13), Content.NIGHT_SKY_BLOCK.defaultBlockState());
        scene.put(new BlockPos(12, 279, 13), Content.END_SKY_BLOCK.defaultBlockState());
        scene.put(new BlockPos(10, 279, 13), net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(
                net.minecraft.resources.Identifier.withDefaultNamespace("blue_concrete")).defaultBlockState());
        for (var entry : scene.entrySet()) {
            BlockPos pos = entry.getKey();
            if (world.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null)
                throw new IllegalStateException("fixture chunk unloaded at " + pos);
            if (!world.getBlockState(pos).isAir() || world.getBlockEntity(pos) != null)
                throw new IllegalStateException("fixture position occupied: " + pos);
            originals.put(pos.immutable(), world.getBlockState(pos));
        }
        changed = true;
        scene.forEach((pos, state) -> world.setBlock(pos, state, Block.UPDATE_CLIENTS));
    }

    private void setTime(long value) {
        world.clockManager().setTotalTicks(world.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK)
                .getOrThrow(WorldClocks.OVERWORLD), value);
        player.connection.send(world.clockManager().createFullSyncPacket());
    }
    private void validateSkyPacketClockPair(long currentTime) {
        int[] current = PhantomSkyEnvironment.packet(player);
        setTime(currentTime + 12_000);
        int[] nativeShifted = PhantomSkyEnvironment.packet(player);
        for (int i = 0; i < 20; i++)
            if (current[20 + i] != nativeShifted[i])
                throw new AssertionError("opposite clock row differs from native +12000 attributes at byte " + i
                        + ": packet=" + current[20 + i] + " native=" + nativeShifted[i]);
        setTime(currentTime);
        int[] restored = PhantomSkyEnvironment.packet(player);
        if (world.getDefaultClockTime() != currentTime)
            throw new AssertionError("packet sampling mutated default world clock");
        for (int i = 0; i < 48; i++)
            if (current[i] != restored[i]) throw new AssertionError("packet changed after clock restoration at byte " + i);
        int expectedView = Math.clamp(Math.min(player.clientInformation().viewDistance(),
                server.getPlayerList().getViewDistance()), 2, 255);
        if (current[41] != expectedView) throw new AssertionError("packet view distance " + current[41]
                + " differs from min(client, server) " + expectedView);
        skyValidation.put("clock", currentTime);
        skyValidation.put("opposite_clock", currentTime + 12_000);
        skyValidation.put("packet_current", current);
        skyValidation.put("packet_opposite", java.util.Arrays.copyOfRange(current, 20, 40));
        skyValidation.put("native_current_at_plus_12000", java.util.Arrays.copyOfRange(nativeShifted, 0, 20));
        skyValidation.put("current_sky_rgb", java.util.Arrays.copyOfRange(current, 0, 3));
        skyValidation.put("opposite_sky_rgb", java.util.Arrays.copyOfRange(current, 20, 23));
        skyValidation.put("current_star_angle_u16", (current[14] << 8) | current[15]);
        skyValidation.put("opposite_star_angle_u16", (current[34] << 8) | current[35]);
        skyValidation.put("current_star_brightness", current[16]);
        skyValidation.put("opposite_star_brightness", current[36]);
        skyValidation.put("current_moon_phase", current[19]);
        skyValidation.put("opposite_moon_phase", current[39]);
        skyValidation.put("client_server_view_distance", expectedView);
        skyValidation.put("packet_clock_unchanged", world.getDefaultClockTime() == currentTime);
        System.out.println("GV2_SKY_BLOCK native_pair_verified rgb=0..5 stars_angle=14..15 brightness=16");
    }
    private boolean command(String expected) throws Exception {
        Path path = WORK.resolve("command.txt");
        if (!Files.exists(path)) return false;
        String value = Files.readString(path).trim();
        if (value.equals("fail")) throw new IllegalStateException("client probe failed");
        if (!value.equals(expected)) return false;
        Files.deleteIfExists(path); return true;
    }
    private void phase(String value) throws Exception {
        Path temp = WORK.resolve("phase.json.tmp");
        Files.writeString(temp, new GsonBuilder().create().toJson(Map.of("phase", value)));
        Files.move(temp, WORK.resolve("phase.json"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }
    private void fail(String error) {
        if (done) return;
        done = true;
        try { phase("failed"); Files.writeString(WORK.resolve("server-result.json"),
                new GsonBuilder().create().toJson(Map.of("passed", false, "error", error, "stage", stage))); }
        catch (Exception ignored) {}
        cleanup();
    }
    private void cleanup() {
        if (cleaned || world == null) return;
        cleaned = true;
        try {
            if (player != null && oldPosition != null) {
                player.stopUsingItem();
                if (ANGULAR_TEST) {
                    player.setItemSlot(EquipmentSlot.MAINHAND, oldMainHand);
                    player.setItemSlot(EquipmentSlot.OFFHAND, oldOffHand);
                }
                player.setNoGravity(oldNoGravity); player.setPermanentlyInvulnerable(oldInvulnerable);
                if (oldGameMode != null) player.setGameMode(oldGameMode);
                player.teleportTo(oldLevel, oldPosition.x, oldPosition.y, oldPosition.z, Set.of(), oldYaw, oldPitch, false);
            }
            if (changed) for (var entry : originals.entrySet()) world.setBlock(entry.getKey(), entry.getValue(), Block.UPDATE_ALL);
            setTime(oldTime);
            cleanupOk = true;
        } catch (Throwable error) { System.err.println("GV2_SKY_BLOCK cleanup_failed=" + error); }
        finally {
            for (long key : newlyForced) world.setChunkForced(ChunkPos.getX(key), ChunkPos.getZ(key), false);
            System.out.println("GV2_SKY_BLOCK cleaned");
        }
    }
}
