package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ComparatorBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Native redstone/compass lifecycle test, including an actual stop and reload between phases. */
public final class WirelessRedstoneProbe implements ModInitializer {
    private static final BlockPos RX = new BlockPos(148, 240, 148), TX = new BlockPos(180, 240, 148), TX2 = TX.south(3);
    private static final BlockPos WIRE = RX.north(), COMPARATOR = RX.east();
    private static final List<BlockPos> CELLS = List.of(RX, TX, TX2, WIRE, WIRE.below(), COMPARATOR, COMPARATOR.below(), TX.west(), TX2.west());
    private final Map<String, Object> report = new LinkedHashMap<>();
    private final List<String> checks = new ArrayList<>();
    private final List<Integer> forced = new ArrayList<>();
    private MinecraftServer server;
    private ServerLevel level;
    private FakePlayer actor;
    private int age, stage, stageAge, expected;
    private boolean done, owned;
    private final boolean reload = System.getProperty("gv2.wirelessPhase", "prepare").equals("reload");

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> { server = s; level = s.overworld(); });
        ServerTickEvents.END_SERVER_TICK.register(s -> {
            if (s != server || done || ++age < 40) return;
            try { tick(); }
            catch (Throwable failure) {
                failure.printStackTrace(); report.put("error", failure.toString());
                cleanup(); finish("FAIL");
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> {
            if (s == server) {
                if (!done) cleanup();
                for (int x : forced) level.setChunkForced(x, 9, false);
                if (actor != null) actor.discard();
            }
        });
    }

    private void tick() throws Exception {
        if (stage == 0) {
            for (int x : new int[]{9, 11}) {
                if (!level.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(x, 9))) {
                    level.setChunkForced(x, 9, true); forced.add(x);
                }
                level.getChunk(x, 9);
            }
            actor = ProbeActors.create(level, new GameProfile(UUID.nameUUIDFromBytes("wireless-probe".getBytes()), "GV2Wireless"));
            if (reload) {
                require(level.getBlockState(RX).is(Content.REDSTONE_RECEIVER) && level.getBlockState(TX).is(Content.REDSTONE_TRANSMITTER), "saved fixture missing");
                owned = true; stage = 20; return;
            }
            for (BlockPos pos : CELLS) require(level.getBlockState(pos).isAir(), "fixture cell occupied: " + pos);
            owned = true;
            level.setBlock(RX, Content.REDSTONE_RECEIVER.defaultBlockState(), 3);
            level.setBlock(TX, Content.REDSTONE_TRANSMITTER.defaultBlockState(), 3);
            level.setBlock(TX2, Content.REDSTONE_TRANSMITTER.defaultBlockState(), 3);
            level.setBlock(WIRE.below(), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(COMPARATOR.below(), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(WIRE, Blocks.REDSTONE_WIRE.defaultBlockState(), 3);
            level.setBlock(COMPARATOR, Blocks.COMPARATOR.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST), 3);
            actor.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COMPASS, 3));
            click(RX);
            require(actor.getMainHandItem().getCount() == 2, "binding consumed a whole compass stack");
            ItemStack bound = ItemStack.EMPTY;
            for (int i = 0; i < actor.getInventory().getContainerSize(); i++) {
                ItemStack candidate = actor.getInventory().getItem(i);
                var tracker = candidate.get(DataComponents.LODESTONE_TRACKER);
                if (tracker != null && tracker.target().orElseThrow().equals(GlobalPos.of(level.dimension(), RX))) {
                    require(!tracker.tracked(), "receiver compass would lose its target during native inventory tick");
                    require(tracker.tick(level).equals(tracker), "native compass tick discarded receiver target");
                    bound = candidate.copy(); actor.getInventory().setItem(i, ItemStack.EMPTY); break;
                }
            }
            require(!bound.isEmpty() && bound.getCount() == 1, "binding did not produce exactly one linked compass");
            bound.set(DataComponents.CUSTOM_NAME, Component.literal("wireless fixture compass"));
            actor.setItemInHand(InteractionHand.MAIN_HAND, bound);
            click(TX);
            require(actor.getMainHandItem().isEmpty(), "insertion did not consume one compass");
            checks.add("stacked vanilla compass binding and insertion");
            stage = 1; stageAge = 0; expected = 0;
        } else if (stage == 1) {
            if (stageAge++ % 5 == 0) {
                input(TX, expected);
            } else if (stageAge % 5 == 0) {
                require(power() == expected, "receiver mismatch at " + expected + ": " + power());
                require(((ComparatorBlockEntity) level.getBlockEntity(COMPARATOR)).getOutputSignal() == expected,
                        "comparator mismatch at " + expected);
                require(level.getBlockState(WIRE).getValue(BlockStateProperties.POWER) == expected, "dust mismatch at " + expected);
                if (++expected == 16) { checks.add("all 16 strengths, comparator and dust updates"); stage = 2; stageAge = 0; }
            }
        } else if (stage == 2) {
            if (stageAge++ == 0) {
                actor.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COMPASS));
                click(TX2);
                require(actor.getMainHandItem().getCount() == 1, "unbound compass consumed");
                click(RX); click(TX2); input(TX2, 12); input(TX, 7);
            } else if (stageAge > 4) {
                require(power() == 12, "multiple senders did not merge by maximum");
                int before = compasses();
                actor.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY); click(TX2); click(TX2);
                require(compasses() == before + 1, "ejection duplicated or lost the compass");
                require(power() == 7, "ejection did not clear the sender's signal");
                checks.add("unbound rejection, strongest input and exactly-once ejection");
                ServerChunkEvents.CHUNK_UNLOAD.invoker().onChunkUnload(level, level.getChunkAt(TX));
                stage = 3; stageAge = 0;
            }
        } else if (stage == 3 && ++stageAge > 1) {
            require(power() == 0, "unload callback left a stale sender signal");
            ServerChunkEvents.CHUNK_LOAD.invoker().onChunkLoad(level, level.getChunkAt(TX), false);
            stage = 4; stageAge = 0;
        } else if (stage == 4 && ++stageAge > 1) {
            require(power() == 7, "load callback did not restore sender signal");
            checks.add("chunk unload/load callbacks reconcile linked signals");
            level.setBlock(RX, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(RX, Content.REDSTONE_RECEIVER.defaultBlockState(), 3);
            stage = 5; stageAge = 0;
        } else if (stage == 5 && ++stageAge > 4) {
            require(power() == 7, "replacement at bound lodestone position did not reconnect");
            checks.add("receiver replacement at bound position");
            input(TX, 15); stage = 6; stageAge = 0;
        } else if (stage == 6 && ++stageAge > 4) {
            require(power() == 15, "pre-save output incorrect");
            finish("PREPARED");
        } else if (stage == 20 && ++stageAge > 8) {
            require(power() == 15, "saved link did not resume after real server restart");
            input(TX, 4); stage = 21; stageAge = 0;
        } else if (stage == 21 && ++stageAge > 5) {
            require(power() == 4, "reloaded sender no longer updates receiver");
            int before = compasses();
            level.destroyBlock(TX, true, actor);
            require(compasses() == before + 1, "destroying saved sender did not release exactly one compass");
            require(power() == 0, "destroying saved sender left receiver powered");
            boolean named = level.getEntitiesOfClass(ItemEntity.class, area()).stream().anyMatch(e -> e.getItem().has(DataComponents.CUSTOM_NAME));
            require(named, "saved compass lost its custom components");
            checks.add("actual server save/restart, subsequent signal change, destruction and compass components");
            cleanup(); finish("PASS");
        }
        require(age < 500, "native fixture timeout");
    }

    private void input(BlockPos sender, int strength) {
        level.setBlock(sender.west(), Blocks.HEAVY_WEIGHTED_PRESSURE_PLATE.defaultBlockState().setValue(BlockStateProperties.POWER, strength), 2);
        WirelessRedstone.update(level, sender, false);
    }
    private void click(BlockPos pos) {
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        ItemStack held = actor.getMainHandItem();
        if (held.isEmpty()) level.getBlockState(pos).useWithoutItem(level, actor, hit);
        else level.getBlockState(pos).useItemOn(held, level, actor, InteractionHand.MAIN_HAND, hit);
    }
    private int power() { return level.getBlockState(RX).getValue(BlockStateProperties.POWER); }
    private AABB area() { return new AABB(146, 238, 146, 186, 245, 154); }
    private int compasses() {
        return level.getEntitiesOfClass(ItemEntity.class, area()).stream().filter(e -> e.getItem().is(Items.COMPASS))
                .mapToInt(e -> e.getItem().getCount()).sum();
    }
    private void cleanup() {
        if (level == null || !owned) return;
        for (BlockPos pos : CELLS) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        for (ItemEntity entity : level.getEntitiesOfClass(ItemEntity.class, area())) entity.discard();
    }
    private void finish(String status) {
        done = true; report.put("status", status); report.put("checks", checks); report.put("phase", reload ? "reload" : "prepare");
        try { Files.writeString(Path.of(System.getProperty("gv2.wirelessResult")), new Gson().toJson(report)); }
        catch (Exception failure) { throw new RuntimeException(failure); }
        System.out.println("GV2_WIRELESS_REDSTONE " + new Gson().toJson(report));
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
