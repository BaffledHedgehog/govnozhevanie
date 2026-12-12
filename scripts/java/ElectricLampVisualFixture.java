package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Disposable powered-lamp hall for a real vanilla-client light-packet capture. */
public final class ElectricLampVisualFixture implements ModInitializer {
    private static final String PLAYER_NAME = "GV2RenderTest";
    private static final Path WORK = Path.of(System.getProperty("gv2.lampVisualWork"));
    private static final BlockPos LAMP = new BlockPos(8, 252, 1);
    private static final BlockPos HEART = new BlockPos(8, 251, 1);
    private static final BlockPos COPPER = new BlockPos(7, 251, 1);
    private static final BlockPos ROD = new BlockPos(6, 251, 1);
    private static final BlockPos EDIT = new BlockPos(32, 252, 4);
    private static final BlockPos FAR = new BlockPos(56, 252, 4);
    private static final BlockPos MOON = new BlockPos(50, 252, 4);
    private static final BlockPos SUN_SOURCE = new BlockPos(8, 300, 8);
    private static final BlockPos SUN_SAMPLE = new BlockPos(9, 202, 8);
    private static final BlockPos SUN_DISPLAY = new BlockPos(10, 200, 7);
    private static final int FIRST_CHUNK_X = 0, LAST_CHUNK_X = 5, CHUNK_Z = 0;

    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final List<Long> newlyForced = new ArrayList<>();
    private final List<ItemStack> oldInventory = new ArrayList<>();
    private final boolean sunMode = Boolean.getBoolean("gv2.sunVisual");
    private ServerLevel level;
    private MinecraftServer server;
    private ServerPlayer player;
    private Holder<WorldClock> clock;
    private Vec3 oldPosition;
    private ServerLevel oldLevel;
    private float oldYaw, oldPitch;
    private GameType oldGameType;
    private boolean oldFlying;
    private long oldDayTime;
    private long testDay;
    private int sunLootBefore, moonLootBefore, beehiveBefore;
    private int sunLootCount = -1, moonLootCount = -1, beehiveLootCount = -1;
    private boolean worldChanged;
    private boolean cleaned;
    private boolean cleanupSucceeded;
    private boolean done;
    private int ticks;
    private int warmTicks;
    private int editedTicks;
    private int offTicks;
    private String phase = "waiting";
    private int stage;
    private CopperData.Pulse fixturePulse;
    private Map<String, Object> pendingReport;
    private int cleanupWait;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(started -> {
            server = started;
            level = started.overworld();
            clock = level.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK).getOrThrow(WorldClocks.OVERWORLD);
            try {
                Files.createDirectories(WORK);
                Files.deleteIfExists(WORK.resolve("command.txt"));
                Files.deleteIfExists(WORK.resolve("result.json"));
                Files.deleteIfExists(WORK.resolve("result.json.tmp"));
                Files.deleteIfExists(WORK.resolve("server-result.json"));
                Files.deleteIfExists(WORK.resolve("phase.json"));
                setPhase("waiting");
                for (int x = FIRST_CHUNK_X; x <= LAST_CHUNK_X; x++) {
                    long key = new ChunkPos(x, CHUNK_Z).pack();
                    if (!level.getForceLoadedChunks().contains(key)) {
                        newlyForced.add(key);
                        level.setChunkForced(x, CHUNK_Z, true);
                    }
                    level.getChunk(x, CHUNK_Z);
                }
                System.out.println("GV2_LAMP_VISUAL waiting_for=" + PLAYER_NAME);
            } catch (Throwable failure) {
                fail(failure);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
            if (stopping == server) {
                if (!done) fail(new IllegalStateException("server stopped before client result"));
                cleanup();
            }
        });
    }

    private void tick(MinecraftServer tickingServer) {
        if (done || tickingServer != server) return;
        if (++ticks > 2400) { fail(new IllegalStateException("fixture timeout at stage " + stage)); return; }
        try {
            if (pendingReport != null) {
                if (++cleanupWait < 20) return;
                boolean restored = newlyForced.stream().noneMatch(key -> level.getForceLoadedChunks().contains(key.longValue()));
                pendingReport.put("forced_chunks_restored", restored);
                pendingReport.put("passed", Boolean.TRUE.equals(pendingReport.get("passed")) && restored);
                Files.writeString(WORK.resolve("server-result.json"), new GsonBuilder().setPrettyPrinting().create().toJson(pendingReport));
                done = true; return;
            }
            if (stage == 0) {
                if (player == null) player = server.getPlayerList().getPlayerByName(PLAYER_NAME);
                if (player == null || !allChunksLoaded() || ++warmTicks < 10) return;
                if (sunMode) { setupSun(); return; }
                setupHall();
                rememberPlayer();
                player.setGameMode(GameType.SPECTATOR);
                player.teleportTo(level, 16.5, 252, 4.5, Set.of(), -90.0F, 0.0F, false);
                stage = 1;
                return;
            }
            if (sunMode) { tickSun(); return; }
            var connected = server.getPlayerList().getPlayerByName(PLAYER_NAME);
            if (connected != null) player = connected;
            if (stage == 2 && consumeCommand("rejoin-lit")) { setPhase("rejoin-lit"); stage = 40; return; }
            if (stage == 40 && consumeCommand("edit")) { put(EDIT, Blocks.STONE.defaultBlockState()); stage = 3; return; }
            if (stage == 6 && consumeCommand("moon")) {
                put(MOON, Content.MOON_BLOCK.defaultBlockState()); put(FAR.below(), Blocks.GLOWSTONE.defaultBlockState()); stage = 61; return;
            }
            if (stage == 61 && ElectricLamps.darkness(level.getLightEngine(), FAR) > 15 && !ElectricLamps.state(level).dirty) {
                setPhase("moon-on"); stage = 62; return;
            }
            if (stage == 62 && consumeCommand("rejoin-moon")) { setPhase("rejoin-moon"); stage = 63; return; }
            if (stage == 63 && consumeCommand("moon-off")) { put(MOON, originals.get(MOON)); stage = 64; return; }
            if (stage == 64 && ElectricLamps.darkness(level.getLightEngine(), FAR) == 0) { setPhase("moon-off"); stage = 65; return; }
            if (stage == 1) {
                var component = CopperNetworks.get(level).members.get(LAMP.asLong());
                if (component == null || component.dirty || component.hearts == 0) return;
                if (fixturePulse == null) {
                    fixturePulse = new CopperData.Pulse(HEART.asLong(), level.getGameTime() + 5000, 1000);
                    var network = CopperNetworks.get(level); network.data.pulses.add(fixturePulse);
                    component.pulses.add(fixturePulse); network.active.add(component); network.data.setDirty();
                }
                if (!player.getGameProfile().name().equals(PLAYER_NAME)) return;
                if (level.getBlockState(LAMP).getValue(BlockStateProperties.POWERED)
                        && ElectricLamps.extended(level, FAR) == 149) {
                    // FAR is Manhattan distance 51 from the 200-level source; the detached field is 149.
                    setPhase("on");
                    stage = 2;
                    System.out.println("GV2_LAMP_VISUAL phase=on");
                }
                return;
            }
            if (stage == 2 && consumeCommand("edit")) {
                put(EDIT, Blocks.STONE.defaultBlockState());
                stage = 3;
                return;
            }
            if (stage == 3) {
                if (++editedTicks < 5 || ElectricLamps.extended(level, EDIT) != 0
                        || !ElectricLamps.state(level).notices.isEmpty()) return;
                setPhase("edited");
                stage = 4;
                System.out.println("GV2_LAMP_VISUAL phase=edited");
                return;
            }
            if (stage == 4 && consumeCommand("off")) {
                clearPower();
                put(ROD, level.getBlockState(ROD).setValue(BlockStateProperties.POWERED, false));
                stage = 5;
                return;
            }
            if (stage == 5) {
                if (++offTicks < 5 || level.getBlockState(LAMP).getValue(BlockStateProperties.POWERED)
                        || ElectricLamps.extended(level, FAR) != 0
                        || !ElectricLamps.state(level).notices.isEmpty()) return;
                setPhase("off");
                stage = 6;
                System.out.println("GV2_LAMP_VISUAL phase=off");
                return;
            }
            if (stage == 65 && Files.exists(WORK.resolve("result.json"))) {
                boolean clientPassed = JsonParser.parseString(Files.readString(WORK.resolve("result.json")))
                        .getAsJsonObject().get("passed").getAsBoolean();
                if (!clientPassed) { fail(new IllegalStateException("client visual checks failed")); return; }
                int offLight = ElectricLamps.extended(level, FAR);
                boolean lampOff = !level.getBlockState(LAMP).getValue(BlockStateProperties.POWERED);
                cleanup();
                var report = new LinkedHashMap<String, Object>();
                report.put("passed", cleanupSucceeded && lampOff && offLight == 0);
                report.put("lamp_powered_off", lampOff);
                report.put("source_off_extended_light", offLight);
                report.put("edited_block", EDIT.toShortString());
                report.put("far_block", FAR.toShortString());
                report.put("world_restored", cleanupSucceeded);
                pendingReport = report;
            }
        } catch (Throwable failure) {
            fail(failure);
        }
    }

    private void setupSun() throws Exception {
        rememberPlayer();
        oldDayTime = level.getDefaultClockTime();
        testDay = (Math.floorDiv(oldDayTime, 24_000L) + 3) * 24_000L;
        buildSunRoom();
        player.setGameMode(GameType.CREATIVE);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Content.SUN_BLOCK.asItem()));
        player.teleportTo(level, 9.5, 200.0, 6.4, Set.of(), -42.0F, 37.0F, false);
        setClock(testDay + 18000);
        put(SUN_DISPLAY, Content.SUN_BLOCK.defaultBlockState());
        stage = 90;
    }

    private void tickSun() throws Exception {
        switch (stage) {
            case 90 -> { if (ElectricLamps.skyLight(level.getLightEngine(), SUN_SAMPLE) == 60 && !ElectricLamps.state(level).dirty) {
                setPhase("sun-asset"); stage = 91;
            } }
            case 91 -> { if (consumeCommand("asset-done")) { put(SUN_DISPLAY, Blocks.AIR.defaultBlockState()); stage = 92; } }
            case 92 -> { if (ElectricLamps.skyLight(level.getLightEngine(), SUN_SAMPLE) == 0 && !ElectricLamps.state(level).dirty) {
                setPhase("night-off"); stage = 10; System.out.println("GV2_SUN_VISUAL phase=night-off");
            } }
            case 10 -> { if (consumeCommand("sun-on")) { put(SUN_SOURCE, Content.SUN_BLOCK.defaultBlockState()); stage = 11; } }
            case 11 -> { if (ElectricLamps.skyLight(level.getLightEngine(), SUN_SAMPLE) == 63 && !ElectricLamps.state(level).dirty) {
                setPhase("night-on"); stage = 12; System.out.println("GV2_SUN_VISUAL phase=night-on sky=" + samplePacketSky());
            } }
            case 12 -> { if (consumeCommand("sun-off")) { put(SUN_SOURCE, Blocks.AIR.defaultBlockState()); stage = 13; } }
            case 13 -> { if (ElectricLamps.skyLight(level.getLightEngine(), SUN_SAMPLE) == 0 && !ElectricLamps.state(level).dirty) {
                setClock(testDay + 24_000L + 6000); stage = 14; editedTicks = 0;
            } }
            case 14 -> { if (++editedTicks >= 40) { setPhase("day-off"); stage = 15; System.out.println("GV2_SUN_VISUAL phase=day-off sky=" + samplePacketSky()); } }
            case 15 -> { if (consumeCommand("sun-on")) { put(SUN_SOURCE, Content.SUN_BLOCK.defaultBlockState()); stage = 16; } }
            case 16 -> { if (ElectricLamps.skyLight(level.getLightEngine(), SUN_SAMPLE) == 63 && !ElectricLamps.state(level).dirty) {
                setPhase("day-on"); stage = 17; System.out.println("GV2_SUN_VISUAL phase=day-on sky=" + samplePacketSky());
            } }
            case 17 -> { if (consumeCommand("break-sun")) {
                put(SUN_SOURCE, originals.get(SUN_SOURCE));
                player.setGameMode(GameType.SURVIVAL);
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_PICKAXE));
                player.teleportTo(level, 9.5, 200.0, 6.4, Set.of(), -42.0F, 37.0F, false);
                sunLootBefore = countItem(Content.SUN_BLOCK_ITEM.asItem());
                beehiveBefore = countItem(Blocks.BEEHIVE.asItem());
                put(SUN_DISPLAY, Content.SUN_BLOCK.defaultBlockState());
                setPhase("break-sun"); stage = 18; editedTicks = 0;
            } }
            case 18 -> { if (level.getBlockState(SUN_DISPLAY).isAir()) {
                player.teleportTo(level, 10.3, 200.0, 7.0, Set.of(), player.getYRot(), player.getXRot(), false);
                if (++editedTicks < 20) return;
                sunLootCount = countItem(Content.SUN_BLOCK_ITEM.asItem()) - sunLootBefore
                        + countGroundItem(Content.SUN_BLOCK_ITEM.asItem());
                beehiveLootCount = countItem(Blocks.BEEHIVE.asItem()) - beehiveBefore
                        + countGroundItem(Blocks.BEEHIVE.asItem());
                if (sunLootCount != 1 || beehiveLootCount != 0)
                    throw new AssertionError("SUN break drops: sun=" + sunLootCount + " beehive=" + beehiveLootCount);
                setPhase("sun-broken"); stage = 19;
            } }
            case 19 -> { if (consumeCommand("break-moon")) {
                moonLootBefore = countItem(Content.MOON_BLOCK_ITEM.asItem());
                beehiveBefore = countItem(Blocks.BEEHIVE.asItem());
                player.teleportTo(level, 9.5, 200.0, 6.4, Set.of(), -42.0F, 37.0F, false);
                put(SUN_DISPLAY, Content.MOON_BLOCK.defaultBlockState());
                setPhase("break-moon"); stage = 20; editedTicks = 0;
            } }
            case 20 -> { if (level.getBlockState(SUN_DISPLAY).isAir()) {
                player.teleportTo(level, 10.3, 200.0, 7.0, Set.of(), player.getYRot(), player.getXRot(), false);
                if (++editedTicks < 20) return;
                moonLootCount = countItem(Content.MOON_BLOCK_ITEM.asItem()) - moonLootBefore
                        + countGroundItem(Content.MOON_BLOCK_ITEM.asItem());
                beehiveLootCount += countItem(Blocks.BEEHIVE.asItem()) - beehiveBefore
                        + countGroundItem(Blocks.BEEHIVE.asItem());
                if (moonLootCount != 1 || beehiveLootCount != 0)
                    throw new AssertionError("MOON break drops: moon=" + moonLootCount + " beehive=" + beehiveLootCount);
                setPhase("moon-broken"); stage = 21;
            } }
            case 21 -> { if (consumeCommand("all-mining-captured")) {
                put(SUN_SOURCE, originals.get(SUN_SOURCE)); stage = 22;
            } }
            case 22 -> { if (ElectricLamps.skyLight(level.getLightEngine(), SUN_SAMPLE) == 0
                    && !ElectricLamps.state(level).dirty) {
                boolean clientPassed = JsonParser.parseString(Files.readString(WORK.resolve("result.json")))
                        .getAsJsonObject().get("passed").getAsBoolean();
                done = true; cleanup();
                boolean chunksRestored = newlyForced.stream().noneMatch(level.getForceLoadedChunks()::contains);
                var report = new LinkedHashMap<String, Object>();
                report.put("passed", clientPassed && cleanupSucceeded && chunksRestored
                        && sunLootCount == 1 && moonLootCount == 1 && beehiveLootCount == 0);
                report.put("sun_sky_field_at_sample", 63);
                report.put("sample_packet_sky", samplePacketSky());
                report.put("sun_loot_count", sunLootCount);
                report.put("moon_loot_count", moonLootCount);
                report.put("beehive_loot_count", beehiveLootCount);
                report.put("world_restored", cleanupSucceeded);
                report.put("forced_chunks_restored", chunksRestored);
                Files.writeString(WORK.resolve("server-result.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
            } }
        }
    }

    private void buildSunRoom() {
        // A 7x7 dark room has a narrow, unobstructed shaft 100 blocks above it.
        // The sample is one block off the shaft so it does not receive direct vanilla sky.
        var fixtureCells = new ArrayList<BlockPos>();
        for (int x = 5; x <= 11; x++) for (int z = 5; z <= 11; z++) {
            fixtureCells.add(new BlockPos(x, 199, z)); fixtureCells.add(new BlockPos(x, 204, z));
        }
        for (int y = 200; y <= 203; y++) for (int i = 5; i <= 11; i++) {
            fixtureCells.add(new BlockPos(i, y, 5)); fixtureCells.add(new BlockPos(i, y, 11));
            fixtureCells.add(new BlockPos(5, y, i)); fixtureCells.add(new BlockPos(11, y, i));
        }
        for (int y = 205; y < 300; y++) fixtureCells.add(new BlockPos(8, y, 8));
        fixtureCells.add(SUN_SOURCE); fixtureCells.add(SUN_SAMPLE); fixtureCells.add(SUN_DISPLAY);
        for (BlockPos pos : fixtureCells) {
            if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null)
                throw new IllegalStateException("fixture cell is occupied: " + pos);
        }
        if (!level.getEntitiesOfClass(ItemEntity.class, new AABB(SUN_DISPLAY).inflate(4)).isEmpty())
            throw new IllegalStateException("fixture item-drop area is occupied");
        worldChanged = true;
        for (int x = 5; x <= 11; x++) for (int z = 5; z <= 11; z++) {
            remember(new BlockPos(x, 199, z));
            remember(new BlockPos(x, 204, z));
            put(new BlockPos(x, 199, z), Blocks.BLACKSTONE.defaultBlockState());
            if (x != 8 || z != 8) put(new BlockPos(x, 204, z), Blocks.BLACKSTONE.defaultBlockState());
        }
        for (int y = 200; y <= 203; y++) for (int i = 5; i <= 11; i++) {
            put(new BlockPos(i, y, 5), Blocks.BLACKSTONE.defaultBlockState());
            put(new BlockPos(i, y, 11), Blocks.BLACKSTONE.defaultBlockState());
            put(new BlockPos(5, y, i), Blocks.BLACKSTONE.defaultBlockState());
            put(new BlockPos(11, y, i), Blocks.BLACKSTONE.defaultBlockState());
        }
        for (int y = 205; y < 300; y++) put(new BlockPos(8, y, 8), Blocks.AIR.defaultBlockState());
        remember(SUN_SOURCE); remember(SUN_SAMPLE);
        put(SUN_SOURCE, Blocks.AIR.defaultBlockState());
        put(SUN_SAMPLE, Blocks.AIR.defaultBlockState());
    }

    private void remember(BlockPos pos) { originals.putIfAbsent(pos.immutable(), level.getBlockState(pos)); }

    private int countItem(Item item) {
        int count = 0;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            var stack = player.getInventory().getItem(slot);
            if (stack.is(item)) count += stack.getCount();
        }
        return count;
    }

    private int countGroundItem(Item item) {
        return level.getEntitiesOfClass(ItemEntity.class, new AABB(SUN_DISPLAY).inflate(4)).stream()
                .filter(entity -> entity.getItem().is(item)).mapToInt(entity -> entity.getItem().getCount()).sum();
    }

    private void setClock(long value) {
        level.clockManager().setTotalTicks(clock, value);
        if (player != null) player.connection.send(level.clockManager().createFullSyncPacket());
    }

    private int samplePacketSky() {
        var packet = new net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData(
                new ChunkPos(SUN_SAMPLE.getX() >> 4, SUN_SAMPLE.getZ() >> 4), level.getLightEngine(), null, null);
        return packetValue(packet, true);
    }

    private int samplePacketBlock() {
        var packet = new net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData(
                new ChunkPos(SUN_SAMPLE.getX() >> 4, SUN_SAMPLE.getZ() >> 4), level.getLightEngine(), null, null);
        return packetValue(packet, false);
    }

    private int packetValue(net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData packet, boolean sky) {
        int bit = (SUN_SAMPLE.getY() >> 4) - level.getLightEngine().getMinLightSection();
        var mask = sky ? packet.skyYMask() : packet.blockYMask();
        if (!mask.get(bit)) return 0;
        var updates = sky ? packet.skyUpdates() : packet.blockUpdates();
        int ordinal = mask.get(0, bit).cardinality();
        int cell = ((SUN_SAMPLE.getY() & 15) << 8) | ((SUN_SAMPLE.getZ() & 15) << 4) | (SUN_SAMPLE.getX() & 15);
        return (updates.get(ordinal)[cell >> 1] >>> ((cell & 1) * 4)) & 15;
    }

    private void clearPower() {
        if (fixturePulse == null || level == null) return;
        var network = CopperNetworks.get(level); network.data.pulses.remove(fixturePulse);
        var component = network.members.get(HEART.asLong());
        if (component != null) { component.pulses.remove(fixturePulse); network.active.add(component); }
        network.data.setDirty(); fixturePulse = null;
    }

    private void setupHall() {
        ArrayList<BlockPos> geometry = new ArrayList<>(2200);
        for (int x = 0; x <= 80; x++) for (int z = 0; z <= 9; z++) {
            geometry.add(new BlockPos(x, 250, z));
            geometry.add(new BlockPos(x, 254, z));
        }
        for (int x = 0; x <= 80; x++) for (int y = 251; y <= 253; y++) {
            geometry.add(new BlockPos(x, y, 0));
            geometry.add(new BlockPos(x, y, 9));
        }
        for (int y = 251; y <= 253; y++) for (int z = 0; z <= 9; z++) {
            geometry.add(new BlockPos(0, y, z));
            geometry.add(new BlockPos(80, y, z));
        }
        geometry.add(LAMP); geometry.add(HEART); geometry.add(COPPER); geometry.add(ROD); geometry.add(EDIT);
        for (BlockPos pos : geometry) {
            if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null)
                throw new IllegalStateException("fixture chunk is not loaded: " + pos);
            if (!level.getBlockState(pos).isAir() || level.getBlockEntity(pos) != null)
                throw new IllegalStateException("fixture cell is occupied: " + pos);
            originals.putIfAbsent(pos.immutable(), level.getBlockState(pos));
        }
        worldChanged = true;
        for (int x = 0; x <= 80; x++) for (int z = 0; z <= 9; z++) {
            put(new BlockPos(x, 250, z), Blocks.STONE.defaultBlockState());
            put(new BlockPos(x, 254, z), Blocks.STONE.defaultBlockState());
        }
        for (int x = 0; x <= 80; x++) for (int y = 251; y <= 253; y++) {
            put(new BlockPos(x, y, 0), Blocks.STONE.defaultBlockState());
            put(new BlockPos(x, y, 9), Blocks.STONE.defaultBlockState());
        }
        for (int y = 251; y <= 253; y++) for (int z = 0; z <= 9; z++) {
            put(new BlockPos(0, y, z), Blocks.STONE.defaultBlockState());
            put(new BlockPos(80, y, z), Blocks.STONE.defaultBlockState());
        }
        put(LAMP, Content.ELECTRIC_LAMP.defaultBlockState());
        put(HEART, Content.MECHANISM_HEART.defaultBlockState());
        put(COPPER, Blocks.COPPER_BLOCK.weathering().unaffected().defaultBlockState());
        put(ROD, Blocks.LIGHTNING_ROD.weathering().unaffected().defaultBlockState()
                .setValue(BlockStateProperties.FACING, Direction.WEST)
                .setValue(BlockStateProperties.POWERED, true));
        put(EDIT, Blocks.AIR.defaultBlockState());
        System.out.println("GV2_LAMP_VISUAL hall_prepared");
    }

    private void rememberPlayer() {
        oldPosition = player.position();
        oldLevel = player.level();
        oldYaw = player.getYRot();
        oldPitch = player.getXRot();
        oldGameType = player.gameMode.getGameModeForPlayer();
        oldFlying = player.getAbilities().flying;
        oldDayTime = level.getDefaultClockTime();
        oldInventory.clear();
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++)
            oldInventory.add(player.getInventory().getItem(slot).copy());
    }

    private boolean allChunksLoaded() {
        for (int x = FIRST_CHUNK_X; x <= LAST_CHUNK_X; x++)
            if (level.getChunkSource().getChunkNow(x, CHUNK_Z) == null) return false;
        return true;
    }

    private boolean consumeCommand(String expected) throws Exception {
        Path command = WORK.resolve("command.txt");
        if (!Files.exists(command)) return false;
        String value = Files.readString(command).trim();
        if (!expected.equals(value)) return false;
        Files.deleteIfExists(command);
        return true;
    }

    private void put(BlockPos pos, BlockState state) {
        originals.putIfAbsent(pos.immutable(), level.getBlockState(pos));
        level.setBlock(pos, state, Block.UPDATE_CLIENTS);
    }

    private void setPhase(String value) throws Exception {
        phase = value;
        var phaseData = new LinkedHashMap<String, Object>();
        phaseData.put("phase", value);
        if (sunMode && level != null && !value.equals("waiting")) {
            phaseData.put("sky_field", ElectricLamps.skyLight(level.getLightEngine(), SUN_SAMPLE));
            phaseData.put("packet_sky", samplePacketSky());
            phaseData.put("packet_block", samplePacketBlock());
            phaseData.put("time_of_day", Math.floorMod(level.getDefaultClockTime(), 24000L));
            if (value.equals("sun-asset") || value.equals("break-sun"))
                phaseData.put("display_model", "govnoshevanie2:block/sun_block");
            else if (value.equals("break-moon"))
                phaseData.put("display_model", "govnoshevanie2:block/moon_block");
        }
        Files.writeString(WORK.resolve("phase.json"), new GsonBuilder().create().toJson(phaseData));
    }

    private void fail(Throwable failure) {
        if (done) return;
        done = true;
        System.err.println("GV2_LAMP_VISUAL failed=" + failure);
        try {
            setPhase("failed");
            Files.writeString(WORK.resolve("server-result.json"), new GsonBuilder().setPrettyPrinting().create()
                    .toJson(Map.of("passed", false, "error", failure.toString(), "stage", stage)));
        } catch (Exception writeFailure) { failure.addSuppressed(writeFailure); }
        cleanup();
    }

    private void cleanup() {
        if (cleaned) return;
        cleaned = true;
        boolean restored = true;
        try {
            clearPower();
            if (sunMode) setClock(oldDayTime);
            if (player != null && player.isAlive() && oldPosition != null) {
                player.teleportTo(oldLevel, oldPosition.x, oldPosition.y, oldPosition.z,
                        Set.of(), oldYaw, oldPitch, false);
                if (oldGameType != null) player.setGameMode(oldGameType);
                player.getAbilities().flying = oldFlying;
                if (sunMode && !oldInventory.isEmpty()) for (int slot = 0; slot < oldInventory.size(); slot++)
                    player.getInventory().setItem(slot, oldInventory.get(slot));
                player.onUpdateAbilities();
            }
            if (sunMode) for (var item : level.getEntitiesOfClass(ItemEntity.class, new AABB(SUN_DISPLAY).inflate(4)))
                item.discard();
            if (worldChanged) for (var entry : originals.entrySet()) {
                BlockPos pos = entry.getKey();
                if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null)
                    level.setBlock(pos, entry.getValue(), Block.UPDATE_ALL);
            }
            worldChanged = false;
        } catch (Throwable failure) {
            restored = false;
            System.err.println("GV2_LAMP_VISUAL cleanup_failed=" + failure);
        } finally {
            for (long key : newlyForced) level.setChunkForced(ChunkPos.getX(key), ChunkPos.getZ(key), false);
            System.out.println("GV2_LAMP_VISUAL cleaned");
        }
        cleanupSucceeded = restored;
    }
}
