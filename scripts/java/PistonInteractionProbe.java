package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Native server packet probe: rejected placement against a moving lodestone and its final state. */
public final class PistonInteractionProbe implements ModInitializer {
    private static final BlockPos PISTON = new BlockPos(-601, 317, 485);
    private static final BlockPos SUPPORT = PISTON.below();
    private static final BlockPos SOURCE = PISTON.east();
    private static final BlockPos DESTINATION = SOURCE.east();
    private static final BlockPos POWER = PISTON.north();
    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final List<String> checks = new ArrayList<>();
    private final List<String> failures = new ArrayList<>();
    private ServerLevel level;
    private ServerPlayer player;
    private ProbePackets packets;
    private boolean forced;
    private long chunkKey;
    private int phase;
    private int ticks;
    private int settled;
    private BlockPos movingPos;
    private ItemStack oldMainHand;
    private final List<String> packetSummary = new ArrayList<>();
    private int oldSelectedSlot;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> setup(server));
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> finish(server,
                new IllegalStateException("server stopped before piston interaction probe completed")));
    }

    private void setup(MinecraftServer server) {
        try {
            level = server.overworld();
            chunkKey = new ChunkPos(PISTON.getX() >> 4, PISTON.getZ() >> 4).pack();
            forced = !level.getForceLoadedChunks().contains(chunkKey);
            if (forced) level.setChunkForced(PISTON.getX() >> 4, PISTON.getZ() >> 4, true);
            level.getChunk(PISTON.getX() >> 4, PISTON.getZ() >> 4);
            for (BlockPos pos : List.of(PISTON, SUPPORT, SOURCE, DESTINATION, POWER,
                    SOURCE.north(), DESTINATION.north())) {
                BlockState state = level.getBlockState(pos);
                if (!state.isAir() || level.getBlockEntity(pos) != null)
                    throw new IllegalStateException("occupied fixture position " + pos + " = " + state);
                originals.put(pos.immutable(), state);
            }
            var profile = new GameProfile(UUID.randomUUID(), "GV2PistonPacket");
            player = ProbeActors.create(level, profile);
            packets = new ProbePackets(player);
            packets.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
            player.initInventoryMenu();
            player.setGameMode(GameType.CREATIVE);
            player.setPos(PISTON.getX() + .5, PISTON.getY() + .5, PISTON.getZ() - 3.0);
            oldSelectedSlot = player.getInventory().getSelectedSlot();
            oldMainHand = player.getMainHandItem().copy();
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STONE, 1));

            set(SUPPORT, Blocks.STONE.defaultBlockState());
            set(PISTON, Blocks.STICKY_PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST));
            set(SOURCE, Blocks.LODESTONE.defaultBlockState());
            set(SOURCE.north(), Blocks.STONE.defaultBlockState());
            set(DESTINATION.north(), Blocks.STONE.defaultBlockState());
            set(POWER, Blocks.REDSTONE_BLOCK.defaultBlockState());
            System.out.println("GV2_PISTON_INTERACTION_PROBE extension_started");
        } catch (Throwable failure) {
            finish(server, failure);
        }
    }

    private void tick(MinecraftServer server) {
        if (phase == 4) return;
        if (++ticks > 120) { finish(server, new IllegalStateException("probe timed out at phase " + phase)); return; }
        try {
            if (phase == 0) {
                movingPos = movingLodestone();
                if (movingPos == null) return;
                player.setPos(movingPos.getX() + .5, movingPos.getY() + .5, movingPos.getZ() - 3.0);
                packets.sent.clear();
                var hit = new BlockHitResult(Vec3.atCenterOf(movingPos), Direction.NORTH, movingPos, false);
                packets.handleUseItemOn(new ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND, hit, 0));
                phase = 1;
                System.out.println("GV2_PISTON_INTERACTION_PROBE rejected_placement_sent pos=" + movingPos);
                return;
            }
            if (phase == 1) {
                boolean repaired = containsBundledMoverRefresh(packets.sent, movingPos);
                for (var packet : packets.sent) {
                    packetSummary.add(packet.getClass().getSimpleName());
                    if (packet instanceof ClientboundBundlePacket bundle) for (var child : bundle.subPackets()) {
                        if (child instanceof ClientboundBlockEntityDataPacket update)
                            packetSummary.add("  BE " + update.getPos() + " " + update.getTag());
                        else if (child instanceof ClientboundBlockUpdatePacket update)
                            packetSummary.add("  block " + update.getPos() + " " + update.getBlockState());
                    }
                }
                check(repaired, "interaction response bundle reasserts the moving BE and proxy block state together");
                check(movingLodestone() != null, "lodestone remains in a native moving BE after rejected placement");
                check(level.getBlockState(SOURCE.north()).is(Blocks.STONE)
                                && level.getBlockState(DESTINATION.north()).is(Blocks.STONE),
                        "placement attempt is rejected against occupied adjacent cells");
                phase = 2;
                return;
            }
            if (phase == 2 && level.getBlockState(DESTINATION).is(Blocks.LODESTONE) && ++settled >= 5) {
                check(packets.sent.stream().anyMatch(packet -> packet instanceof ClientboundBlockUpdatePacket update
                                && update.getPos().equals(DESTINATION) && update.getBlockState().is(Blocks.LODESTONE)),
                        "settled correction restores the real lodestone instead of its movable carrier");
                set(POWER, Blocks.AIR.defaultBlockState());
                phase = 3;
                System.out.println("GV2_PISTON_INTERACTION_PROBE retraction_started");
            }
            if (phase == 3 && level.getBlockEntity(SOURCE) == null && level.getBlockEntity(DESTINATION) == null
                    && level.getBlockState(SOURCE).is(Blocks.LODESTONE)
                    && level.getBlockState(DESTINATION).isAir()) {
                check(true, "sticky retraction completes with the real lodestone at its authoritative source");
                finish(server, null);
            }
        } catch (Throwable failure) {
            finish(server, failure);
        }
    }

    private BlockPos movingLodestone() {
        for (BlockPos pos : List.of(SOURCE, DESTINATION)) {
            if (level.getBlockEntity(pos) instanceof PistonMovingBlockEntity moving
                    && moving.getMovedState().is(Blocks.LODESTONE)) return pos;
        }
        return null;
    }

    private boolean containsBundledMoverRefresh(List<Packet<?>> sent, BlockPos pos) {
        for (Packet<?> packet : sent) {
            if (!(packet instanceof ClientboundBundlePacket bundle)) continue;
            int stateIndex = -1, movingEntityIndex = -1;
            boolean aliasedStateTag = false;
            int index = 0;
            for (Packet<?> child : bundle.subPackets()) {
                if (child instanceof ClientboundBlockUpdatePacket update && update.getPos().equals(pos)) stateIndex = index;
                if (child instanceof ClientboundBlockEntityDataPacket update && update.getPos().equals(pos)) {
                    var tag = update.getTag();
                    movingEntityIndex = index;
                    var expectedState = eu.pb4.polymer.core.api.block.PolymerBlockUtils.getPolymerBlockState(
                            Content.PISTON_LODESTONE_VISUAL.defaultBlockState(), null);
                    aliasedStateTag = tag != null && tag.getCompoundOrEmpty("blockState")
                            .equals(net.minecraft.nbt.NbtUtils.writeBlockState(expectedState));
                }
                index++;
            }
            if (stateIndex >= 0 && movingEntityIndex > stateIndex && aliasedStateTag) return true;
        }
        return false;
    }

    private void set(BlockPos pos, BlockState state) { level.setBlock(pos, state, 3); }
    private void check(boolean passed, String label) { (passed ? checks : failures).add(label); }

    private void finish(MinecraftServer server, Throwable error) {
        if (phase == 4) return;
        phase = 4;
        if (error != null) failures.add(error.toString());
        if (level != null) {
            for (var entry : originals.entrySet()) {
                BlockPos pos = entry.getKey();
                if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null) {
                    set(pos, Blocks.AIR.defaultBlockState());
                    set(pos, entry.getValue());
                }
            }
            if (player != null) {
                if (oldMainHand != null) player.setItemInHand(InteractionHand.MAIN_HAND, oldMainHand);
                player.getInventory().setSelectedSlot(oldSelectedSlot);
                player.discard();
            }
            if (forced && level.getForceLoadedChunks().contains(chunkKey))
                level.setChunkForced(PISTON.getX() >> 4, PISTON.getZ() >> 4, false);
        }
        var report = Map.of("status", failures.isEmpty() ? "PASS" : "FAIL",
                "checks", checks, "failures", failures, "packets", packetSummary,
                "mover_pos", movingPos == null ? "none" : movingPos.toString());
        try {
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), new Gson().toJson(report));
        } catch (Exception failure) {
            throw new RuntimeException(failure);
        }
        System.out.println("GV2_PISTON_INTERACTION_PROBE " + new Gson().toJson(report));
    }
}
