package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Leaves a stale private proxy marker in an otherwise empty sky for camera-motion captures. */
public final class PhantomCameraMotionFixture implements ModInitializer {
    private static final String PLAYER_NAME = "GV2BloomCheck";
    private static final Path WORK = Path.of(System.getProperty("gv2.phantomCameraMotionWork"));
    private static final boolean NIGHT = Boolean.getBoolean("gv2.phantomCameraMotionNight");
    private static final boolean NO_PROXY = Boolean.getBoolean("gv2.phantomCameraMotionNoProxy");
    private static final boolean HIDDEN_BODY = Boolean.getBoolean("gv2.phantomCameraMotionHiddenBody");
    private static final boolean SKY_BLOCK = Boolean.getBoolean("gv2.phantomCameraMotionSkyBlock");
    private static final int BODY_KIND = Integer.getInteger("gv2.phantomCameraMotionBodyKind", 0);
    private static final long TEST_TIME = Long.getLong("gv2.phantomCameraMotionTime", NIGHT ? 18_000L : 6_000L);

    private MinecraftServer server;
    private ServerLevel world;
    private ServerPlayer player;
    private net.minecraft.core.Holder<WorldClock> clock;
    private PhantomOutlineMask mask;
    private Vec3 oldPosition;
    private ServerLevel oldLevel;
    private GameType oldGameMode;
    private float oldYaw, oldPitch;
    private long oldTime;
    private boolean oldInvulnerable, oldNoGravity, oldFlying, oldMayFly;
    private int oldClearWeatherTime, oldRainTime, oldThunderTime;
    private boolean oldRaining, oldThundering;
    private MobEffectInstance oldNightVision;
    private ItemStack oldMainHand = ItemStack.EMPTY, oldOffHand = ItemStack.EMPTY;
    private net.minecraft.core.BlockPos proxy;
    private net.minecraft.core.BlockPos skyBlockPos;
    private BlockState oldSkyBlockState;
    private boolean skyBlockPlaced;
    private boolean saved, prepared, setup, cleaned, cleanupSucceeded, done;
    private int age;

    @Override public void onInitialize() {
        eu.pb4.polymer.resourcepack.api.PolymerResourcePackUtils.addModAssets("phantom_camera_motion_fixture");
        ServerLifecycleEvents.SERVER_STARTED.register(started -> {
            server = started;
            world = server.overworld();
            clock = world.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK).getOrThrow(WorldClocks.OVERWORLD);
            try {
                Files.createDirectories(WORK);
                for (String file : new String[]{"ready.txt", "result.json", "server-result.json"})
                    Files.deleteIfExists(WORK.resolve(file));
            } catch (Exception failure) { fail(failure); }
        });
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
            if (stopping == server) {
                if (!done) fail(new IllegalStateException("server stopped before camera-motion capture completed"));
                cleanup();
            }
        });
    }

    private void tick(MinecraftServer tickingServer) {
        if (done || tickingServer != server) return;
        if (++age > 1800) { fail(new IllegalStateException("camera-motion fixture timed out")); return; }
        try {
            if (player == null) player = server.getPlayerList().getPlayerByName(PLAYER_NAME);
            if (player == null || !player.connection.hasClientLoaded()) return;
            if (!prepared) prepare();
            if (!setup && !finishSetup()) return;
            if (mask != null) mask.tick();
            // PhantomMining's END_SERVER_TICK callback runs before this fixture
            // callback; force a body marker last, without cracks.
            if (BODY_KIND != 0) PhantomSkyPresentation.update(player,
                    HIDDEN_BODY && BODY_KIND == 1, HIDDEN_BODY && BODY_KIND == 2,
                    HIDDEN_BODY ? 0 : BODY_KIND, -1);
            if (Files.exists(WORK.resolve("result.json"))) {
                var client = com.google.gson.JsonParser.parseString(Files.readString(WORK.resolve("result.json"))).getAsJsonObject();
                if (client.has("error") && !client.get("error").isJsonNull())
                    throw new AssertionError("private camera-motion client failed: " + client.get("error"));
                done = true;
                cleanup();
                writeServerResult(Map.of("passed", cleanupSucceeded, "world_and_player_restored", cleanupSucceeded,
                        "test_time", TEST_TIME, "body_kind", BODY_KIND, "body_hidden", HIDDEN_BODY,
                        "sky_block_present", SKY_BLOCK, "sky_block_restored", !skyBlockPlaced,
                        "proxy_outline_present", !NO_PROXY, "proxy_cell_verified_air", !NO_PROXY));
            }
        } catch (Throwable failure) { fail(failure); }
    }

    private void prepare() throws Exception {
        oldPosition = player.position();
        oldLevel = (ServerLevel) player.level();
        oldYaw = player.getYRot(); oldPitch = player.getXRot();
        oldGameMode = player.gameMode.getGameModeForPlayer();
        oldInvulnerable = player.isPermanentlyInvulnerable(); oldNoGravity = player.isNoGravity();
        oldFlying = player.getAbilities().flying; oldMayFly = player.getAbilities().mayfly;
        oldMainHand = player.getMainHandItem().copy(); oldOffHand = player.getOffhandItem().copy();
        var weather = world.getWeatherData();
        oldClearWeatherTime = weather.getClearWeatherTime(); oldRainTime = weather.getRainTime();
        oldThunderTime = weather.getThunderTime(); oldRaining = weather.isRaining(); oldThundering = weather.isThundering();
        oldNightVision = player.getEffect(MobEffects.NIGHT_VISION);
        if (oldNightVision != null) oldNightVision = new MobEffectInstance(oldNightVision);
        oldTime = world.getDefaultClockTime();
        saved = true;

        weather.setClearWeatherTime(1_000_000); weather.setRainTime(0); weather.setRaining(false);
        weather.setThunderTime(0); weather.setThundering(false);
        player.removeEffect(MobEffects.NIGHT_VISION);
        long testDay = (Math.floorDiv(oldTime, 192_000L) + 2) * 192_000L + 6 * 24_000L;
        setClock(testDay + TEST_TIME);

        player.stopUsingItem();
        player.setGameMode(GameType.CREATIVE);
        player.setPermanentlyInvulnerable(true);
        player.teleportTo(world, 8.5, 280.0, 8.5, Set.of(), 0.0F, -90.0F, false);
        player.setDeltaMovement(Vec3.ZERO);
        player.setNoGravity(true);
        player.getAbilities().flying = true;
        player.getAbilities().mayfly = true;
        player.onUpdateAbilities();
        player.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        player.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);

        // The text proxy projects a cube four blocks above the player. There is no
        // block at this position, so the native crosshair has no selection outline.
        proxy = player.blockPosition().above(4);
        if (SKY_BLOCK) {
            var direction = PhantomMining.celestialDirection(player, BODY_KIND == 2);
            skyBlockPos = net.minecraft.core.BlockPos.containing(player.getEyePosition().add(direction.scale(4.0)));
        }
        prepared = true;
    }

    private boolean finishSetup() throws Exception {
        var blockChunk = SKY_BLOCK
                ? world.getChunkSource().getChunkNow(skyBlockPos.getX() >> 4, skyBlockPos.getZ() >> 4) : null;
        if (SKY_BLOCK && blockChunk == null) return false;
        if (!NO_PROXY) {
            var proxyChunk = world.getChunkSource().getChunkNow(proxy.getX() >> 4, proxy.getZ() >> 4);
            if (proxyChunk == null) return false; // Teleport has not delivered the destination chunk yet.
            if (!proxyChunk.getBlockState(proxy).isAir() || world.getBlockEntity(proxy) != null)
                throw new IllegalStateException("camera-motion proxy must stay collision-free: " + proxy);
        }
        if (!NO_PROXY) mask = new PhantomOutlineMask(player, proxy);
        if (SKY_BLOCK && !skyBlockPlaced) {
            if (!blockChunk.getBlockState(skyBlockPos).isAir() || world.getBlockEntity(skyBlockPos) != null)
                throw new IllegalStateException("camera-motion sky-block position must be air: " + skyBlockPos);
            oldSkyBlockState = blockChunk.getBlockState(skyBlockPos);
            BlockState skyState = (BODY_KIND == 1 ? Content.DAY_SKY_BLOCK : Content.NIGHT_SKY_BLOCK).defaultBlockState();
            if (!world.setBlock(skyBlockPos, skyState, Block.UPDATE_CLIENTS))
                throw new IllegalStateException("failed to place camera-motion sky block at " + skyBlockPos);
            skyBlockPlaced = true;
        }
        setup = true;
        writeReady();
        return true;
    }

    private void writeReady() throws Exception {
        if (BODY_KIND == 0) {
            Files.writeString(WORK.resolve("ready.txt"), "ready");
            return;
        }
        var direction = PhantomMining.celestialDirection(player, BODY_KIND == 2);
        float yaw = (float) Math.toDegrees(Math.atan2(-direction.x, direction.z));
        float pitch = (float) Math.toDegrees(Math.asin(Math.clamp(-direction.y, -1.0, 1.0)));
        Files.writeString(WORK.resolve("ready.txt"), yaw + "," + pitch);
    }

    private void setClock(long value) {
        world.clockManager().setTotalTicks(clock, value);
        if (player != null) player.connection.send(world.clockManager().createFullSyncPacket());
    }

    private void cleanup() {
        if (cleaned || world == null) return;
        cleaned = true;
        boolean restored = true;
        try {
            if (mask != null) { mask.close(); mask = null; }
            if (skyBlockPlaced && skyBlockPos != null && oldSkyBlockState != null) {
                if (!world.setBlock(skyBlockPos, oldSkyBlockState, Block.UPDATE_ALL)
                        || !world.getBlockState(skyBlockPos).equals(oldSkyBlockState))
                    throw new IllegalStateException("failed to restore camera-motion sky block at " + skyBlockPos);
                skyBlockPlaced = false;
            }
            if (saved && player != null && !player.isRemoved()) {
                player.stopUsingItem();
                player.setPermanentlyInvulnerable(oldInvulnerable);
                player.setNoGravity(oldNoGravity);
                if (oldGameMode != null) player.setGameMode(oldGameMode);
                player.teleportTo(oldLevel, oldPosition.x, oldPosition.y, oldPosition.z,
                        Set.of(), oldYaw, oldPitch, false);
                player.setDeltaMovement(Vec3.ZERO);
                player.setItemSlot(EquipmentSlot.MAINHAND, oldMainHand);
                player.setItemSlot(EquipmentSlot.OFFHAND, oldOffHand);
                player.getAbilities().mayfly = oldMayFly;
                player.getAbilities().flying = oldFlying;
                player.onUpdateAbilities();
                player.removeEffect(MobEffects.NIGHT_VISION);
                if (oldNightVision != null) player.addEffect(new MobEffectInstance(oldNightVision));
            }
            if (saved) {
                setClock(oldTime);
                var weather = world.getWeatherData();
                weather.setClearWeatherTime(oldClearWeatherTime); weather.setRainTime(oldRainTime);
                weather.setRaining(oldRaining); weather.setThunderTime(oldThunderTime); weather.setThundering(oldThundering);
                if (player == null || player.isRemoved()) restored = false;
            }
        } catch (Throwable failure) {
            restored = false;
            System.err.println("GV2_PHANTOM_CAMERA_MOTION cleanup_failed=" + failure);
        }
        cleanupSucceeded = restored;
    }

    private void fail(Throwable failure) {
        if (done) return;
        done = true;
        System.err.println("GV2_PHANTOM_CAMERA_MOTION failed=" + failure);
        cleanup();
        try {
            writeServerResult(Map.of("passed", false, "error", failure.toString(),
                    "world_and_player_restored", cleanupSucceeded));
        } catch (Exception writeFailure) { failure.addSuppressed(writeFailure); }
    }

    private static void writeServerResult(Map<String, Object> result) throws Exception {
        Files.writeString(WORK.resolve("server-result.json"),
                new GsonBuilder().setPrettyPrinting().create().toJson(new LinkedHashMap<>(result)));
    }
}
