package dev.govnoshevanie2;

import ac.grim.grimac.GrimAPI;
import ac.grim.grimac.player.GrimPlayer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/** Console-only manual dimension-transition probe for the real Grim resync API. */
public final class GrimResyncWorldFenceProbe implements ModInitializer {
    private static final AtomicInteger SENT_RESYNCS = new AtomicInteger();
    private static volatile UUID target;
    private static volatile int phase;
    private static volatile int releaseAge;
    private static volatile int controlBaseline;
    private static volatile Level placementLevel;
    private static volatile BlockPos placementPos;
    private static volatile BlockState placementBefore;
    private static volatile boolean firstBlockPlaced;

    @Override public void onInitialize() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (target != null) return;
            target = handler.player.getUUID();
            phase = 0;
            releaseAge = 0;
            firstBlockPlaced = false;
            placementLevel = null;
            placementPos = null;
            placementBefore = null;
            System.out.println("GV2_GRIM_RESYNC_PROBE_READY player=" + handler.player.getGameProfile().name()
                    + " instructions=change_dimension_twice_then_place_one_block");
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            if (handler.player.getUUID().equals(target)) reset("DISCONNECTED");
        });
        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register(this::afterChangeLevel);
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (player instanceof ServerPlayer serverPlayer && serverPlayer.getUUID().equals(target) && phase >= 2) {
                BlockPos placed = hit.getBlockPos().relative(hit.getDirection());
                placementLevel = world;
                placementPos = placed;
                placementBefore = world.getBlockState(placed);
            }
            return InteractionResult.PASS;
        });
        System.out.println("GV2_GRIM_RESYNC_PROBE_LOADED");
    }

    public static boolean isTarget(Object grimPlayer) {
        return grimPlayer instanceof GrimPlayerDimensionState.GrimPlayerIdentity identity
                && identity.govnoshevanie2$uuid().equals(target);
    }

    public static boolean captureRegionTask(Runnable task) {
        return phase == 1 && GrimResyncWorldFenceProbeTasks.captureRegion(task);
    }

    public static boolean captureLateSend(Runnable task) {
        return phase == 3 && GrimResyncWorldFenceProbeTasks.captureLate(task);
    }

    public static void recordResyncSend(Object grimPlayer) {
        if (isTarget(grimPlayer)) SENT_RESYNCS.incrementAndGet();
    }

    static int sentCount() { return SENT_RESYNCS.get(); }

    private void tick(MinecraftServer server) {
        ServerPlayer player = findTarget(server);
        if (player == null) return;
        observeFirstBlockPlacement();
        if (phase == 0) {
            GrimPlayer grim = grimPlayer(player);
            if (grim == null) return;
            BlockPos pos = player.blockPosition();
            if (player.tickCount < 40 || !regionReady(grim, pos)) return;
            phase = 1;
            GrimResyncWorldFenceProbeTasks.armRegionCapture();
            grim.getResyncHandler().resync(pos.getX() - 2, pos.getY() - 2, pos.getZ() - 2,
                    pos.getX() + 2, pos.getY() + 2, pos.getZ() + 2);
            if (!GrimResyncWorldFenceProbeTasks.hasCapturedRegion()) {
                fail("REGION_TASK_NOT_CAPTURED");
            } else {
                System.out.println("GV2_GRIM_RESYNC_REGION_HELD dimension=" + dimension(player));
            }
        } else if (phase == 2) {
            GrimPlayer grim = grimPlayer(player);
            BlockPos pos = player.blockPosition();
            if (grim == null || !regionReady(grim, pos)) return;
            phase = 3;
            releaseAge = 0;
            GrimResyncWorldFenceProbeTasks.armLateCapture();
            grim.getResyncHandler().resyncPosition(pos.getX(), pos.getY(), pos.getZ(), 0);
        } else if (phase == 3 && releaseAge == 0 && GrimResyncWorldFenceProbeTasks.hasCapturedLate()) {
            releaseAge = 1;
            System.out.println("GV2_GRIM_RESYNC_LATE_SINGLE_QUEUED dimension=" + dimension(player));
        } else if (phase == 4) {
            if (++releaseAge < 5) return;
            GrimPlayer grim = grimPlayer(player);
            if (grim == null) return;
            BlockPos pos = player.blockPosition();
            if (!regionReady(grim, pos)) return;
            controlBaseline = SENT_RESYNCS.get();
            grim.getResyncHandler().resync(pos.getX() - 2, pos.getY() - 2, pos.getZ() - 2,
                    pos.getX() + 2, pos.getY() + 2, pos.getZ() + 2);
            phase = 5;
            releaseAge = 0;
            System.out.println("GV2_GRIM_RESYNC_CONTROL_SENT_REQUEST dimension=" + dimension(player));
        } else if (phase == 5 && ++releaseAge >= 20) {
            int sent = SENT_RESYNCS.get() - controlBaseline;
            if ((sent < 1 || !firstBlockPlaced) && releaseAge < 600) return;
            System.out.println("GV2_GRIM_RESYNC_PROBE_RESULT stale_region_no_send=" + staleRegionPassed()
                    + " late_single_no_send=" + lateSinglePassed() + " same_world_control_sends=" + sent
                    + " first_block_placed=" + firstBlockPlaced);
            if (!staleRegionPassed() || !lateSinglePassed() || sent < 1 || !firstBlockPlaced)
                fail("ASSERTION_FAILED");
            else reset("PASS");
        }
    }

    private void afterChangeLevel(ServerPlayer player, net.minecraft.server.level.ServerLevel origin,
                                  net.minecraft.server.level.ServerLevel destination) {
        if (!player.getUUID().equals(target)) return;
        if (phase == 1) {
            int before = SENT_RESYNCS.get();
            GrimResyncWorldFenceProbeTasks.releaseRegion();
            phase = 2;
            System.out.println("GV2_GRIM_RESYNC_STALE_REGION delta=" + (SENT_RESYNCS.get() - before)
                    + " from=" + origin.dimension().identifier() + " to=" + destination.dimension().identifier());
        } else if (phase == 3) {
            if (!GrimResyncWorldFenceProbeTasks.hasCapturedLate()) {
                fail("LATE_SEND_NOT_CAPTURED_BEFORE_SECOND_CHANGE");
                return;
            }
            int before = SENT_RESYNCS.get();
            GrimResyncWorldFenceProbeTasks.releaseLate();
            phase = 4;
            releaseAge = 0;
            int delta = SENT_RESYNCS.get() - before;
            System.out.println("GV2_GRIM_RESYNC_LATE_SINGLE delta=" + delta
                    + " from=" + origin.dimension().identifier() + " to=" + destination.dimension().identifier());
            System.out.println("GV2_GRIM_RESYNC_PLACE_FIRST_BLOCK_NOW dimension=" + dimension(player));
        }
    }

    private static GrimPlayer grimPlayer(ServerPlayer player) {
        return GrimAPI.INSTANCE.getPlayerDataManager().getPlayer(player.getUUID());
    }

    private static boolean regionReady(GrimPlayer grim, BlockPos pos) {
        int minX = (pos.getX() - 2) >> 4, maxX = (pos.getX() + 2) >> 4;
        int minZ = (pos.getZ() - 2) >> 4, maxZ = (pos.getZ() + 2) >> 4;
        return grim.compensatedWorld.isChunkLoaded(minX, minZ)
                && grim.compensatedWorld.isChunkLoaded(minX, maxZ)
                && grim.compensatedWorld.isChunkLoaded(maxX, minZ)
                && grim.compensatedWorld.isChunkLoaded(maxX, maxZ);
    }

    private static ServerPlayer findTarget(MinecraftServer server) {
        UUID id = target;
        return id == null ? null : server.getPlayerList().getPlayer(id);
    }

    private static String dimension(ServerPlayer player) {
        return player.level().dimension().identifier().toString();
    }

    private static void observeFirstBlockPlacement() {
        if (firstBlockPlaced || placementLevel == null || placementPos == null) return;
        BlockState current = placementLevel.getBlockState(placementPos);
        if (!current.isAir() && !current.equals(placementBefore)) {
            firstBlockPlaced = true;
            System.out.println("GV2_GRIM_RESYNC_FIRST_BLOCK_PLACED dimension="
                    + placementLevel.dimension().identifier() + " pos=" + placementPos);
            placementLevel = null;
            placementPos = null;
            placementBefore = null;
        }
    }

    private static boolean staleRegionPassed() { return GrimResyncWorldFenceProbeTasks.regionReleaseDelta() == 0; }
    private static boolean lateSinglePassed() { return GrimResyncWorldFenceProbeTasks.lateReleaseDelta() == 0; }

    private static void fail(String reason) {
        System.out.println("GV2_GRIM_RESYNC_PROBE_FAIL " + reason);
        GrimResyncWorldFenceProbeTasks.clear();
        placementLevel = null;
        placementPos = null;
        placementBefore = null;
        phase = -1;
    }

    private static void reset(String reason) {
        System.out.println("GV2_GRIM_RESYNC_PROBE_END " + reason);
        GrimResyncWorldFenceProbeTasks.clear();
        placementLevel = null;
        placementPos = null;
        placementBefore = null;
        target = null;
        phase = -1;
    }
}
