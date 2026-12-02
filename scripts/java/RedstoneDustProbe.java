package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ComparatorBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Bounded server-only probe for Redstone Wire receiving copper-network signal. */
public final class RedstoneDustProbe implements ModInitializer {
    private static final int X = -552, Y = 250, Z = 485;
    private static final Path RESULT = Path.of(System.getProperty(
            "gv2.redstoneDustResult", "../.tools/redstone-dust-result.json"));

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            boolean[] started = {false};
            ServerTickEvents.END_SERVER_TICK.register(current -> {
                boolean ready = Boolean.getBoolean("gv2.redstoneDustProbe")
                        || Files.exists(Path.of("../.tools/copper-multiheart-result.json"));
                if (!started[0] && current == server && ready) {
                    started[0] = true;
                    new Session(server).start();
                }
            });
        });
    }

    private static final class Session {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
        private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
        private CopperNetworks.Network network;
        private List<CopperData.Pulse> oldPulses = List.of();
        private MechanismMiner.State oldMiner;
        private boolean wasForced, written, pulseStarted, done;
        private int ticks;
        private long pulseStart;

        Session(MinecraftServer server) { this.server = server; level = server.overworld(); }
        void start() {
            wasForced = level.getForceLoadedChunks().contains(chunkKey());
            if (!wasForced) level.setChunkForced(X >> 4, Z >> 4, true);
            ServerTickEvents.END_LEVEL_TICK.register(this::tick);
            ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
                if (stopping == server && !done) { failures.add("server stopped before probe completed"); finish(); }
            });
            System.out.println("GV2_REDSTONE_DUST waiting for fixture chunk");
        }

        private void tick(ServerLevel ticking) {
            if (done || ticking != level) return;
            if (++ticks > 200) { failures.add("probe timeout"); finish(); return; }
            try {
                if (level.getChunkSource().getChunkNow(X >> 4, Z >> 4) == null) return;
                if (!written) { prepare(); return; }
                settle();
                if (!pulseStarted) {
                    var component = network.members.get(heart().asLong());
                    require(component != null && component.endpoints.containsKey(heartDust().asLong())
                                    && component.endpoints.containsKey(coreDust().asLong())
                                    && component.endpoints.containsKey(wireDust().asLong())
                                    && component.endpoints.containsKey(comparator().asLong()),
                            "redstone dust and the native comparator are cached as component endpoints");
                    require(CopperNetworks.voltage(level, copper()) == 0 && dustPower(heartDust()) == 0
                                    && dustPower(coreDust()) == 0 && dustPower(wireDust()) == 0,
                            "conductors and adjacent dust start unpowered");
                    require(comparatorOutput() == 0,
                            "native comparator reads zero from an unpowered mechanism heart");
                    int[][] analogCases = {{0, 0}, {25, 0}, {50, 0}, {100, 1}, {500, 7},
                            {999, 14}, {1000, 15}, {2000, 15}};
                    for (int[] test : analogCases)
                        require(CopperNetworks.comparatorOutput(test[0]) == test[1],
                                "mechanical comparator scaling " + test[0] + " to " + test[1]);
                    network.pulse(lodestone());
                    var pulse = component.pulses.getLast();
                    var poweredPulse = new CopperData.Pulse(pulse.anchor(), pulse.until() + 15, 1000);
                    component.pulses.set(component.pulses.size() - 1, poweredPulse);
                    network.data.pulses.set(network.data.pulses.size() - 1, poweredPulse);
                    network.data.setDirty();
                    pulseStart = level.getGameTime();
                    pulseStarted = true;
                    return;
                }
                long age = level.getGameTime() - pulseStart;
                if (age >= 1 && age <= 4) {
                    int heartVoltage = CopperNetworks.voltage(level, heart());
                    int coreVoltage = CopperNetworks.voltage(level, core());
                    int copperVoltage = CopperNetworks.voltage(level, copper());
                    int conveyorVoltage = CopperNetworks.voltage(level, conveyor());
                    var component = network.members.get(heart().asLong());
                    require(heartVoltage == 1000 && coreVoltage == 1000 && copperVoltage == 1000 && conveyorVoltage == 1000,
                            "mechanical and copper conductors stay energized during pulse tick " + age
                                    + "; voltage=" + heartVoltage + "," + coreVoltage + "," + copperVoltage + "," + conveyorVoltage
                                    + " dirty=" + (component == null ? "no-component" : component.dirty)
                                    + " hearts=" + (component == null ? 0 : component.hearts)
                                    + " pulses=" + (component == null ? 0 : component.pulses.size()));
                    require(CopperNetworks.signal(level, heart(), Direction.EAST) == -1
                                    && CopperNetworks.signal(level, core(), Direction.WEST) == -1
                                    && CopperNetworks.signal(level, conveyor(), Direction.UP) == -1
                                    && CopperNetworks.signal(level, wire(), Direction.NORTH) == 15,
                            "mechanical members do not emit redstone; vanilla copper still emits 15");
                    var customConductors = List.of(Content.MECHANISM_HEART.defaultBlockState(),
                            Content.MINER_CORE.defaultBlockState(), Content.LIVING_DRILL.defaultBlockState(),
                            Content.MECHANICAL_CONVEYOR.defaultBlockState(), Content.CIRCULAR_SAW.defaultBlockState(),
                            Content.STEEL_FURNACE.defaultBlockState(), Content.CARTOGRAPHIC_SCANNER.defaultBlockState(),
                            Content.LASER_EXCHANGER.defaultBlockState());
                    require(customConductors.stream().noneMatch(CopperContacts::isRedstoneSource),
                            "all custom mechanical conductors fail the redstone-source predicate");
                    require(!level.hasNeighborSignal(crafter())
                                    && !level.getBlockState(crafter()).getValue(BlockStateProperties.TRIGGERED),
                            "native crafter above a powered mechanical conveyor remains untriggered");
                    if (age >= 3)
                        require(comparatorOutput() == 15,
                                "native comparator reads 15 from a powered mechanical heart");
                    int heartPower = dustPower(heartDust()), corePower = dustPower(coreDust()), wirePower = dustPower(wireDust());
                    int sourceSignal = level.getSignal(core(), Direction.WEST);
                    int bestNeighbor = level.getBestNeighborSignal(coreDust());
                    int autoHeartPower = heartPower, autoCorePower = corePower, autoWirePower = wirePower;
                    if (heartPower != 0 || corePower != 0 || wirePower != 15) {
                        for (BlockPos dust : List.of(heartDust(), coreDust(), wireDust())) {
                            level.neighborChanged(dust, Blocks.REDSTONE_WIRE, null);
                            level.updateNeighborsAt(dust, Blocks.REDSTONE_WIRE);
                        }
                        heartPower = dustPower(heartDust()); corePower = dustPower(coreDust()); wirePower = dustPower(wireDust());
                    }
                    require(autoHeartPower == 0 && autoCorePower == 0 && autoWirePower == 15,
                            "only vanilla copper powers adjacent dust during pulse tick " + age
                                    + "; automatic=" + autoHeartPower + "," + autoCorePower + "," + autoWirePower
                                    + " manual=" + heartPower + "," + corePower + "," + wirePower
                                    + " sourceSignal=" + sourceSignal + " bestNeighbor=" + bestNeighbor
                                    + " componentEndpoints=" + network.members.get(heart().asLong()).endpoints.size());
                    require(!level.getBlockState(copperDoor()).getValue(BlockStateProperties.OPEN)
                                    && !level.getBlockState(copperTrapdoor()).getValue(BlockStateProperties.OPEN),
                            "copper actuators remain closed during dust-powered pulse tick " + age);
                    boolean torchLit = level.getBlockState(torch()).getValue(BlockStateProperties.LIT);
                    require(age == 2 || torchLit == (age < 3),
                            "torch follows native two-tick response during pulse age " + age + "; lit=" + torchLit);
                } else if (age == 5) {
                    setFixturePulsePower(500);
                    require(CopperNetworks.voltage(level, copper()) == 1000,
                            "mechanical network retains its 1000-unit pulse until next network tick");
                    require(!level.getBlockState(copperDoor()).getValue(BlockStateProperties.OPEN)
                                    && !level.getBlockState(copperTrapdoor()).getValue(BlockStateProperties.OPEN)
                                    && !level.getBlockState(torch()).getValue(BlockStateProperties.LIT),
                            "redstone actuators and torch stay in their powered state before the next network tick");
                } else if (age == 8) {
                    require(CopperNetworks.voltage(level, copper()) == 500 && comparatorOutput() == 7,
                            "native comparator changes from 15 to 7 while network remains powered");
                    require(dustPower(heartDust()) == 0 && dustPower(coreDust()) == 0
                                    && dustPower(wireDust()) == 15,
                            "mechanical blocks still emit no redstone while analog output changes");
                } else if (age == 20) {
                    require(CopperNetworks.voltage(level, copper()) == 0
                                    && dustPower(heartDust()) == 0 && dustPower(coreDust()) == 0
                                    && dustPower(wireDust()) == 0
                                    && level.getSignal(heart(), Direction.EAST) == 0
                                    && level.getSignal(core(), Direction.WEST) == 0
                                    && level.getSignal(wire(), Direction.NORTH) == 0,
                            "dust and copper conductors turn off when twenty-tick pulse expires");
                    require(!level.getBlockState(copperDoor()).getValue(BlockStateProperties.OPEN)
                                    && !level.getBlockState(copperTrapdoor()).getValue(BlockStateProperties.OPEN)
                                    && !level.getBlockState(torch()).getValue(BlockStateProperties.LIT),
                            "copper actuators stay closed and torch awaits its native relight tick");
                } else if (age == 22) {
                    require(comparatorOutput() == 0,
                            "native comparator returns to zero after the mechanism pulse ends");
                } else if (age == 23) {
                    require(level.getBlockState(torch()).getValue(BlockStateProperties.LIT),
                            "redstone torch relights after the native two-tick delay");
                    finish();
                }
            } catch (Throwable error) {
                failures.add(error.getClass().getSimpleName() + ": " + error.getMessage()); finish();
            }
        }

        private void prepare() {
            network = CopperNetworks.get(level);
            if (network == null) throw new IllegalStateException("CopperNetworks not initialized");
            oldPulses = List.copyOf(network.data.pulses);
            oldMiner = network.data.miners.get(core().asLong());
            for (BlockPos pos : fixture()) {
                if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null)
                    throw new IllegalStateException("fixture chunk unloaded at " + pos);
                if (network.data.nodes.containsKey(pos.asLong()) || network.data.terminals.containsKey(pos.asLong()))
                    throw new IllegalStateException("stale copper data at " + pos);
                BlockState original = level.getBlockState(pos);
                if (!original.isAir() || level.getBlockEntity(pos) != null)
                    throw new IllegalStateException("fixture occupied at " + pos + " = " + original);
                originals.put(pos.immutable(), original);
            }
            BlockState copper = Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState();
            level.setBlock(heart(), Content.MECHANISM_HEART.defaultBlockState(), 3);
            level.setBlock(copper(), copper, 3);
            level.setBlock(core(), Content.MINER_CORE.defaultBlockState(), 3);
            // This probe tests electrical outputs, not excavation of terrain below it.
            network.data.miners.put(core().asLong(), new MechanismMiner.State(Integer.MAX_VALUE,
                    -1, Long.MAX_VALUE, java.util.Optional.empty(), java.util.Optional.empty()));
            level.setBlock(wire(), copper, 3);
            level.setBlock(conveyor(), Content.MECHANICAL_CONVEYOR.defaultBlockState()
                    .setValue(BlockStateProperties.FACING, Direction.EAST), 3);
            level.setBlock(crafter(), Blocks.CRAFTER.defaultBlockState(), 3);
            level.setBlock(comparator().below(), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(comparator(), Blocks.COMPARATOR.defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH), 3);
            level.setBlock(lodestone(), Blocks.LODESTONE.defaultBlockState(), 3);
            for (BlockPos support : List.of(heartDust().below(), coreDust().below(), wireDust().below()))
                level.setBlock(support, Blocks.STONE.defaultBlockState(), 3);
            BlockState dust = Blocks.REDSTONE_WIRE.defaultBlockState();
            level.setBlock(heartDust(), dust, 3);
            level.setBlock(coreDust(), dust, 3);
            level.setBlock(wireDust(), dust, 3);
            level.setBlock(copperDoor(), Blocks.COPPER_DOOR.weathering().unaffected().defaultBlockState()
                    .setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER), 3);
            level.setBlock(copperDoor().above(), Blocks.COPPER_DOOR.weathering().unaffected().defaultBlockState()
                    .setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER), 3);
            level.setBlock(copperTrapdoor(), Blocks.COPPER_TRAPDOOR.weathering().unaffected().defaultBlockState(), 3);
            level.setBlock(copperDoor().below(), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(torch(), Blocks.REDSTONE_TORCH.defaultBlockState(), 3);
            written = true;
        }

        private void settle() {
            for (int i = 0; i < 12 && (network.rebuild != null || !network.seeds.isEmpty()); i++) network.tick();
        }
        private int dustPower(BlockPos pos) {
            return level.getBlockState(pos).getValue(BlockStateProperties.POWER);
        }
        private int comparatorOutput() {
            var entity = level.getBlockEntity(comparator());
            if (!(entity instanceof ComparatorBlockEntity comparatorEntity))
                throw new IllegalStateException("native comparator block entity missing");
            return comparatorEntity.getOutputSignal();
        }
        private void setFixturePulsePower(int power) {
            var component = network.members.get(heart().asLong());
            var pulse = component.pulses.getLast();
            var replacement = new CopperData.Pulse(pulse.anchor(), pulse.until(), power);
            component.pulses.set(component.pulses.size() - 1, replacement);
            network.data.pulses.set(network.data.pulses.size() - 1, replacement);
            network.data.setDirty();
        }
        private void require(boolean condition, String check) {
            if (!condition) throw new AssertionError(check);
            checks.add(check);
        }
        private void finish() {
            if (done) return;
            done = true;
            if (written) for (var entry : originals.entrySet())
                if (level.getChunkSource().getChunkNow(entry.getKey().getX() >> 4, entry.getKey().getZ() >> 4) != null)
                    level.setBlock(entry.getKey(), entry.getValue(), 3);
            if (network != null) {
                var fixtureKeys = new java.util.HashSet<Long>();
                for (BlockPos pos : fixture()) fixtureKeys.add(pos.asLong());
                network.data.pulses.clear(); network.data.pulses.addAll(oldPulses);
                network.data.miners.remove(core().asLong());
                if (oldMiner != null) network.data.miners.put(core().asLong(), oldMiner);
                for (var component : network.components)
                    component.pulses.removeIf(pulse -> fixtureKeys.contains(pulse.anchor()));
                network.data.setDirty();
                for (int i = 0; i < 12; i++) network.tick();
            }
            if (!wasForced) level.setChunkForced(X >> 4, Z >> 4, false);
            JsonObject result = new JsonObject();
            result.addProperty("status", failures.isEmpty() ? "PASS" : "FAIL");
            result.add("checks", new Gson().toJsonTree(checks));
            result.add("failures", new Gson().toJsonTree(failures));
            try { Files.writeString(RESULT, result.toString()); }
            catch (Exception error) { failures.add("result write: " + error); }
            System.out.println("GV2_REDSTONE_DUST " + result);
        }
        private long chunkKey() { return new ChunkPos(X >> 4, Z >> 4).pack(); }
        private BlockPos heart() { return new BlockPos(X, Y, Z); }
        private BlockPos copper() { return new BlockPos(X, Y, Z + 1); }
        private BlockPos core() { return new BlockPos(X, Y, Z + 2); }
        private BlockPos wire() { return new BlockPos(X, Y, Z + 3); }
        private BlockPos conveyor() { return wire().above(); }
        private BlockPos crafter() { return conveyor().above(); }
        private BlockPos comparator() { return heart().north(); }
        private BlockPos lodestone() { return new BlockPos(X - 1, Y, Z + 1); }
        private BlockPos heartDust() { return heart().west(); }
        private BlockPos coreDust() { return core().east(); }
        private BlockPos wireDust() { return wire().south(); }
        private BlockPos copperDoor() { return heart().east(); }
        private BlockPos copperTrapdoor() { return wire().west(); }
        private BlockPos torch() { return new BlockPos(X, Y + 1, Z + 1); }
        private List<BlockPos> fixture() {
            var positions = new ArrayList<BlockPos>();
            positions.addAll(List.of(heart(), copper(), core(), wire(), conveyor(), crafter(), comparator(), lodestone(), heartDust(),
                    coreDust(), wireDust(), copperDoor(), copperDoor().above(), copperTrapdoor(), torch()));
            positions.add(heartDust().below()); positions.add(coreDust().below()); positions.add(wireDust().below());
            positions.add(copperDoor().below());
            positions.add(comparator().below());
            return positions.stream().distinct().toList();
        }
    }
}
