package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Bounded dev-only checks for the native copper network and miner integration. */
public final class CopperNetworkChecks {
    private static final int Y = 250;
    private static final BlockPos HEART = new BlockPos(-600, Y, 474);
    private static final BlockPos CORE = new BlockPos(-600, Y, 485);
    private static final BlockPos ROD = new BlockPos(-602, Y, 481);
    private static final BlockPos NEAR_CHEST = new BlockPos(-599, Y, 484);
    private static final BlockPos FAR_CHEST = new BlockPos(-603, Y, 480);
    private static final BlockPos LAMP = new BlockPos(-601, Y, 482);
    private static final BlockPos REPEATER = new BlockPos(-599, Y, 482);
    private static final BlockPos LODESTONE = new BlockPos(-601, Y, 479);
    private static final BlockPos CUT_WIRE = new BlockPos(-600, Y, 480);
    private static final BlockPos TARGET = CORE.below();
    private static final BlockPos WIRE_QUERY = new BlockPos(-600, Y, 483);
    private static final List<String> CHECKS = new ArrayList<>();

    private CopperNetworkChecks() {}

    public static void run(ServerLevel level, FakePlayer actor) throws Exception {
        String status = "FAIL";
        var written = fixturePositions();
        var original = new LinkedHashMap<BlockPos, BlockState>();
        var originalEntities = new LinkedHashSet<UUID>();
        var network = CopperNetworks.get(level);
        if (network == null) throw new IllegalStateException("CopperNetworks has not initialized this world");
        var data = network.data;
        var oldMiner = data.miners.get(CORE.asLong());
        var oldPulses = List.copyOf(data.pulses);
        AABB fullChunkBounds = fullChunkBounds(level);
        Set<Long> fixtureKeys = new LinkedHashSet<>();
        for (BlockPos pos : written) fixtureKeys.add(pos.asLong());

        try {
            checkShockContactGeometry();
            requireFixtureLoaded(level, written);
            for (Entity entity : level.getEntitiesOfClass(Entity.class, fullChunkBounds,
                    candidate -> !candidate.isRemoved() && candidate != actor)) {
                throw new IllegalStateException("probe chunks contain a real entity: " + entity.getType());
            }
            originalEntities.addAll(level.getEntitiesOfClass(Entity.class, fullChunkBounds).stream()
                    .map(Entity::getUUID).toList());
            for (BlockPos pos : written) {
                if (data.nodes.containsKey(pos.asLong()) || data.terminals.containsKey(pos.asLong())) {
                    throw new IllegalStateException("stale copper data occupies fixture position: " + pos);
                }
                BlockState state = level.getBlockState(pos);
                if (!state.isAir() || level.getBlockEntity(pos) != null) {
                    throw new IllegalStateException("fixture position is occupied: " + pos + " = " + state);
                }
                original.put(pos.immutable(), state);
            }
            for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
                BlockPos scan = CORE.below().offset(dx, 0, dz);
                requireChunkLoaded(level, scan);
                if (!level.getBlockState(scan).isAir()) throw new IllegalStateException("miner scan layer is occupied: " + scan);
                original.putIfAbsent(scan.immutable(), level.getBlockState(scan));
            }

            level.setBlock(HEART, Content.MECHANISM_HEART.defaultBlockState(), 3);
            BlockState copper = Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState();
            for (int z = 475; z <= 484; z++) level.setBlock(new BlockPos(-600, Y, z), copper, 3);
            level.setBlock(new BlockPos(-601, Y, 480), copper, 3);
            level.setBlock(new BlockPos(-602, Y, 480), copper, 3);
            level.setBlock(new BlockPos(-601, Y, 481), copper, 3);
            level.setBlock(new BlockPos(-601, Y, 482), Blocks.REDSTONE_LAMP.defaultBlockState(), 3);
            level.setBlock(REPEATER, Blocks.REPEATER.defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST), 3);
            level.setBlock(LODESTONE, Blocks.LODESTONE.defaultBlockState(), 3);
            level.setBlock(ROD, Blocks.LIGHTNING_ROD.waxed().unaffected().defaultBlockState(), 3);
            level.setBlock(CORE, Content.MINER_CORE.defaultBlockState(), 3);
            level.setBlock(NEAR_CHEST, Blocks.CHEST.defaultBlockState(), 3);
            level.setBlock(FAR_CHEST, Blocks.CHEST.defaultBlockState(), 3);
            CopperNetworks.setMinerOwner(level, CORE, actor.getGameProfile());

            for (int i = 0; i < 8 && CopperNetworks.signal(level, WIRE_QUERY) < 0; i++) network.tick();
            require(CopperNetworks.signal(level, WIRE_QUERY) == 0,
                    "six-face copper network connects across z=479/480 with no source");
            require(CopperNetworks.signal(level, new BlockPos(-600, Y, 478)) == 0,
                    "heart and copper path remain one native network");

            BlockState poweredRod = Blocks.LIGHTNING_ROD.waxed().unaffected().defaultBlockState()
                    .setValue(BlockStateProperties.POWERED, true);
            level.setBlock(ROD, poweredRod, 3);
            network.tick();
            require(CopperNetworks.voltage(level, WIRE_QUERY) == 1000,
                    "powered lightning rod supplies 1000 points");
            require(level.getSignal(WIRE_QUERY, Direction.UP) == 15
                            && level.hasNeighborSignal(LAMP) && level.hasNeighborSignal(REPEATER),
                    "native signal getters power a lamp and repeater input");

            // Cut a single node across the chunk seam; the core side loses the heart signal.
            level.setBlock(CUT_WIRE, Blocks.AIR.defaultBlockState(), 3);
            for (int i = 0; i < 8 && CopperNetworks.signal(level, WIRE_QUERY) >= 0; i++) network.tick();
            require(CopperNetworks.signal(level, WIRE_QUERY) == -1 && CopperNetworks.voltage(level, WIRE_QUERY) == 0,
                    "removing the seam wire splits the heart circuit");
            level.setBlock(CUT_WIRE, copper, 3);
            for (int i = 0; i < 8 && CopperNetworks.signal(level, WIRE_QUERY) < 0; i++) network.tick();
            level.setBlock(ROD, poweredRod, 3);
            network.tick();
            require(CopperNetworks.voltage(level, WIRE_QUERY) == 1000,
                    "restoring the seam wire rejoins the circuit");

            level.setBlock(TARGET, Blocks.STONE.defaultBlockState(), 3);
            data.miners.put(CORE.asLong(), MechanismMiner.State.owned(actor.getGameProfile()));
            network.tick();
            var miner = data.miners.get(CORE.asLong());
            Container near = HopperBlockEntity.getContainerAt(level, NEAR_CHEST);
            Container far = HopperBlockEntity.getContainerAt(level, FAR_CHEST);
            require(level.getBlockState(TARGET).is(Blocks.STONE) && count(near, Items.COBBLESTONE) == 0,
                    "first paid tick preserves a partially mined stone block");
            for (int tick = 1; tick < 6; tick++) {
                // This synchronous fixture represents separate ticks without changing world time.
                data.miners.put(CORE.asLong(), new MechanismMiner.State(miner.cursor(), -1, 0,
                        java.util.Optional.of(actor.getGameProfile().id()), java.util.Optional.of(actor.getGameProfile().name())));
                network.tick();
                miner = data.miners.get(CORE.asLong());
            }
            require(level.getBlockState(TARGET).isAir() && count(near, Items.COBBLESTONE) == 1
                            && count(far, Items.COBBLESTONE) == 0,
                    "six diamond-tool ticks break stone and route its drop to the nearest chest");
            require(miner != null && miner.lastGameTick() == level.getGameTime() && miner.cursor() > 0
                            && CopperNetworks.voltage(level, WIRE_QUERY) == 950,
                    "each productive network tick consumes 50 and stores the current world tick cursor");

            var encoded = MechanismMiner.CODEC.encodeStart(NbtOps.INSTANCE, miner).getOrThrow();
            var decoded = MechanismMiner.CODEC.parse(NbtOps.INSTANCE, encoded).getOrThrow();
            require(decoded.cursor() == miner.cursor() && decoded.lastGameTick() == miner.lastGameTick()
                            && decoded.ownerId().equals(actor.getGameProfile().id()),
                    "miner cursor, world tick and owner survive codec round trip");
            var dataEncoded = CopperData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow();
            var dataDecoded = CopperData.CODEC.parse(NbtOps.INSTANCE, dataEncoded).getOrThrow();
            require(dataDecoded.miners.get(CORE.asLong()) != null,
                    "copper SavedData codec contains the miner state");

            // Two native network pulses each contribute 25 in this same level tick.
            level.setBlock(ROD, Blocks.LIGHTNING_ROD.waxed().unaffected().defaultBlockState(), 3);
            network.tick();
            level.setBlock(TARGET, Blocks.STONE.defaultBlockState(), 3);
            data.miners.remove(CORE.asLong());
            network.pulse(LODESTONE);
            network.tick();
            require(CopperNetworks.voltage(level, WIRE_QUERY) == 25 && level.getBlockState(TARGET).is(Blocks.STONE),
                    "one 25-point pulse cannot mine or preserve energy into an earlier tick");
            network.pulse(LODESTONE);
            network.tick();
            require(CopperNetworks.voltage(level, WIRE_QUERY) == 0 && level.getBlockState(TARGET).is(Blocks.STONE)
                            && count(near, Items.COBBLESTONE) == 1,
                    "two same-tick pulses provide exactly one paid diamond-tool tick");
            status = "PASS";
        } finally {
            for (BlockPos pos : List.of(NEAR_CHEST, FAR_CHEST)) clearContainer(level, pos);
            for (BlockPos pos : written) {
                BlockState state = original.get(pos);
                if (state != null && !level.getBlockState(pos).equals(state)) level.setBlock(pos, state, 3);
            }
            for (Entity entity : level.getEntitiesOfClass(Entity.class, fullChunkBounds(level), e ->
                    !originalEntities.contains(e.getUUID()) && (e instanceof ItemEntity || e instanceof ExperienceOrb))) {
                entity.discard();
            }
            data.miners.remove(CORE.asLong());
            if (oldMiner != null) data.miners.put(CORE.asLong(), oldMiner);
            data.pulses.clear();
            data.pulses.addAll(oldPulses);
            for (var component : network.components) component.pulses.removeIf(pulse -> fixtureKeys.contains(pulse.anchor()));
            data.setDirty();
            for (int i = 0; i < 12; i++) network.tick();
            writeResult(status);
        }
    }

    private static List<BlockPos> fixturePositions() {
        var positions = new LinkedHashSet<BlockPos>();
        positions.add(HEART);
        for (int z = 475; z <= 484; z++) positions.add(new BlockPos(-600, Y, z));
        positions.addAll(List.of(new BlockPos(-601, Y, 480), new BlockPos(-602, Y, 480),
                new BlockPos(-601, Y, 481), LAMP, REPEATER, LODESTONE, ROD, CORE,
                NEAR_CHEST, FAR_CHEST, TARGET));
        return List.copyOf(positions);
    }

    private static void requireChunkLoaded(ServerLevel level, BlockPos pos) {
        if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) {
            throw new IllegalStateException("fixture chunk is not already loaded: " + pos);
        }
    }

    private static void requireFixtureLoaded(ServerLevel level, List<BlockPos> positions) {
        for (BlockPos pos : positions) requireChunkLoaded(level, pos);
    }

    private static AABB fullChunkBounds(ServerLevel level) {
        return new AABB(-608, Y - 4, 464, -592, Y + 5, 496);
    }

    private static int count(Container container, net.minecraft.world.item.Item item) {
        if (container == null) return 0;
        int result = 0;
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (stack.is(item)) result += stack.getCount();
        }
        return result;
    }

    private static void clearContainer(ServerLevel level, BlockPos pos) {
        if (HopperBlockEntity.getContainerAt(level, pos) instanceof ChestBlockEntity chest) {
            for (int slot = 0; slot < chest.getContainerSize(); slot++) chest.setItem(slot, ItemStack.EMPTY);
            chest.setChanged();
        } else if (HopperBlockEntity.getContainerAt(level, pos) instanceof Container container) {
            for (int slot = 0; slot < container.getContainerSize(); slot++) container.setItem(slot, ItemStack.EMPTY);
            container.setChanged();
        }
    }

    private static void require(boolean passed, String name) {
        if (!passed) throw new AssertionError(name);
        CHECKS.add(name);
    }

    private static void checkShockContactGeometry() {
        BlockState chiseled = Blocks.CHISELED_COPPER.weathering().unaffected().defaultBlockState();
        require(CopperContacts.touches(chiseled, 0, 0, 0,
                        new AABB(.2, 1, .2, .8, 2.8, .8)),
                "standing on chiseled copper keeps top-face shock contact");
        BlockState copper = Blocks.COPPER_BLOCK.weathering().unaffected().defaultBlockState();
        require(!CopperContacts.touches(copper, 0, 0, 0,
                        new AABB(1, .2, 1, 1.4, 1.8, 1.4)),
                "edge-only or diagonal copper contact does not shock");
        require(!CopperContacts.touches(copper, 0, 0, 0,
                        new AABB(1 - 1.0e-12, .2, 1 - 1.0e-12, 1.4, 1.8, 1.4)),
                "floating-point edge penetration is not positive contact area");
        require(CopperContacts.touches(copper, 0, 0, 0,
                        new AABB(1, .2, .2, 1.6, 1.8, .8)),
                "real side-face copper contact still shocks");
        BlockState waxed = Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState();
        require(CopperContacts.isInsulated(waxed)
                        && CopperContacts.touches(waxed, 0, 0, 0, new AABB(.2, 1, .2, .8, 2.8, .8)),
                "waxed copper contact remains insulated from shock");
    }


    private static void writeResult(String status) throws Exception {
        JsonObject result = new JsonObject();
        result.addProperty("status", status);
        result.add("checks", new Gson().toJsonTree(CHECKS));
        Files.writeString(Path.of("../.tools/copper-network-checks.json"), result.toString());
        System.out.println("GV2_COPPER_NETWORK_CHECKS " + result);
        CHECKS.clear();
    }
}
