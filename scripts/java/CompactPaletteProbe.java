package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import com.google.gson.Gson;
import eu.pb4.polymer.blocks.api.BlockModelType;
import eu.pb4.polymer.core.api.block.PolymerBlockUtils;
import eu.pb4.polymer.blocks.api.PolymerBlockResourceUtils;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** One-shot native check for the compact Polymer full-block carrier palette. */
public final class CompactPaletteProbe implements ModInitializer {
    private MinecraftServer server;
    private ServerLevel level;
    private int warmTicks;
    private boolean done;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            level = s.overworld();
            ServerTickEvents.END_SERVER_TICK.register(this::tick);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> {
            if (s == server && !done) done = true;
        });
    }

    private void tick(MinecraftServer tickingServer) {
        if (done || tickingServer != server || ++warmTicks < 40) return;
        done = true;
        Map<String, Object> report = new LinkedHashMap<>();
        try {
            run(report);
            report.put("status", "PASS");
        } catch (Throwable failure) {
            report.put("status", "FAIL");
            report.put("error", failure.toString());
            failure.printStackTrace();
        } finally {
            try {
                String json = new Gson().toJson(report);
                Path output = Path.of(System.getProperty("gv2.compactPaletteResult", "compact-palette-result.json"));
                Files.writeString(output, json);
                System.out.println("GV2_COMPACT_PALETTE " + json);
            } catch (Throwable failure) {
                failure.printStackTrace();
            }
        }
    }

    private void run(Map<String, Object> report) throws Exception {
        List<Block> textured = new ArrayList<>();
        for (Block block : BuiltInRegistries.BLOCK) if (block instanceof TexturedBlock) textured.add(block);
        Set<BlockState> carriers = new LinkedHashSet<>();
        for (Block block : textured) {
            BlockState mapped = PolymerBlockUtils.getPolymerBlockState(block.defaultBlockState(), null);
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                BlockState stateCarrier = PolymerBlockUtils.getPolymerBlockState(state, null);
                require(stateCarrier.is(Blocks.BEEHIVE) || stateCarrier.is(Blocks.BEE_NEST),
                        "state carrier is not a hive: " + BuiltInRegistries.BLOCK.getKey(block) + " / " + state
                                + " -> " + stateCarrier);
                require(stateCarrier.getValue(BeehiveBlock.HONEY_LEVEL) >= 1
                                && stateCarrier.getValue(BeehiveBlock.HONEY_LEVEL) <= 4,
                        "state carrier honey level outside 1..4: " + stateCarrier);
                require(stateCarrier.isCollisionShapeFullBlock(level, BlockPos.ZERO),
                        "carrier lacks full collision: " + stateCarrier);
                carriers.add(stateCarrier);
            }
            require(mapped.is(Blocks.BEEHIVE) || mapped.is(Blocks.BEE_NEST),
                    "default carrier is not a hive: " + BuiltInRegistries.BLOCK.getKey(block) + " -> " + mapped);
            require(mapped.getValue(BeehiveBlock.HONEY_LEVEL) >= 1
                            && mapped.getValue(BeehiveBlock.HONEY_LEVEL) <= 4,
                    "carrier honey level outside 1..4: " + mapped);
            require(mapped.isCollisionShapeFullBlock(level, BlockPos.ZERO), "carrier lacks full collision: " + mapped);

            if (!(block.asItem() instanceof TexturedBlockItem item)) continue;
            ItemStack projected = new ItemStack(item);
            item.modifyBasePolymerItemStack(projected, projected.copy(), null, level.registryAccess());
            BlockItemStateProperties properties = projected.get(net.minecraft.core.component.DataComponents.BLOCK_STATE);
            require(properties != null, "missing projected BLOCK_STATE for " + block);
            FakePlayer actor = FakePlayer.get(level, new GameProfile(UUID.randomUUID(), "PaletteProbe"));
            try {
                for (Direction facing : Direction.Plane.HORIZONTAL) {
                    actor.setYRot(yawFor(facing));
                    BlockPos placePos = level.getRespawnData().pos();
                    BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(placePos), Direction.UP,
                            placePos.below(), false);
                    BlockPlaceContext context = new BlockPlaceContext(new UseOnContext(actor, InteractionHand.MAIN_HAND, hit));
                    BlockState placement = mapped.getBlock().getStateForPlacement(context);
                    require(placement != null, "carrier placement rejected for " + facing);
                    BlockState predicted = properties.apply(placement);
                    require(predicted == mapped, "BLOCK_STATE did not restore exact carrier for " + facing
                            + ": expected " + mapped + ", got " + predicted);
                }
            } finally {
                actor.discard();
            }
        }
        require(carriers.size() == 28, "expected 28 unique compact carriers, got " + carriers.size());
        require(carriers.stream().allMatch(s -> s.getValue(BeehiveBlock.HONEY_LEVEL) >= 1), "unexpected carrier state");
        int remaining = PolymerBlockResourceUtils.getBlocksLeft(BlockModelType.FULL_BLOCK);
        require(remaining >= 1500, "FULL_BLOCK pool unexpectedly exhausted: " + remaining + " remaining");

        verifyStateVariants(report);
        verifyVanillaHiveMapping(report);
        verifyNeighborStability(carriers);
        report.put("texturedBlocks", textured.size());
        report.put("uniqueHiveCarriers", carriers.size());
        report.put("fullBlockStatesLeft", remaining);
        report.put("carrierStates", carriers.stream().map(Object::toString).toList());
    }

    private void verifyStateVariants(Map<String, Object> report) {
        requireUniqueMappings(
                Content.STEEL_FURNACE.getStateDefinition().getPossibleStates().stream()
                        .filter(s -> s.getValue(BlockStateProperties.HORIZONTAL_FACING) != Direction.UP
                                && s.getValue(BlockStateProperties.HORIZONTAL_FACING) != Direction.DOWN)
                        .toList(), 8, "furnace facing/lit");
        requireUniqueMappings(
                Content.MECHANICAL_CONVEYOR.getStateDefinition().getPossibleStates(), 6, "conveyor facing");
        require(PolymerBlockUtils.getPolymerBlockState(Content.ORE.defaultBlockState(), null).is(Blocks.BEEHIVE)
                        || PolymerBlockUtils.getPolymerBlockState(Content.ORE.defaultBlockState(), null).is(Blocks.BEE_NEST),
                "ore default state is not compactly mapped");
        BlockState oreReacting = PolymerBlockUtils.getPolymerBlockState(
                Content.ORE.defaultBlockState().setValue(TexturedBlock.REACTING, true), null);
        require(oreReacting.is(Blocks.BEEHIVE) || oreReacting.is(Blocks.BEE_NEST), "reacting ore carrier is not hive");
        report.put("variantMappings", "furnace, conveyor, ore reacting");
    }

    private static void requireUniqueMappings(List<BlockState> states, int expected, String name) {
        Set<BlockState> mapped = new LinkedHashSet<>();
        for (BlockState state : states) mapped.add(PolymerBlockUtils.getPolymerBlockState(state, null));
        require(mapped.size() == expected, name + " expected " + expected + " unique carriers, got " + mapped.size());
    }

    private static void verifyVanillaHiveMapping(Map<String, Object> report) {
        for (Block block : List.of(Blocks.BEEHIVE, Blocks.BEE_NEST)) {
            for (int honey = 1; honey <= 4; honey++) {
                for (Direction facing : Direction.Plane.HORIZONTAL) {
                    BlockState vanilla = block.defaultBlockState()
                            .setValue(BeehiveBlock.HONEY_LEVEL, honey)
                            .setValue(BeehiveBlock.FACING, facing);
                    BlockState client = dev.govnoshevanie2.mixin.PolymerBlockResourceAccess.govnoshevanie2$creator()
                            .getBlockMapper().toClientSideState(vanilla, null);
                    var available = ((dev.govnoshevanie2.mixin.PolymerBlockResourceAccess.States) (Object)
                            dev.govnoshevanie2.mixin.PolymerBlockResourceAccess.govnoshevanie2$creator())
                            .govnoshevanie2$available().get(BlockModelType.FULL_BLOCK);
                    BlockState expected = available.contains(vanilla) ? vanilla : vanilla.setValue(BeehiveBlock.HONEY_LEVEL, 0);
                    require(client == expected,
                            "vanilla hive state did not map to honey 0: " + vanilla + " -> " + client);
                }
            }
        }
        report.put("vanillaHiveRemap", "allocated hive states -> vanilla honey 0; unused native states unchanged");
    }

    private void verifyNeighborStability(Set<BlockState> carriers) {
        BlockPos center = level.getRespawnData().pos().above(20);
        BlockPos neighbor = center.east();
        Map<BlockPos, BlockState> old = new LinkedHashMap<>();
        old.put(center, level.getBlockState(center));
        old.put(neighbor, level.getBlockState(neighbor));
        try {
            require(old.values().stream().allMatch(BlockState::isAir), "neighbor fixture cells are occupied");
            for (BlockState carrier : carriers) {
                level.setBlock(center, carrier, 3);
                for (BlockState adjacent : List.of(Blocks.STONE.defaultBlockState(), Blocks.SOUL_SAND.defaultBlockState(),
                        Blocks.REDSTONE_BLOCK.defaultBlockState(), Blocks.PLAYER_HEAD.defaultBlockState(),
                        Blocks.FIRE.defaultBlockState())) {
                    level.setBlock(neighbor, adjacent, 3);
                    require(level.getBlockState(center) == carrier,
                            "neighbor update mutated carrier " + carrier + " after " + adjacent);
                    level.setBlock(neighbor, Blocks.AIR.defaultBlockState(), 3);
                }
            }
        } finally {
            old.forEach((pos, state) -> level.setBlock(pos, state, 3));
        }
    }

    private static float yawFor(Direction direction) {
        return switch (direction) {
            case SOUTH -> 0;
            case WEST -> 90;
            case NORTH -> 180;
            case EAST -> -90;
            default -> throw new IllegalArgumentException("not horizontal: " + direction);
        };
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
