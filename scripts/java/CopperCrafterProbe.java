package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.DirectionalPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CrafterBlock;
import net.minecraft.world.level.block.WeatheringCopperCollection;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** Native placement, pulsed circuitry, strong-power relay and preserved conveyor template regression. */
public final class CopperCrafterProbe implements ModInitializer {
    private static final BlockPos AUTO = new BlockPos(280, 300, 280), CASE = new BlockPos(276, 300, 275);
    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final List<String> checks = new ArrayList<>();
    private ServerLevel level;
    private CopperNetworks.Network network;
    private boolean done, forced, owned;
    private int age, stage, clock, variantChecks;
    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || ++age < 40) return;
            try {
                level = server.overworld();
                if (stage == 0) {
                    if (!level.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(17, 17))) {
                        level.setChunkForced(17, 17, true); forced = true;
                    }
                    level.getChunk(17, 17);
                    for (Direction direction : Direction.values()) {
                        remember(CASE.relative(direction)); remember(CASE.relative(direction, 2));
                    }
                    for (BlockPos pos : List.of(CASE, CASE.east().above(), AUTO, AUTO.east(), AUTO.east(2), AUTO.east(2).north(), AUTO.east().south())) remember(pos);
                    owned = true;
                    put(AUTO, Blocks.CRAFTER.defaultBlockState()); template(AUTO);
                    put(AUTO.east(), Blocks.COPPER_BLOCK.weathering().unaffected().defaultBlockState());
                    put(AUTO.east(2), Content.MECHANISM_HEART.defaultBlockState());
                    put(AUTO.east(2).north(), Blocks.LODESTONE.defaultBlockState());
                    network = CopperNetworks.get(level);
                    stage = 1; clock = 0;
                } else if (stage == 1) {
                    if (++clock < 15) return;
                    checkVariants();
                    checks.add("all copper families, oxidation/wax variants and six input faces: " + variantChecks);
                    stage = 2; clock = 0;
                } else if (stage == 2) {
                    if (clock % 10 == 0) network.pulse(AUTO.east(2).north());
                    if (clock == 16) put(AUTO.east().south(), Blocks.CUT_COPPER.weathering().unaffected().defaultBlockState());
                    if (clock == 26) put(AUTO.east().south(), Blocks.AIR.defaultBlockState());
                    require(!level.getBlockState(AUTO).getValue(CrafterBlock.TRIGGERED), "copper pulse triggered native crafting");
                    require(crafter(AUTO).getItem(0).getCount() == 1, "copper pulse consumed recipe template");
                    if (CopperNetworks.voltage(level, AUTO.east()) > 0)
                        require(level.hasNeighborSignal(AUTO), "crafter scope leaked into unrelated native power queries");
                    if (++clock < 45) return;
                    checks.add("repeated five-tick copper pulses and circuit rebuild preserve the last ingredient");
                    int before = outputCount();
                    int inserted = MachineInventory.insertCrafter(crafter(AUTO), new ItemStack(Items.OAK_LOG, 5), level, Direction.EAST);
                    require(inserted == 5 && crafter(AUTO).getItem(0).getCount() == 1 && outputCount() == before + 20,
                            "conveyor crafting no longer retains its template");
                    checks.add("conveyor batch crafting still works and preserves one sample");
                    resetCase();
                    put(CASE, Blocks.CRAFTER.defaultBlockState()); template(CASE);
                    put(CASE.east(), Blocks.STONE.defaultBlockState());
                    put(CASE.east().above(), Blocks.HEAVY_WEIGHTED_PRESSURE_PLATE.defaultBlockState()
                            .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWER, 15));
                    level.updateNeighborsAt(CASE.east(), Blocks.STONE);
                    require(level.getBlockState(CASE).getValue(CrafterBlock.TRIGGERED), "ordinary strong redstone relay was blocked");
                    stage = 3; clock = 0;
                } else if (stage == 3 && ++clock >= 8) {
                    require(crafter(CASE).getItem(0).isEmpty(), "ordinary redstone no longer crafts");
                    checks.add("ordinary redstone through stone still performs native crafting");
                    finish(null);
                }
                require(age < 240, "crafter native regression timed out");
            } catch (Throwable failure) { failure.printStackTrace(); finish(failure); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> { if (!done && level != null) finish(new AssertionError("early stop")); });
    }
    private void checkVariants() {
        var blocks = new LinkedHashSet<Block>();
        for (WeatheringCopperCollection<Block> family : List.of(Blocks.COPPER_BLOCK, Blocks.CUT_COPPER, Blocks.CHISELED_COPPER,
                Blocks.CUT_COPPER_STAIRS, Blocks.CUT_COPPER_SLAB, Blocks.COPPER_GRATE, Blocks.COPPER_BARS,
                Blocks.COPPER_CHAIN, Blocks.COPPER_DOOR, Blocks.COPPER_TRAPDOOR, Blocks.COPPER_BULB,
                Blocks.COPPER_CHEST, Blocks.COPPER_LANTERN, Blocks.COPPER_GOLEM_STATUE, Blocks.LIGHTNING_ROD)) {
            blocks.addAll(family.asList()); family.waxed().forEach(blocks::add);
        }
        blocks.addAll(List.of(Content.MECHANISM_HEART, Content.MINER_CORE, Content.MECHANICAL_CONVEYOR, Content.LASER_EXCHANGER));
        for (Block block : blocks) {
            require(CopperContacts.blocksCrafterPower(block.defaultBlockState()), "copper variant not covered: " + block);
            for (Direction direction : Direction.values()) {
                resetCase();
                put(CASE.relative(direction), block.defaultBlockState());
                put(CASE.relative(direction, 2), Blocks.REDSTONE_BLOCK.defaultBlockState());
                BlockState placement = Blocks.CRAFTER.getStateForPlacement(new DirectionalPlaceContext(level, CASE,
                        Direction.DOWN, new ItemStack(Items.CRAFTER), Direction.UP));
                require(placement != null && !placement.getValue(CrafterBlock.TRIGGERED), "copper triggered initial placement: " + block + "/" + direction);
                put(CASE, placement); template(CASE);
                level.updateNeighborsAt(CASE.relative(direction), block);
                require(!level.getBlockState(CASE).getValue(CrafterBlock.TRIGGERED), "copper triggered neighbor update: " + block + "/" + direction);
                variantChecks++;
            }
        }
        // A copper block must not sneak into the native strong-power query behind stone.
        resetCase(); put(CASE, Blocks.CRAFTER.defaultBlockState()); template(CASE);
        put(CASE.east(), Blocks.STONE.defaultBlockState());
        BlockState rod = Blocks.LIGHTNING_ROD.weathering().unaffected().defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING, Direction.EAST);
        put(CASE.east(2), rod);
        put(CASE.east(2), rod.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED, true));
        require(level.hasNeighborSignal(CASE), "strong-power relay fixture has no native input");
        level.updateNeighborsAt(CASE.east(), Blocks.STONE);
        require(!level.getBlockState(CASE).getValue(CrafterBlock.TRIGGERED), "copper strongly powered crafter through stone");
        resetCase();
    }
    private void resetCase() {
        if (level.getBlockEntity(CASE) instanceof CrafterBlockEntity current) current.clearContent();
        put(CASE, Blocks.AIR.defaultBlockState());
        put(CASE.east().above(), Blocks.AIR.defaultBlockState());
        for (Direction direction : Direction.values()) {
            put(CASE.relative(direction, 2), Blocks.AIR.defaultBlockState());
            put(CASE.relative(direction), Blocks.AIR.defaultBlockState());
        }
    }
    private CrafterBlockEntity crafter(BlockPos pos) { return (CrafterBlockEntity) level.getBlockEntity(pos); }
    private void template(BlockPos pos) {
        var crafter = crafter(pos);
        for (int i = 1; i < 9; i++) crafter.setSlotState(i, false);
        crafter.setItem(0, new ItemStack(Items.OAK_LOG));
    }
    private AABB area() { return new AABB(272, 296, 272, 288, 306, 288); }
    private int outputCount() { return level.getEntitiesOfClass(ItemEntity.class, area()).stream()
            .filter(e -> e.getItem().is(Items.OAK_PLANKS)).mapToInt(e -> e.getItem().getCount()).sum(); }
    private void remember(BlockPos pos) {
        require(level.getBlockState(pos).isAir() && level.getBlockEntity(pos) == null, "occupied fixture cell " + pos);
        originals.putIfAbsent(pos, level.getBlockState(pos));
    }
    private void put(BlockPos pos, BlockState state) { level.setBlock(pos, state, 3); }
    private void finish(Throwable failure) {
        if (done) return;
        done = true;
        if (owned) {
            if (network != null) {
                network.data.pulses.removeIf(p -> p.anchor() == AUTO.east(2).north().asLong());
                var component = network.members.get(AUTO.east(2).asLong());
                if (component != null) component.pulses.clear();
            }
            for (var entry : originals.entrySet()) {
                if (level.getBlockEntity(entry.getKey()) instanceof CrafterBlockEntity crafter) crafter.clearContent();
                level.setBlock(entry.getKey(), entry.getValue(), 3);
            }
            for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, area())) item.discard();
        }
        if (forced) level.setChunkForced(17, 17, false);
        try { Files.writeString(Path.of(System.getProperty("gv2.copperCrafterResult")), new Gson().toJson(Map.of(
                "status", failure == null ? "PASS" : "FAIL", "error", failure == null ? "" : failure.toString(), "checks", checks))); }
        catch (Exception error) { throw new RuntimeException(error); }
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
