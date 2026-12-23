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
import net.minecraft.world.attribute.EnvironmentAttributes;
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
    private static final boolean CLOUDS_TEST = Boolean.getBoolean("gv2.skyBlockClouds");
    private static final boolean RAIN_TEST = Boolean.getBoolean("gv2.skyBlockRain");
    private static final boolean CELESTIAL_TEST = Boolean.getBoolean("gv2.skyBlockCelestial");
    private static final String NEXUS_SKYBOX = System.getProperty("gv2.nexusSkybox", "");
    private static final long CLOUD_TEST_GAME_TIME = 706_515L;
    private static final int SCENE_Y_OFFSET = Integer.getInteger("gv2.skyBlockSceneYOffset", CLOUDS_TEST ? -100 : 0);
    // At the frozen cloud phase, x=4 and x=6 both cross native cloud faces;
    // x=8 additionally crosses their silhouette. The old x=10 ray hit clear sky.
    private static final int CURRENT_SKY_X = CLOUDS_TEST ? 4 : 10;
    private static int sceneY(int y) { return y + SCENE_Y_OFFSET; }
    private static final BlockPos PLAYER_FLOOR = new BlockPos(8, sceneY(278), 8);
    private static final boolean SHIELD_TEST = Boolean.getBoolean("gv2.skyBlockShield");
    private static final boolean MAP_TEST = Boolean.getBoolean("gv2.skyBlockMap");
    private static final boolean ANGULAR_TEST = SHIELD_TEST || MAP_TEST;
    private static final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final Map<BlockPos, BlockState> netherOriginals = new LinkedHashMap<>();
    private record ForcedChunk(ServerLevel level, long key) {}
    private static final List<ForcedChunk> newlyForced = new ArrayList<>();
    private final List<BlockPos> angularPanels = new ArrayList<>();
    private MinecraftServer server;
    private ServerLevel world;
    private ServerLevel nether;
    private ServerPlayer player;
    private long oldTime, baseTime;
    private long cloudOriginalGameTime = Long.MIN_VALUE;
    private long cloudFreezeGameTime = Long.MIN_VALUE;
    private int cloudWarmupTicks;
    private boolean oldServerTicksFrozen;
    private Vec3 oldPosition;
    private ServerLevel oldLevel;
    private float oldYaw, oldPitch;
    private GameType oldGameMode;
    private boolean oldInvulnerable, oldNoGravity, changed, cleaned, cleanupOk, done;
    private ItemStack oldMainHand = ItemStack.EMPTY, oldOffHand = ItemStack.EMPTY;
    private int age, stage;
    private final Map<String, Object> skyValidation = new LinkedHashMap<>();
    private final Map<String, Object> cloudPacketSnapshots = new LinkedHashMap<>();
    private record BiomeSnapshot(net.minecraft.world.level.chunk.LevelChunk chunk, int section,
            net.minecraft.world.level.chunk.PalettedContainer<net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome>> values) {}
    private final List<BiomeSnapshot> rainBiomes = new ArrayList<>();
    private int oldClearWeather, oldRainTime, oldThunderTime;
    private boolean oldRaining, oldThundering, rainPrepared;
    private float oldRainLevel, oldThunderLevel;
    private int celestialCase;
    private Boolean oldCelestialClockPaused;
    private Vec3 celestialDirection;
    private final List<BlockPos> celestialPanels = new ArrayList<>();
    private static final int[] CELESTIAL_CLOCKS={2000,10000,14000,22000};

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
        world = NEXUS_SKYBOX.isEmpty()?server.overworld():NexusSkyFixture.open(server,NEXUS_SKYBOX,sceneY(292));
        oldServerTicksFrozen = server.tickRateManager().isFrozen();
        oldTime = world.getDefaultClockTime();
        baseTime = (Math.floorDiv(oldTime, 192_000L) + 2) * 192_000L;
        try {
            Files.createDirectories(WORK);
            for (String file : List.of("phase.json", "command.txt", "result.json", "server-result.json", "client-result.json"))
                Files.deleteIfExists(WORK.resolve(file));
            phase("waiting");
            long key = new ChunkPos(0, 0).pack();
            if (!world.getForceLoadedChunks().contains(key)) {
                newlyForced.add(new ForcedChunk(world, key));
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
                if (CLOUDS_TEST || RAIN_TEST) clearCloudBackdrop();
                installScene();
                player.teleportTo(world, 8.5, sceneY(280), 8.5, Set.of(), 0, 0, false);
                player.setDeltaMovement(Vec3.ZERO);
                player.setNoGravity(true);
                setTime(baseTime + 6_000);
                validateSkyPacketClockPair(baseTime + 6_000);
                if (CELESTIAL_TEST) {
                    var clock=world.dimensionType().defaultClock().orElseThrow();
                    oldCelestialClockPaused=world.clockManager().getInstance(clock).isPaused();
                    world.clockManager().setPaused(clock,true);
                    prepareCelestialCase();stage=20;
                } else if (RAIN_TEST) {
                    prepareRain();
                    phase("rain_warmup"); stage = 12;
                } else if (CLOUDS_TEST) {
                    phase("cloud_warmup");
                    stage = 10;
                } else {
                    phase("day_pair");
                    stage = 1;
                }
                return;
            }
            if(stage==20&&command("celestial_native_done")){
                installCelestialPanel();phase("celestial_"+celestialCase+"_block");stage=21;return;
            }
            if(stage==21&&command("celestial_block_done")){
                for(var pos:celestialPanels)world.setBlock(pos,Blocks.AIR.defaultBlockState(),Block.UPDATE_CLIENTS);
                celestialPanels.clear();
                if(++celestialCase<8){prepareCelestialCase();stage=20;}
                else {phase("celestial_complete");stage=7;}
                return;
            }
            if (stage == 12 && command("rain_ready")) {
                cloudOriginalGameTime = world.getGameTime();
                server.tickRateManager().setFrozen(true);
                cloudFreezeGameTime = world.getGameTime();
                skyValidation.put("rain_world_ticks_frozen", true);
                skyValidation.put("rain_world_game_time", cloudFreezeGameTime);
                phase("rain_sky"); stage = 13; return;
            }
            if (stage == 13 && command("rain_sky_done")) {
                rainControlPanels(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("white_concrete")).defaultBlockState());
                phase("rain_white"); stage = 14; return;
            }
            if (stage == 14 && command("rain_white_done")) {
                rainControlPanels(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("black_concrete")).defaultBlockState());
                phase("rain_black"); stage = 15; return;
            }
            if (stage == 15 && command("rain_black_done")) {
                rainControlPanels(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("gray_concrete")).defaultBlockState());
                phase("rain_gray"); stage = 7; return;
            }
            if (stage == 10) {
                player.setNoGravity(true);
                player.setDeltaMovement(Vec3.ZERO);
                if (++cloudWarmupTicks >= 40 && command("cloud_warmup_done")) {
                    cloudOriginalGameTime = world.getGameTime();
                    setFixtureGameTime(cloudOriginalGameTime + Math.floorMod(
                            CLOUD_TEST_GAME_TIME - cloudOriginalGameTime, 102400L));
                    setTime(world.getDefaultClockTime());
                    // Polymer holders flush once per tick. Allow normal world
                    // ticks to publish the new phase before freezing that clock.
                    cloudWarmupTicks = 0;
                    phase("cloud_phase_warmup");
                    stage = 11;
                }
                return;
            }
            if (stage == 11) {
                if (++cloudWarmupTicks >= 2 && command("cloud_phase_ready")) {
                    server.tickRateManager().setFrozen(true);
                    cloudFreezeGameTime = world.getGameTime();
                    skyValidation.put("cloud_ticks_frozen", server.tickRateManager().isFrozen());
                    skyValidation.put("cloud_game_time_frozen", cloudFreezeGameTime);
                    skyValidation.put("cloud_game_time_phase", CLOUD_TEST_GAME_TIME);
                    clearSkyPanels();
                    phase("reference_day");
                    stage = 8;
                }
                return;
            }
            if (stage == 8 && command("reference_day_done")) {
                restoreSkyPanels();
                phase("day_pair");
                stage = 1;
                return;
            }
            if (stage == 1 && command("day_done")) {
                setTime(baseTime + 18_000);
                if (CLOUDS_TEST) {
                    refreshCloudPresentation();
                    clearSkyPanels();
                    phase("reference_night");
                    stage = 9;
                } else {
                    phase("night_pair");
                    stage = 2;
                }
                return;
            }
            if (stage == 9 && command("reference_night_done")) {
                restoreSkyPanels();
                phase("night_pair");
                stage = 2;
                return;
            }
            if (stage == 2 && command("night_done")) {
                if (CLOUDS_TEST) {
                    clearSkyPanels();
                    phase("reference_end");
                    stage = 7;
                    return;
                }
                if (ANGULAR_TEST) {
                    clearSkyPanels();
                    installAngularPanels();
                    phase("night_angles");
                    stage = 6;
                    return;
                }
                // Stable native reference frame at the same camera pose with the opposite clock.
                world.setBlock(new BlockPos(6, sceneY(283), 13), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                world.setBlock(new BlockPos(8, sceneY(283), 13), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                world.setBlock(new BlockPos(CURRENT_SKY_X, sceneY(283), 13), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                world.setBlock(new BlockPos(6, sceneY(279), 13), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                world.setBlock(new BlockPos(8, sceneY(279), 13), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                world.setBlock(new BlockPos(CURRENT_SKY_X, sceneY(279), 13), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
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
                if (CLOUDS_TEST) {
                    world.setBlock(new BlockPos(12, sceneY(283), 13), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    world.setBlock(new BlockPos(12, sceneY(279), 13), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    phase("reference_end");
                    stage = 7;
                    return;
                }
                nether = server.getLevel(net.minecraft.world.level.Level.NETHER);
                if (nether == null) throw new IllegalStateException("Nether level unavailable");
                long key = new ChunkPos(0, 0).pack();
                if (!nether.getForceLoadedChunks().contains(key)) {
                    newlyForced.add(new ForcedChunk(nether, key));
                    nether.setChunkForced(0, 0, true);
                }
                nether.getChunk(0, 0);
                BlockPos panel = new BlockPos(8, 100, 13);
                BlockPos currentPanel = new BlockPos(10, 100, 13);
                netherOriginals.put(panel, nether.getBlockState(panel));
                netherOriginals.put(currentPanel, nether.getBlockState(currentPanel));
                nether.setBlock(panel, Content.NIGHT_SKY_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
                nether.setBlock(currentPanel, Content.SKY_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
                player.teleportTo(nether, 8.5, 97, 8.5, Set.of(), 0, 0, false);
                player.setDeltaMovement(Vec3.ZERO);
                setTime(baseTime + 6_000);
                phase("nether_day");
                stage = 5;
                return;
            }
            if (stage == 5 && command("nether_day_done")) {
                setTime(baseTime + 18_000);
                phase("nether_night");
                stage = 6;
                return;
            }
            if (stage == 6 && command("nether_night_done")) {
                player.teleportTo(world, 8.5, sceneY(280), 8.5, Set.of(), 0, 0, false);
                player.setDeltaMovement(Vec3.ZERO);
                world.setBlock(new BlockPos(12, sceneY(283), 13), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                world.setBlock(new BlockPos(12, sceneY(279), 13), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                phase("reference_end");
                stage = 7;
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
            if (stage == 7 && command("finish")) {
                if ((CLOUDS_TEST || RAIN_TEST) && world.getGameTime() != cloudFreezeGameTime)
                    throw new IllegalStateException("world gameTime advanced during frozen cloud captures: start="
                            + cloudFreezeGameTime + " now=" + world.getGameTime());
                var client = com.google.gson.JsonParser.parseString(Files.readString(WORK.resolve("result.json"))).getAsJsonObject();
                if (!client.get("passed").getAsBoolean()) throw new AssertionError("client result failed: " + client);
                done = true;
                cleanup();
                boolean chunksRestored = newlyForced.stream().noneMatch(forced -> forced.level().getForceLoadedChunks().contains(forced.key()));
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

    private void prepareRain() {
        var weather = world.getWeatherData();
        oldClearWeather = weather.getClearWeatherTime(); oldRainTime = weather.getRainTime();
        oldThunderTime = weather.getThunderTime(); oldRaining = weather.isRaining(); oldThundering = weather.isThundering();
        oldRainLevel = world.getRainLevel(1); oldThunderLevel = world.getThunderLevel(1); rainPrepared = true;
        var warm = world.registryAccess().lookupOrThrow(Registries.BIOME)
                .getOrThrow(net.minecraft.world.level.biome.Biomes.JUNGLE);
        for (int cx = -1; cx <= 1; cx++) for (int cz = -1; cz <= 1; cz++) {
            long key = new ChunkPos(cx, cz).pack();
            if (!world.getForceLoadedChunks().contains(key)) {
                newlyForced.add(new ForcedChunk(world, key)); world.setChunkForced(cx, cz, true);
            }
            var chunk = world.getChunk(cx, cz);
            for (int section = 0; section < chunk.getSectionsCount(); section++)
                rainBiomes.add(new BiomeSnapshot(chunk, section, chunk.getSections()[section].getBiomes().copy()));
            chunk.fillBiomesFromNoise((x,y,z) -> warm); chunk.markUnsaved();
            player.connection.send(new net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket(
                    chunk, world.getLightEngine(), null, null));
        }
        weather.setClearWeatherTime(0); weather.setRainTime(12_000); weather.setThunderTime(12_000);
        weather.setRaining(true); weather.setThundering(false);
        world.setRainLevel(1); world.setThunderLevel(0);
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundGameEventPacket(
                net.minecraft.network.protocol.game.ClientboundGameEventPacket.START_RAINING, 0));
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundGameEventPacket(
                net.minecraft.network.protocol.game.ClientboundGameEventPacket.RAIN_LEVEL_CHANGE, 1));
        var precipitation = world.precipitationAt(player.blockPosition());
        if (precipitation != net.minecraft.world.level.biome.Biome.Precipitation.RAIN)
            throw new AssertionError("rain fixture must be warm rain, not " + precipitation);
        skyValidation.put("rain_biome", "minecraft:jungle");
        skyValidation.put("rain_precipitation", precipitation.toString());
        skyValidation.put("rain_four_sky_panels", List.of("day", "night", "current", "end"));
    }

    private void rainControlPanels(BlockState state) {
        for (int x : new int[]{6, 8, CURRENT_SKY_X, 12}) for (int y : new int[]{279, 283})
            world.setBlock(new BlockPos(x, sceneY(y), 13), state, Block.UPDATE_CLIENTS);
    }

    private void clearSkyPanels() {
        for (BlockPos pos : List.of(new BlockPos(6,sceneY(283),13), new BlockPos(8,sceneY(283),13), new BlockPos(12,sceneY(283),13),
                new BlockPos(CURRENT_SKY_X,sceneY(283),13), new BlockPos(6,sceneY(279),13), new BlockPos(8,sceneY(279),13),
                new BlockPos(CURRENT_SKY_X,sceneY(279),13), new BlockPos(12,sceneY(279),13)))
            world.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    private void restoreSkyPanels() {
        world.setBlock(new BlockPos(6,sceneY(283),13), Content.DAY_SKY_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        world.setBlock(new BlockPos(8,sceneY(283),13), Content.NIGHT_SKY_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        world.setBlock(new BlockPos(CURRENT_SKY_X,sceneY(283),13), Content.SKY_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        world.setBlock(new BlockPos(12,sceneY(283),13), Content.END_SKY_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        world.setBlock(new BlockPos(6,sceneY(279),13), Content.DAY_SKY_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        world.setBlock(new BlockPos(8,sceneY(279),13), Content.NIGHT_SKY_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        world.setBlock(new BlockPos(CURRENT_SKY_X,sceneY(279),13), Content.SKY_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        world.setBlock(new BlockPos(12,sceneY(279),13), Content.END_SKY_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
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
            scene.put(new BlockPos(x, sceneY(277), 11), Blocks.STONE.defaultBlockState());
            scene.put(new BlockPos(x, sceneY(278), 11), Blocks.DIRT.defaultBlockState());
            scene.put(new BlockPos(x, sceneY(277), 15), Blocks.STONE.defaultBlockState());
            scene.put(new BlockPos(x, sceneY(278), 15), Blocks.DIRT.defaultBlockState());
        }
        scene.put(new BlockPos(6, sceneY(283), 13), Content.DAY_SKY_BLOCK.defaultBlockState());
        scene.put(new BlockPos(8, sceneY(283), 13), Content.NIGHT_SKY_BLOCK.defaultBlockState());
        scene.put(new BlockPos(CURRENT_SKY_X, sceneY(283), 13), Content.SKY_BLOCK.defaultBlockState());
        scene.put(new BlockPos(12, sceneY(283), 13), Content.END_SKY_BLOCK.defaultBlockState());
        scene.put(new BlockPos(6, sceneY(279), 13), Content.DAY_SKY_BLOCK.defaultBlockState());
        scene.put(new BlockPos(8, sceneY(279), 13), Content.NIGHT_SKY_BLOCK.defaultBlockState());
        scene.put(new BlockPos(CURRENT_SKY_X, sceneY(279), 13), Content.SKY_BLOCK.defaultBlockState());
        scene.put(new BlockPos(12, sceneY(279), 13), Content.END_SKY_BLOCK.defaultBlockState());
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
    private void prepareCelestialCase() throws Exception {
        int clock=CELESTIAL_CLOCKS[celestialCase/2];setTime(baseTime+clock);
        boolean day=clock<12000;
        double angle=Math.toRadians(world.environmentAttributes().getValue(day?EnvironmentAttributes.SUN_ANGLE:EnvironmentAttributes.MOON_ANGLE,player.getEyePosition()));
        celestialDirection=new Vec3(-Math.sin(angle),Math.cos(angle),0);
        float yaw=(float)Math.toDegrees(Math.atan2(-celestialDirection.x,celestialDirection.z));
        float pitch=(float)-Math.toDegrees(Math.asin(celestialDirection.y));
        player.teleportTo(world,8.5,sceneY(280),8.5,Set.of(),yaw,pitch,false);
        player.setNoGravity(true);player.setDeltaMovement(Vec3.ZERO);
        refreshCloudPresentation();
        skyValidation.put("celestial_case_"+celestialCase,Map.of("clock",clock,"body",day?"sun":"moon",
                "counterpart",day?"moon":"sun","fov",celestialCase%2==0?70:30,"yaw",yaw,"pitch",pitch,
                "direction",List.of(celestialDirection.x,celestialDirection.y,celestialDirection.z)));
        phase("celestial_"+celestialCase+"_native");
    }
    private void installCelestialPanel(){
        var center=BlockPos.containing(player.getEyePosition().add(celestialDirection.scale(5)));
        var material=(CELESTIAL_CLOCKS[celestialCase/2]<12000?Content.NIGHT_SKY_BLOCK:Content.DAY_SKY_BLOCK).defaultBlockState();
        for(int x=-2;x<=2;x++)for(int y=-2;y<=2;y++)for(int z=-2;z<=2;z++){
            var pos=center.offset(x,y,z);
            if(!world.hasChunkAt(pos)||!world.getBlockState(pos).isAir()||world.getBlockEntity(pos)!=null)
                throw new AssertionError("celestial fixture is occupied/unloaded at "+pos);
            originals.putIfAbsent(pos.immutable(),world.getBlockState(pos));celestialPanels.add(pos.immutable());
        }
        for(var pos:celestialPanels)world.setBlock(pos,material,Block.UPDATE_CLIENTS);
    }

    private void clearCloudBackdrop() {
        // Native reference rays must reach the sky, not a prior fixture's roof.
        // Keep the loaded-chunk pass bounded and restore every changed state.
        for (int x = -32; x <= 32; x++) for (int z = 14; z <= 96; z++) {
            if (world.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) continue;
            for (int y = sceneY(281); y <= Math.min(world.getMaxY(), sceneY(355)); y++) {
                BlockPos pos = new BlockPos(x, y, z);
                BlockState state = world.getBlockState(pos);
                if (state.isAir() || world.getBlockEntity(pos) != null) continue;
                originals.putIfAbsent(pos.immutable(), state);
                changed = true;
                world.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
    }
    private void setTime(long value) {
        world.clockManager().setTotalTicks(world.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK)
                .getOrThrow(world.dimensionType().defaultClock().orElseThrow().unwrapKey().orElseThrow()), value);
        player.connection.send(world.clockManager().createFullSyncPacket());
    }
    private void refreshCloudPresentation() {
        PhantomSkyPresentation.update(player, PhantomMining.sunHidden(world),
                PhantomMining.moonHidden(world) || PhantomMining.solarNight(world), 0, -1);
    }
    private void validateSkyPacketClockPair(long currentTime) {
        int[] current = PhantomSkyEnvironment.packet(player);
        setTime(currentTime + 12_000);
        int[] nativeShifted = PhantomSkyEnvironment.packet(player);
        float oppositeNativeCloudHeight = world.environmentAttributes().getValue(
                EnvironmentAttributes.CLOUD_HEIGHT, player.getEyePosition());
        for (int i = 0; i < 20; i++)
            if (current[20 + i] != nativeShifted[i])
                throw new AssertionError("opposite clock row differs from native +12000 attributes at byte " + i
                        + ": packet=" + current[20 + i] + " native=" + nativeShifted[i]);
        setTime(currentTime);
        int[] restored = PhantomSkyEnvironment.packet(player);
        if (world.getDefaultClockTime() != currentTime)
            throw new AssertionError("packet sampling mutated default world clock");
        if (current.length != 83 || current[82] != 0xC2)
            throw new AssertionError("sky environment packet schema mismatch: length=" + current.length
                    + " sentinel=" + (current.length > 82 ? current[82] : -1));
        if (CLOUDS_TEST) {
            float currentCloudHeight = (short) (current[52] << 8 | current[53]) / 16.0f;
            float oppositeCloudHeight = (short) (current[60] << 8 | current[61]) / 16.0f;
            float currentNativeCloudHeight = world.environmentAttributes().getValue(
                    EnvironmentAttributes.CLOUD_HEIGHT, player.getEyePosition());
            if (Math.abs(currentCloudHeight - currentNativeCloudHeight) > 0.03125f
                    || Math.abs(oppositeCloudHeight - oppositeNativeCloudHeight) > 0.03125f)
                throw new AssertionError("native cloud height packet mismatch: packet=" + currentCloudHeight + "/"
                        + oppositeCloudHeight + " native=" + currentNativeCloudHeight + "/" + oppositeNativeCloudHeight);
            if (current[51] == 0 || current[59] == 0)
                throw new AssertionError("native cloud color packet is transparent");
            skyValidation.put("cloud_height_current_native", currentNativeCloudHeight);
            skyValidation.put("cloud_height_current_packet", currentCloudHeight);
            skyValidation.put("cloud_height_opposite_native", oppositeNativeCloudHeight);
            skyValidation.put("cloud_height_opposite_packet", oppositeCloudHeight);
        }
        for (int i = 0; i < current.length; i++)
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
        if (CLOUDS_TEST && value.startsWith("reference_")) {
            for (int x : new int[]{6, 8, CURRENT_SKY_X, 12}) for (int y : new int[]{279, 283}) {
                var pos = new BlockPos(x, sceneY(y), 13);
                if (!world.getBlockState(pos).isAir())
                    throw new AssertionError("native reference retains a sky panel: " + value + " at " + pos);
            }
            skyValidation.put(value + "_all_sky_panels_absent", true);
        }
        if (CLOUDS_TEST && player != null && oldPosition != null
                && !value.equals("waiting") && !value.equals("failed")) {
            int[] packet = PhantomSkyEnvironment.packet(player);
            var eye = player.getEyePosition();
            var color = world.environmentAttributes().getValue(EnvironmentAttributes.CLOUD_COLOR, eye);
            cloudPacketSnapshots.put(value, Map.of(
                    "clock", world.getDefaultClockTime(), "game_time", world.getGameTime(),
                    "player_eye", List.of(eye.x, eye.y, eye.z),
                    "bytes_48_to_63", java.util.Arrays.copyOfRange(packet, 48, 64),
                    "current", decodedCloud(packet, 48), "opposite", decodedCloud(packet, 56),
                    "native_current", Map.of("height", world.environmentAttributes().getValue(EnvironmentAttributes.CLOUD_HEIGHT, eye),
                            "fog_end", world.environmentAttributes().getValue(EnvironmentAttributes.CLOUD_FOG_END_DISTANCE, eye),
                            "rgb", List.of(color.x(), color.y(), color.z()), "opacity", color.w()),
                    "sky_current_rgb", java.util.Arrays.copyOfRange(packet, 0, 3),
                    "sky_opposite_rgb", java.util.Arrays.copyOfRange(packet, 20, 23)));
            skyValidation.put("cloud_packets_by_phase", cloudPacketSnapshots);
        }
        Path temp = WORK.resolve("phase.json.tmp");
        var payload=new LinkedHashMap<String,Object>();payload.put("phase",value);payload.put("clock",world.getDefaultClockTime());
        if(CELESTIAL_TEST){payload.put("case",celestialCase);payload.put("fov",celestialCase%2==0?70:30);payload.put("celestial_cases",skyValidation);}
        Files.writeString(temp, new GsonBuilder().create().toJson(payload));
        Files.move(temp, WORK.resolve("phase.json"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }
    private static Map<String, Object> decodedCloud(int[] packet, int start) {
        int height = (packet[start + 4] << 8) | packet[start + 5];
        if (height >= 32768) height -= 65536;
        return Map.of("rgb_u8", java.util.Arrays.copyOfRange(packet, start, start + 3),
                "opacity_u8", packet[start + 3], "height", height / 16.0,
                "fog_end", (packet[start + 6] << 8) | packet[start + 7]);
    }
    private void fail(String error) {
        if (done) return;
        done = true;
        System.err.println("GV2_SKY_BLOCK failure stage=" + stage + " error=" + error);
        try { phase("failed"); Files.writeString(WORK.resolve("server-result.json"),
                new GsonBuilder().create().toJson(Map.of("passed", false, "error", error, "stage", stage))); }
        catch (Exception ignored) {}
        cleanup();
    }
    private void setFixtureGameTime(long value) {
        ((net.minecraft.world.level.storage.ServerLevelData) world.getLevelData()).setGameTime(value);
        // NexusServerLevel follows the Overworld's shared gameTime each tick.
        // Move that source too, otherwise the chosen cloud phase lasts one tick.
        if (world instanceof NexusServerLevel)
            ((net.minecraft.world.level.storage.ServerLevelData) server.overworld().getLevelData()).setGameTime(value);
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
            if (nether != null) for (var entry : netherOriginals.entrySet())
                nether.setBlock(entry.getKey(), entry.getValue(), Block.UPDATE_ALL);
            if (rainPrepared) {
                for (var saved : rainBiomes) {
                    var chunk = saved.chunk();
                    int qx = chunk.getPos().x() * 4, qy = (world.getMinSectionY() + saved.section()) * 4, qz = chunk.getPos().z() * 4;
                    chunk.getSections()[saved.section()].fillBiomesFromNoise(
                            (x,y,z) -> saved.values().get(x & 3, y & 3, z & 3), qx, qy, qz);
                    chunk.markUnsaved();
                }
                var weather = world.getWeatherData();
                weather.setClearWeatherTime(oldClearWeather); weather.setRainTime(oldRainTime); weather.setThunderTime(oldThunderTime);
                weather.setRaining(oldRaining); weather.setThundering(oldThundering);
                world.setRainLevel(oldRainLevel); world.setThunderLevel(oldThunderLevel);
            }
            if (cloudOriginalGameTime != Long.MIN_VALUE)
                setFixtureGameTime(cloudOriginalGameTime);
            setTime(oldTime);
            if(oldCelestialClockPaused!=null)world.clockManager().setPaused(world.dimensionType().defaultClock().orElseThrow(),oldCelestialClockPaused);
            server.tickRateManager().setFrozen(oldServerTicksFrozen);
            cleanupOk = true;
        } catch (Throwable error) { System.err.println("GV2_SKY_BLOCK cleanup_failed=" + error); }
        finally {
            for (ForcedChunk forced : newlyForced) forced.level().setChunkForced(
                    ChunkPos.getX(forced.key()), ChunkPos.getZ(forced.key()), false);
            if(!NEXUS_SKYBOX.isEmpty()&&world instanceof NexusServerLevel nexus)NexusSkyFixture.close(server,nexus);
            System.out.println("GV2_SKY_BLOCK cleaned");
        }
    }
}
