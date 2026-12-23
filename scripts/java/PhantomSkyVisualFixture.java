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
import net.minecraft.world.level.GameType;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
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

/** Reversible fixture for native held-input phantom mining and the sky shader. */
public final class PhantomSkyVisualFixture implements ModInitializer {
    private static final String PLAYER_NAME = "GV2PhantomSky";
    private static final Path WORK = Path.of(System.getProperty("gv2.phantomSkyWork"));
    private static final int CHUNK_X = 0, CHUNK_Z = 0;
    private static final BlockPos PLAYER_FLOOR = new BlockPos(8, 279, 8);
    private static final BlockPos STONE_INPUT_TARGET = new BlockPos(8, 281, 10);
    private static final BlockPos[] DISPLAY = {
            new BlockPos(5, 281, 13), new BlockPos(6, 281, 13), new BlockPos(7, 281, 13),
            new BlockPos(8, 281, 13), new BlockPos(9, 281, 13), new BlockPos(10, 281, 13),
            new BlockPos(11, 281, 13), new BlockPos(4, 281, 15), new BlockPos(5, 281, 15),
            new BlockPos(4, 281, 14), new BlockPos(5, 281, 14)
    };

    private final Map<BlockPos, BlockState> originalBlocks = new LinkedHashMap<>();
    private final List<ItemStack> originalInventory = new ArrayList<>();
    private final List<Long> newlyForced = new ArrayList<>();
    private ServerLevel world;
    private MinecraftServer server;
    private ServerPlayer player;
    private net.minecraft.core.Holder<WorldClock> clock;
    private Vec3 oldPosition;
    private ServerLevel oldLevel;
    private GameType oldGameMode;
    private float oldYaw, oldPitch;
    private long oldTime, testDay;
    private float oldClockRate;
    private boolean oldClockPaused;
    private boolean oldInvulnerable, oldNoGravity;
    private int oldClearWeatherTime, oldRainTime, oldThunderTime;
    private boolean oldRaining, oldThundering, environmentSaved;
    private MobEffectInstance oldNightVision;
    private boolean worldChanged, playerChanged, cleaned, cleanupSucceeded, done;
    private int age, stage, stageAge;
    private String phase = "starting";
    private boolean sunCompleted, moonCompleted;
    private boolean shortHoldObserved;
    private boolean attackAcknowledged;
    private int shortHoldMiningTicks;
    private long shortReleaseAt = -1;
    private static final boolean ORDINARY_SKY_ONLY = Boolean.getBoolean("gv2.phantomSkyOrdinaryOnly");
    private static final boolean GLASS_SKY = Boolean.getBoolean("gv2.phantomSkyGlass");
    private static final String GLASS_KIND = System.getProperty("gv2.phantomSkyGlassKind", "end");
    private static final String GLASS_CLOCK = System.getProperty("gv2.phantomSkyGlassClock",
            GLASS_KIND.equals("all") ? "per_kind" : GLASS_KIND.equals("night") || GLASS_KIND.equals("current") ? "night" : "day");
    private static final List<String> GLASS_KINDS = GLASS_KIND.equals("all")
            ? List.of("end", "day", "night", "current") : List.of(GLASS_KIND);
    private int glassSkyIndex;
    private static final boolean ORDINARY_SKY_SUN_ONLY = Boolean.getBoolean("gv2.phantomSkyOrdinarySunOnly");
    private static final boolean TEST_RAIN = Boolean.getBoolean("gv2.phantomSkyRain");
    private static final boolean TEST_NIGHT_VISION = Boolean.getBoolean("gv2.phantomSkyNightVision");
    private static final String SCENARIO_LABEL = System.getProperty("gv2.phantomSkyLabel", "default");
    private int ordinarySkyIndex;
    private boolean ordinarySunHidden, ordinaryMoonHidden;
    private boolean registryRefreshed,clockKeysRewritten;

    @Override public void onInitialize() {
        eu.pb4.polymer.resourcepack.api.PolymerResourcePackUtils.addModAssets("phantom_sky_visual_fixture");
        ServerLifecycleEvents.SERVER_STARTED.register(started -> {
            server = started;
            world = server.overworld();
            clock = world.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK)
                    .getOrThrow(WorldClocks.OVERWORLD);
            oldTime = world.getDefaultClockTime();
            net.minecraft.world.clock.ClockInstance originalClock=world.clockManager().getInstance(clock);
            oldClockRate=originalClock.rate();oldClockPaused=originalClock.isPaused();
            if(Boolean.getBoolean("gv2.phantomMovingClock")){
                world.clockManager().setRate(clock,1);world.clockManager().setPaused(clock,false);
            }
            // First quarter exposes a UV reversal immediately; a nearly uniform
            // full Moon can hide it. Move beyond previous fixture hide timers.
            testDay = (Math.floorDiv(oldTime, 192_000L) + 2) * 192_000L + 6 * 24_000L;
            try {
                Files.createDirectories(WORK);
                for (String file : List.of("phase.json", "command.txt", "result.json", "server-result.json"))
                    Files.deleteIfExists(WORK.resolve(file));
                setPhase("waiting");
                long key = new ChunkPos(CHUNK_X, CHUNK_Z).pack();
                if (!world.getForceLoadedChunks().contains(key)) {
                    newlyForced.add(key);
                    world.setChunkForced(CHUNK_X, CHUNK_Z, true);
                }
                world.getChunk(CHUNK_X, CHUNK_Z);
                System.out.println("GV2_PHANTOM_SKY waiting_for=" + PLAYER_NAME);
            } catch (Throwable failure) { fail(failure); }
        });
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
            if (stopping == server) {
                if (!done) fail(new IllegalStateException("server stopped before fixture completion"));
                cleanup();
            }
        });
    }

    private void tick(MinecraftServer tickingServer) {
        if (done || tickingServer != server) return;
        if (++age > 4_800) { fail(new IllegalStateException("fixture timeout at stage=" + stage + " phase=" + phase)); return; }
        try {
            if (Files.exists(WORK.resolve("result.json"))) {
                var result = com.google.gson.JsonParser.parseString(Files.readString(WORK.resolve("result.json"))).getAsJsonObject();
                if (!result.get("passed").getAsBoolean()) throw new AssertionError("private client failed: " + result);
            }
            if (stage == 0) {
                if (player == null) player = server.getPlayerList().getPlayerByName(PLAYER_NAME);
                if (player == null || !player.connection.hasClientLoaded()) return;
                setup();
                if (GLASS_SKY) {
                    stage = 12;
                    setGlassSkyPhase();
                    return;
                }
                if (ORDINARY_SKY_ONLY) {
                    stage = 10;
                    ordinarySkyIndex = 0;
                    setOrdinarySkyPhase();
                    return;
                }
                if (!world.getBlockState(STONE_INPUT_TARGET).isAir() || world.getBlockEntity(STONE_INPUT_TARGET) != null)
                    throw new IllegalStateException("stone input test position is occupied: " + STONE_INPUT_TARGET);
                originalBlocks.put(STONE_INPUT_TARGET, world.getBlockState(STONE_INPUT_TARGET));
                put(STONE_INPUT_TARGET, Blocks.STONE.defaultBlockState());
                player.setGameMode(GameType.SURVIVAL);
                player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                        new ItemStack(net.minecraft.world.item.Items.WOODEN_PICKAXE));
                player.teleportTo(world, 8.5, 280, 8.5, Set.of(), 0, 0, false);
                setPhase("stone_ready");
                stage = 11;
                return;
            }
            if (stage == 12 && consumeCommand("glass_next")) {
                if (++glassSkyIndex == 3 * GLASS_KINDS.size()) {
                    done = true;
                    cleanup();
                    Files.writeString(WORK.resolve("server-result.json"), new GsonBuilder().setPrettyPrinting()
                            .create().toJson(Map.of("passed", cleanupSucceeded, "glass_sky", true,
                                    "glass_kind", GLASS_KIND, "glass_clock", GLASS_CLOCK,
                                    "phases", glassSkyIndex, "world_and_player_restored", cleanupSucceeded,
                                    "fixed_camera", List.of(7.5, 280.0, 8.0, 0.0, 0.0))));
                } else setGlassSkyPhase();
                return;
            }
            if (stage == 11 && consumeCommand("stone_done")) {
                require(world.getBlockState(STONE_INPUT_TARGET).is(Blocks.STONE),
                        "native held attack and release leave the ordinary stone target intact");
                player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                        new ItemStack(Content.PHANTOM_PICKAXE));
                setPhase("markers");
                stage = 1;
                return;
            }
            if (stage == 10 && consumeCommand("ordinary_next")) {
                ordinarySkyIndex++;
                if (ordinarySkyIndex == (ORDINARY_SKY_SUN_ONLY ? 1 : 9)) {
                    done = true;
                    cleanup();
                    Files.writeString(WORK.resolve("server-result.json"), new GsonBuilder().setPrettyPrinting()
                            .create().toJson(Map.of("passed", cleanupSucceeded, "ordinary_sky_only", true,
                                    "phases", ordinarySkyIndex, "world_and_player_restored", cleanupSucceeded,
                                    "phantom_mining_sun_hidden", ordinarySunHidden,
                                    "phantom_mining_moon_hidden", ordinaryMoonHidden)));
                    return;
                }
                setOrdinarySkyPhase();
                return;
            }
            if (consumeCommand("sun")) {
                if(Boolean.getBoolean("gv2.phantomRefreshClockRegistry")){
                    PhantomClockRegistryProbe.refresh(server);registryRefreshed=true;
                }
                setClock(testDay + Integer.getInteger("gv2.phantomSunTime",6_000));
                player.setGameMode(GameType.SURVIVAL);
                player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                        new ItemStack(Content.PHANTOM_PICKAXE));
                aimAtCelestial(false);
                require(PhantomMining.target(player) == PhantomMining.Kind.SUN,
                        "the configured daylight view selects the sun before mining");
                stageAge = 0;
                setPhase("sun_short_click");
                stage = 20;
                return;
            }
            if (stage == 20) {
                if (++stageAge >= 16) {
                    require(!PhantomMining.isMining(player), "single native sky click does not start held mining");
                    require(player.getMainHandItem().getDamageValue() == 0,
                            "single native sky click does not consume pickaxe durability");
                    setPhase("sun_short_hold");
                    stage = 21;
                    stageAge = 0;
                }
                return;
            }
            if (stage == 21) {
                if (PhantomMining.isMining(player)) {
                    shortHoldObserved = true;
                    shortHoldMiningTicks++;
                }
                if (consumeCommand("sun_short_release")) shortReleaseAt = world.getGameTime();
                if (shortReleaseAt >= 0) {
                    // The shared-file marker precedes the next client input tick
                    // and its network ABORT. Observe the actual packet result.
                    if (PhantomMining.isMining(player) && world.getGameTime() - shortReleaseAt < 8) return;
                    require(shortHoldObserved, "native short held attack reached server-side phantom mining");
                    require(shortHoldMiningTicks >= 4 && shortHoldMiningTicks < PhantomMining.MINE_TICKS, "phantom short hold remained active for "
                            + shortHoldMiningTicks + " server ticks");
                    require(!PhantomMining.isMining(player), "native short hold release sends the mining abort");
                    require(player.getMainHandItem().getDamageValue() == 0,
                            "native short hold release does not consume pickaxe durability");
                    Files.writeString(WORK.resolve("phantom-short-hold.json"),
                            new GsonBuilder().create().toJson(Map.of("active_ticks", shortHoldMiningTicks)));
                    PhantomInputTrace.reset();
                    setPhase("sun_ready");
                    stage = 2;
                    stageAge = 0;
                    attackAcknowledged = false;
                    return;
                }
            }
            if (stage == 2) {
                attackAcknowledged |= consumeCommand("sun_attack");
                if (!attackAcknowledged) return;
                stageAge++;
                if (player.getMainHandItem().getDamageValue() == 1 && PhantomMining.sunHidden(world)) {
                    if(registryRefreshed){
                        try{PhantomClockRegistryProbe.verifyRewritten(player);clockKeysRewritten=true;}
                        catch(AssertionError mismatch){
                            System.out.println("GV2_PHANTOM_SKY clock_snapshot_rewrite_failed="+mismatch.getMessage());
                            if(Boolean.getBoolean("gv2.phantomExpectClockFixed"))throw mismatch;
                        }
                    }
                    sunCompleted = true;
                    setPhase("sun_complete");
                    stage = 3;
                    stageAge = 0;
                    return;
                }
                // Shader compilation/framebuffer readback can stall the isolated
                // client while the server keeps ticking. Mining duration itself
                // is asserted separately from the native client's tick count.
                if (stageAge > 400) throw new AssertionError("held client input did not mine sun within 400 ticks; damage="
                        + player.getMainHandItem().getDamageValue() + " target=" + PhantomMining.target(player)
                        + ", inputTrace=" + PhantomInputTrace.dump());
                return;
            }
            if (stage == 3 && consumeCommand("sun_after")) {
                setClock(testDay + 18_000);
                require(!PhantomMining.sunHidden(world), "sun hidden state resets at night");
                aimAtCelestial(true);
                require(PhantomMining.target(player) == PhantomMining.Kind.MOON,
                        "night view selects the moon after sun mining");
                setPhase("sun_return_night");
                stage = 4;
                return;
            }
            if (stage == 4 && consumeCommand("moon")) {
                player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                        player.getMainHandItem().copy());
                require(PhantomMining.target(player) == PhantomMining.Kind.MOON,
                        "moon remains the selected target before mining");
                stageAge = 0;
                setPhase("moon_ready");
                stage = 5;
                attackAcknowledged = false;
                return;
            }
            if (stage == 5) {
                attackAcknowledged |= consumeCommand("moon_attack");
                if (!attackAcknowledged) return;
                stageAge++;
                if (player.getMainHandItem().getDamageValue() == 2 && PhantomMining.moonHidden(world)) {
                    moonCompleted = true;
                    setPhase("moon_complete");
                    stage = 6;
                    return;
                }
                if (stageAge > 400) throw new AssertionError("held client input did not mine moon within 400 ticks; damage="
                        + player.getMainHandItem().getDamageValue() + " target=" + PhantomMining.target(player));
                return;
            }
            if (stage == 6 && consumeCommand("moon_after")) {
                setClock(testDay + 30_000);
                require(!PhantomMining.moonHidden(world), "moon hidden state resets on the following day");
                setPhase("moon_return_day");
                stage = 7;
                return;
            }
            if (stage == 7 && consumeCommand("finish")) {
                var clientResult = com.google.gson.JsonParser.parseString(
                        Files.readString(WORK.resolve("result.json"))).getAsJsonObject();
                require(clientResult.get("passed").getAsBoolean(), "vanilla client completed all captures and input checks");
                done = true;
                cleanup();
                boolean chunksRestored = newlyForced.stream().noneMatch(world.getForceLoadedChunks()::contains);
                var report = new LinkedHashMap<String, Object>();
                report.put("passed", cleanupSucceeded && chunksRestored && sunCompleted && moonCompleted);
                report.put("native_sun_mining", sunCompleted);
                report.put("native_moon_mining", moonCompleted);
                report.put("sun_durability", 1);
                report.put("moon_durability", 2);
                report.put("sun_return_at_night", true);
                report.put("moon_return_next_day", true);
                report.put("forced_chunks_restored", chunksRestored);
                report.put("world_and_player_restored", cleanupSucceeded);
                report.put("clock_registry_republished",registryRefreshed);
                report.put("clock_packet_keys_rewritten",clockKeysRewritten);
                report.put("client", clientResult);
                report.put("scenario", Map.of("label", SCENARIO_LABEL, "rain", TEST_RAIN,
                        "night_vision", TEST_NIGHT_VISION));
                Files.writeString(WORK.resolve("server-result.json"),
                        new GsonBuilder().setPrettyPrinting().create().toJson(report));
                System.out.println("GV2_PHANTOM_SKY passed=" + (cleanupSucceeded && chunksRestored));
            }
        } catch (Throwable failure) { fail(failure); }
    }

    private void setup() throws Exception {
        oldPosition = player.position(); oldLevel = (ServerLevel) player.level();
        oldYaw = player.getYRot(); oldPitch = player.getXRot(); oldGameMode = player.gameMode.getGameModeForPlayer();
        oldInvulnerable = player.isPermanentlyInvulnerable(); oldNoGravity = player.isNoGravity();
        var weather = world.getWeatherData();
        oldClearWeatherTime = weather.getClearWeatherTime();
        oldRainTime = weather.getRainTime();
        oldThunderTime = weather.getThunderTime();
        oldRaining = weather.isRaining();
        oldThundering = weather.isThundering();
        oldNightVision = player.getEffect(MobEffects.NIGHT_VISION);
        if (oldNightVision != null) oldNightVision = new MobEffectInstance(oldNightVision);
        environmentSaved = true;
        weather.setClearWeatherTime(TEST_RAIN ? 0 : 1_000_000);
        weather.setRainTime(TEST_RAIN ? 1_000_000 : 0);
        weather.setRaining(TEST_RAIN);
        weather.setThunderTime(0);
        weather.setThundering(false);
        player.removeEffect(MobEffects.NIGHT_VISION);
        if (TEST_NIGHT_VISION)
            player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 1_000_000, 0, false, false));
        for (int i = 0; i < player.getInventory().getContainerSize(); i++)
            originalInventory.add(player.getInventory().getItem(i).copy());
        playerChanged = true;
        player.stopUsingItem();
        player.setGameMode(GameType.SURVIVAL);
        player.setPermanentlyInvulnerable(true);

        if (ORDINARY_SKY_ONLY) {
            player.teleportTo(world, 8.5, 280, 8.5, Set.of(), 0, -90, false);
            player.setDeltaMovement(Vec3.ZERO);
            player.setNoGravity(true);
            return;
        }
        if (GLASS_SKY) {
            // Reserve both planes before editing; cleanup restores even a partial setup.
            for (int x = 6; x <= 8; x++) for (int y = 280; y <= 282; y++)
                for (int z = 12; z <= 13; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!world.getBlockState(pos).isAir() || world.getBlockEntity(pos) != null)
                        throw new IllegalStateException("glass sky fixture position is occupied: " + pos);
                    originalBlocks.put(pos, world.getBlockState(pos));
                }
            worldChanged = true;
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            player.setNoGravity(true);
            player.teleportTo(world, 7.5, 280, 8.0, Set.of(), 0, 0, false);
            player.setDeltaMovement(Vec3.ZERO);
            return;
        }
        var fixtureBlocks = new LinkedHashMap<BlockPos, BlockState>();
        for (int x = 5; x <= 11; x++) fixtureBlocks.put(new BlockPos(x, 278, 8), Blocks.STONE.defaultBlockState());
        fixtureBlocks.put(PLAYER_FLOOR, Blocks.STONE.defaultBlockState());
        fixtureBlocks.put(DISPLAY[0], Content.SUN_BLOCK.defaultBlockState());
        fixtureBlocks.put(DISPLAY[1], Content.MOON_BLOCK.defaultBlockState());
        fixtureBlocks.put(DISPLAY[2], Content.END_SKY_BLOCK.defaultBlockState());
        fixtureBlocks.put(DISPLAY[3], Content.DAY_SKY_BLOCK.defaultBlockState());
        fixtureBlocks.put(DISPLAY[4], Content.NIGHT_SKY_BLOCK.defaultBlockState());
        fixtureBlocks.put(DISPLAY[5], net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(
                net.minecraft.resources.Identifier.withDefaultNamespace("red_concrete")).defaultBlockState());
        fixtureBlocks.put(DISPLAY[6], Blocks.REDSTONE_BLOCK.defaultBlockState());
        fixtureBlocks.put(DISPLAY[7], Content.DAY_SKY_BLOCK.defaultBlockState());
        fixtureBlocks.put(DISPLAY[8], Content.NIGHT_SKY_BLOCK.defaultBlockState());
        fixtureBlocks.put(DISPLAY[9], Blocks.STONE.defaultBlockState());
        fixtureBlocks.put(DISPLAY[10], Blocks.STONE.defaultBlockState());
        for (var entry : fixtureBlocks.entrySet()) {
            BlockPos pos = entry.getKey();
            if (world.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null)
                throw new IllegalStateException("fixture chunk is not loaded: " + pos);
            if (!world.getBlockState(pos).isAir() || world.getBlockEntity(pos) != null)
                throw new IllegalStateException("fixture position is occupied: " + pos);
            originalBlocks.put(pos.immutable(), world.getBlockState(pos));
        }
        worldChanged = true;
        fixtureBlocks.forEach(this::put);
        player.teleportTo(world, 8.5, 280, 8.5, Set.of(), 0, 0, false);
        player.setDeltaMovement(Vec3.ZERO);
        player.setNoGravity(true);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                new ItemStack(Content.PHANTOM_PICKAXE));
        System.out.println("GV2_PHANTOM_SKY scene_ready");
    }

    private void setOrdinarySkyPhase() throws Exception {
        long value = ordinarySkyIndex == 0 ? testDay + 6_000
                : testDay + 18_000L + (ordinarySkyIndex - 1) * 24_000L;
        setClock(value);
        if (ordinarySkyIndex == 0) {
            ordinarySunHidden = PhantomMining.sunHidden(world);
            ordinaryMoonHidden = PhantomMining.moonHidden(world);
        }
        player.teleportTo(world, 8.5, 280, 8.5, Set.of(), 0, -90, false);
        player.setDeltaMovement(Vec3.ZERO);
        setPhase("ordinary_" + (ordinarySkyIndex == 0 ? "sun" : "moon_" + ordinarySkyIndex));
    }

    private void setGlassSkyPhase() throws Exception {
        String kind = GLASS_KINDS.get(glassSkyIndex / 3);
        String clockPhase = GLASS_CLOCK.equals("per_kind")
                ? kind.equals("night") || kind.equals("current") ? "night" : "day" : GLASS_CLOCK;
        int step = glassSkyIndex % 3;
        setClock(testDay + (clockPhase.equals("night") ? 18_000 : 6_000));
        Block sky = switch (kind) {
            case "day" -> Content.DAY_SKY_BLOCK;
            case "night" -> Content.NIGHT_SKY_BLOCK;
            case "current" -> Content.SKY_BLOCK;
            case "end" -> Content.END_SKY_BLOCK;
            default -> throw new IllegalArgumentException("Unknown glass sky kind: " + kind);
        };
        for (int x = 6; x <= 8; x++) for (int y = 280; y <= 282; y++) {
            put(new BlockPos(x, y, 13), (step == 2 ? Blocks.STONE : sky)
                    .defaultBlockState());
            put(new BlockPos(x, y, 12), (step == 0 ? Blocks.AIR : net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.Identifier.withDefaultNamespace("green_stained_glass")).orElseThrow().value())
                    .defaultBlockState());
        }
        // Camera stays untouched between all three captures: the sky is sampled by world ray.
        setPhase("glass_" + (GLASS_KIND.equals("all") ? kind + "_" : "")
                + new String[]{"bare", "green", "stone"}[step]);
    }

    private void aimStraightUp() {
        player.teleportTo(world, 8.5, 280, 8.5, Set.of(), 0, -90, false);
        player.setDeltaMovement(Vec3.ZERO);
    }

    private void aimAtCelestial(boolean moon) {
        Vec3 body = PhantomMining.celestialDirection(player, moon);
        float yaw = (float) Math.toDegrees(Math.atan2(-body.x, body.z));
        float pitch = (float) Math.toDegrees(Math.asin(Math.clamp(-body.y, -1.0, 1.0)));
        player.teleportTo(world, 8.5, 280, 8.5, Set.of(), yaw, pitch, false);
        player.setDeltaMovement(Vec3.ZERO);
    }

    private void setClock(long value) {
        world.clockManager().setTotalTicks(clock, value);
        if (player != null) player.connection.send(world.clockManager().createFullSyncPacket());
    }

    private void put(BlockPos pos, BlockState state) { world.setBlock(pos, state, Block.UPDATE_CLIENTS); }

    private boolean consumeCommand(String expected) throws Exception {
        Path command = WORK.resolve("command.txt");
        if (!Files.exists(command)) return false;
        String value = Files.readString(command).trim();
        if (value.equals("fail")) throw new IllegalStateException("client probe reported failure");
        if (!expected.equals(value)) return false;
        Files.deleteIfExists(command);
        return true;
    }

    private void setPhase(String value) throws Exception {
        phase = value;
        Path temporary = WORK.resolve("phase.json.tmp");
        Files.writeString(temporary, new GsonBuilder().create().toJson(Map.of("phase", value)));
        Files.move(temporary, WORK.resolve("phase.json"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    private void require(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
        System.out.println("GV2_PHANTOM_SKY check=" + message);
    }

    private void fail(Throwable failure) {
        if (done) return;
        done = true;
        System.err.println("GV2_PHANTOM_SKY failed=" + failure);
        try {
            setPhase("failed");
            Files.writeString(WORK.resolve("server-result.json"), new GsonBuilder().setPrettyPrinting().create()
                    .toJson(Map.of("passed", false, "error", failure.toString(), "stage", stage, "phase", phase,
                            "input_trace", PhantomInputTrace.dump())));
        } catch (Exception writeFailure) { failure.addSuppressed(writeFailure); }
        cleanup();
    }

    private void cleanup() {
        if (cleaned || world == null) return;
        cleaned = true;
        boolean restored = true;
        try {
            if (player != null && player.isAlive() && oldPosition != null) {
                player.stopUsingItem();
                player.setPermanentlyInvulnerable(oldInvulnerable);
                player.setNoGravity(oldNoGravity);
                if (oldGameMode != null) player.setGameMode(oldGameMode);
                player.getInventory().clearContent();
                for (int i = 0; i < originalInventory.size(); i++)
                    player.getInventory().setItem(i, originalInventory.get(i));
                player.teleportTo(oldLevel, oldPosition.x, oldPosition.y, oldPosition.z,
                        Set.of(), oldYaw, oldPitch, false);
                player.setDeltaMovement(Vec3.ZERO);
                player.onUpdateAbilities();
            }
            if (worldChanged) for (var entry : originalBlocks.entrySet())
                world.setBlock(entry.getKey(), entry.getValue(), Block.UPDATE_ALL);
            setClock(oldTime);
            if(Boolean.getBoolean("gv2.phantomMovingClock")){
                world.clockManager().setRate(clock,oldClockRate);world.clockManager().setPaused(clock,oldClockPaused);
            }
            if (environmentSaved) {
                var weather = world.getWeatherData();
                weather.setClearWeatherTime(oldClearWeatherTime);
                weather.setRainTime(oldRainTime);
                weather.setRaining(oldRaining);
                weather.setThunderTime(oldThunderTime);
                weather.setThundering(oldThundering);
                player.removeEffect(MobEffects.NIGHT_VISION);
                if (oldNightVision != null) player.addEffect(new MobEffectInstance(oldNightVision));
            }
            PhantomMining.sunHidden(world);
            PhantomMining.moonHidden(world);
        } catch (Throwable failure) {
            restored = false;
            System.err.println("GV2_PHANTOM_SKY cleanup_failed=" + failure);
        } finally {
            for (long key : newlyForced) world.setChunkForced(ChunkPos.getX(key), ChunkPos.getZ(key), false);
            System.out.println("GV2_PHANTOM_SKY cleaned");
        }
        cleanupSucceeded = restored;
    }
}
