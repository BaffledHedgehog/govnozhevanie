package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import com.github.quiltservertools.ledger.database.DatabaseManager;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.players.NameAndId;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.CompletableFuture;
import java.nio.charset.StandardCharsets;
import kotlin.ResultKt;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import kotlin.coroutines.CoroutineContext;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlin.coroutines.intrinsics.IntrinsicsKt;

/** Dev-only runtime probes for native machine ticks, ore provenance, the living drill, and pearls. */
public final class MachineProbe implements ModInitializer {
    private static final AtomicBoolean STARTED = new AtomicBoolean();
    private static final String CLOCK_KEY = "govnoshevanie2_last_processed_game_time";
    private static final long MACHINE_AGE = 12_000;
    private static final int STARTUP_WAIT_LIMIT = 400;
    private static final List<ChunkPos> FIXTURE_CHUNKS = List.of(new ChunkPos(-38, 29), new ChunkPos(-38, 30));
    private static final GameProfile PROBE_ACTOR = new GameProfile(
            UUID.nameUUIDFromBytes("Govnoshevanie2MachineProbe".getBytes(StandardCharsets.UTF_8)), "GV2MachineProbe");
    private static final BlockPos MIXED_ORE = new BlockPos(-604, 99, 470);
    private static final BlockPos BRIDGE_ORE = new BlockPos(-604, 99, 480);
    private static final BlockPos DRILL_ORE = new BlockPos(-604, 99, 488);
    private static final BlockPos FAILED_DRILL_POS = new BlockPos(-604, 100, 480);
    private static final BlockPos DRILL_POS = new BlockPos(-604, 100, 488);
    private static final BlockPos DRILL_POS_2 = new BlockPos(-603, 100, 488);
    private static final BlockPos DRILL_POS_3 = new BlockPos(-602, 100, 488);
    private static final BlockPos DRILL_POS_4 = new BlockPos(-601, 100, 488);
    private static final List<BlockPos> DRILL_BLOCK_POSITIONS = List.of(
            FAILED_DRILL_POS, DRILL_POS, DRILL_POS_2, DRILL_POS_3, DRILL_POS_4);
    private static final BlockPos FURNACE_POS = new BlockPos(-594, 100, 470);
    private static final BlockPos SCOPE_ORE_POS = new BlockPos(-594, 100, 494);
    private static final BlockPos BLAST_POS = new BlockPos(-594, 100, 472);
    private static final BlockPos SMOKER_POS = new BlockPos(-594, 100, 474);
    private static final BlockPos BREWING_POS = new BlockPos(-594, 100, 480);
    private static final BlockPos CAMPFIRE_POS = new BlockPos(-594, 100, 486);
    private static final BlockPos PISTON_POS = new BlockPos(-604, 100, 494);
    private static final Vec3 PEARL_PROBE_POS = new Vec3(-594.5, 100.5, 490.5);

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            if (STARTED.compareAndSet(false, true)) server.execute(() -> new ProbeSession(server).start());
        });
    }

    private static CompletableFuture<Void> registerLedgerActor(GameProfile profile) {
        CompletableFuture<Void> result = new CompletableFuture<>();
        Continuation<Unit> continuation = new Continuation<>() {
            @Override public CoroutineContext getContext() { return EmptyCoroutineContext.INSTANCE; }
            @Override public void resumeWith(Object value) {
                try {
                    ResultKt.throwOnFailure(value);
                    result.complete(null);
                } catch (Throwable failure) {
                    result.completeExceptionally(failure);
                }
            }
        };
        try {
            Object immediate = DatabaseManager.INSTANCE.logPlayer(profile.id(), profile.name(), continuation);
            if (immediate != IntrinsicsKt.getCOROUTINE_SUSPENDED()) continuation.resumeWith(immediate);
        } catch (Throwable failure) {
            result.completeExceptionally(failure);
        }
        return result;
    }

    private static final class ProbeSession {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final Fixture fixture;
        private final ProbeReport report = new ProbeReport();
        private final AtomicBoolean claimed = new AtomicBoolean();
        private final Map<Long, Boolean> previousForceFlags = new LinkedHashMap<>();
        private CompletableFuture<Void> ledgerReady;
        private Set<UUID> initialEntities;
        private int waitedTicks;
        private int fixturePhase = -1;
        private DrillFallback fallback;

        ProbeSession(MinecraftServer server) {
            this.server = server;
            this.level = server.overworld();
            this.fixture = new Fixture(level);
        }

        void start() {
            try {
                if (level.getGameTime() < MACHINE_AGE + 2) {
                    throw new ProbeAbort("overworld game time must be at least " + (MACHINE_AGE + 2));
                }
                for (ChunkPos chunk : FIXTURE_CHUNKS) {
                    boolean forced = level.getForceLoadedChunks().contains(chunk.pack());
                    previousForceFlags.put(chunk.pack(), forced);
                    level.setChunkForced(chunk.x(), chunk.z(), true);
                    if (!level.getForceLoadedChunks().contains(chunk.pack())) {
                        throw new ProbeAbort("could not force fixture chunk " + chunk);
                    }
                }
                server.services().nameToIdCache().add(new NameAndId(PROBE_ACTOR));
                ledgerReady = registerLedgerActor(PROBE_ACTOR);
                ServerTickEvents.END_SERVER_TICK.register(this::onEndServerTick);
                ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
                    if (stopping == server && claimed.compareAndSet(false, true)) {
                        report.failures.add("server stopped before probe readiness");
                        finishWithoutFixtures();
                    }
                });
            } catch (Throwable failure) {
                report.failures.add("probe preparation failed: " + failure.getClass().getSimpleName() + ": " + failure.getMessage());
                claimed.set(true);
                finishWithoutFixtures();
            }
        }

        private void onEndServerTick(MinecraftServer tickingServer) {
            if (tickingServer != server) return;
            if (claimed.get()) {
                if (fixturePhase < 0) return;
                try {
                    if (fixturePhase == 100) { probeDrillExperience(report, level); fixturePhase = -1; finishWithFixtures(); }
                    else if (fixturePhase == 0) { fixturePhase = 1; probeLivingDrill(report, level); }
                    else if (fixturePhase == 1) { fallback = probeDrillFallback(report, level); fixturePhase = 2; }
                    else if (verifyDrillFallback(report, level, fallback)) { fixturePhase = 100; }
                    else if (++fixturePhase > 14) {
                        report.failures.add("pending drill interval did not finish within the work budget over 12 ticks");
                        fixturePhase = -1; finishWithFixtures();
                    }
                } catch (Throwable failure) {
                    report.failures.add("drill probe failed: " + failure);
                    fixturePhase = -1; finishWithFixtures();
                }
                return;
            }
            waitedTicks++;
            if (ledgerReady.isCompletedExceptionally() || ledgerReady.isCancelled()) {
                if (claimed.compareAndSet(false, true)) {
                    try { ledgerReady.join(); }
                    catch (Throwable failure) {
                        report.failures.add("Ledger actor registration failed: "
                                + failure.getClass().getSimpleName() + ": " + failure.getMessage());
                    }
                    finishWithoutFixtures();
                }
                return;
            }
            boolean chunksReady = FIXTURE_CHUNKS.stream().allMatch(chunk ->
                    level.areEntitiesLoaded(chunk.pack()) && level.areEntitiesActuallyLoadedAndTicking(chunk));
            if (ledgerReady.isDone() && chunksReady) {
                if (claimed.compareAndSet(false, true)) runFixtures();
                return;
            }
            if (waitedTicks >= STARTUP_WAIT_LIMIT && claimed.compareAndSet(false, true)) {
                report.failures.add("timed out waiting for Ledger actor registration and ticking fixture chunks after "
                        + waitedTicks + " server ticks");
                finishWithoutFixtures();
            }
        }

        private void runFixtures() {
            try {
                ledgerReady.join();
                initialEntities = entityIds(level);
                fixture.guardAndSnapshot();
                placeOreFixtures(level);
                probeOrePatch(report, level);
                CopperNetworkChecks.run(level, fakePlayer(level));
                report.checks.addAll(RecipePearlChecks.run(level, fakePlayer(level)));
                ResonanceChecks.run(level, fakePlayer(level));
                report.checks.addAll(BallChecks.run(level, fakePlayer(level)));
                probeScopeOres(report, level);
                probeNativeMachines(report, level);
                probePiston(report, level, true);
                probePiston(report, level, false);
                probePearls(report, level);
                fixturePhase = 0;
            } catch (Throwable failure) {
                report.failures.add("probe aborted: " + failure.getClass().getSimpleName() + ": " + failure.getMessage());
                finishWithFixtures();
            }
        }

        private void finishWithoutFixtures() {
            restoreForceFlags();
            writeResult(server, report);
            release();
        }

        private void finishWithFixtures() {
            try {
                fixture.restore();
            } catch (Throwable failure) {
                report.failures.add("fixture restore failed: " + failure.getClass().getSimpleName() + ": " + failure.getMessage());
            }
            try {
                if (initialEntities != null) removeNewProbeEntities(level, initialEntities);
            } catch (Throwable failure) {
                report.failures.add("entity cleanup failed: " + failure.getClass().getSimpleName() + ": " + failure.getMessage());
            }
            restoreForceFlags();
            writeResult(server, report);
            release();
        }

        private void restoreForceFlags() {
            for (ChunkPos chunk : FIXTURE_CHUNKS) {
                Boolean forced = previousForceFlags.get(chunk.pack());
                if (forced == null) continue;
                try {
                    level.setChunkForced(chunk.x(), chunk.z(), forced);
                } catch (Throwable failure) {
                    report.failures.add("could not restore force-load state for " + chunk + ": " + failure);
                }
            }
            previousForceFlags.clear();
        }

        private void release() {
            if (initialEntities != null) initialEntities.clear();
            initialEntities = null;
            fixture.release();
            if (ledgerReady != null) ledgerReady = CompletableFuture.completedFuture(null);
        }
    }

    private static void placeOreFixtures(ServerLevel level) {
        Block[] mixed = {Blocks.IRON_ORE, Blocks.COAL_ORE, Blocks.COPPER_ORE, Blocks.GOLD_ORE,
                Blocks.DEEPSLATE_IRON_ORE, Blocks.DEEPSLATE_COAL_ORE, Blocks.DEEPSLATE_COPPER_ORE,
                Blocks.DEEPSLATE_GOLD_ORE};
        for (int i = 0; i < 8; i++) {
            BlockPos pos = MIXED_ORE.offset(i, i, i);
            level.setBlock(pos, mixed[i].defaultBlockState(), 3);
            OreOrigins.markNatural(level, pos);
        }
        for (int i = 0; i < 4; i++) {
            BlockPos left = BRIDGE_ORE.offset(i, 0, 0);
            BlockPos right = BRIDGE_ORE.offset(i + 5, 0, 0);
            level.setBlock(left, Blocks.IRON_ORE.defaultBlockState(), 3);
            level.setBlock(right, Blocks.COAL_ORE.defaultBlockState(), 3);
            OreOrigins.markNatural(level, left);
            OreOrigins.markNatural(level, right);
        }
        level.setBlock(BRIDGE_ORE.offset(4, 0, 0), Blocks.COPPER_ORE.defaultBlockState(), 3);

        for (int i = 0; i < 8; i++) {
            BlockPos pos = DRILL_ORE.offset(i, 0, 0);
            level.setBlock(pos, Blocks.IRON_ORE.defaultBlockState(), 3);
            OreOrigins.markNatural(level, pos);
        }
    }

    private static void probeOrePatch(ProbeReport report, ServerLevel level) {
        var mixed = new OrePatch(level, MIXED_ORE, false);
        OrePatch.Status mixedStatus = mixed.step(256);
        report.check("mixed diagonal 26-neighbour ore patch has exactly eight natural blocks",
                mixedStatus == OrePatch.Status.READY && mixed.positions.size() == 8,
                mixedStatus + ", size=" + mixed.positions.size());
        OreOrigins.markPlaced(level, MIXED_ORE);
        OrePatch.Status invalidatedStatus = mixed.validate();
        report.check("ore patch snapshot invalidates after provenance revision changes",
                invalidatedStatus == OrePatch.Status.CHANGED, invalidatedStatus.toString());
        OreOrigins.markNatural(level, MIXED_ORE);
        var rebuilt = new OrePatch(level, MIXED_ORE, false);
        OrePatch.Status rebuiltStatus = rebuilt.step(256);
        report.check("rebuilt ore patch sees the restored natural eight-block component",
                rebuiltStatus == OrePatch.Status.READY && rebuilt.positions.size() == 8,
                rebuiltStatus + ", size=" + rebuilt.positions.size());

        OrePatch.Status bridgeStatus = OrePatch.placement(level, BRIDGE_ORE);
        report.check("placed ore bridge does not join two natural four-block patches",
                bridgeStatus == OrePatch.Status.TOO_SMALL, bridgeStatus.toString());
    }

    private static void probeNativeMachines(ProbeReport report, ServerLevel level) {
        probeFurnace(report, level, FURNACE_POS, Blocks.FURNACE.defaultBlockState(),
                new ItemStack(Items.RAW_IRON, 3), Items.IRON_INGOT, "furnace");
        probeFurnace(report, level, BLAST_POS, Blocks.BLAST_FURNACE.defaultBlockState(),
                new ItemStack(Items.RAW_IRON, 3), Items.IRON_INGOT, "blast furnace");
        probeFurnace(report, level, SMOKER_POS, Blocks.SMOKER.defaultBlockState(),
                new ItemStack(Items.CHICKEN, 3), Items.COOKED_CHICKEN, "smoker");

        level.setBlock(BREWING_POS, Blocks.BREWING_STAND.defaultBlockState(), 3);
        BlockEntity rawStand = level.getBlockEntity(BREWING_POS);
        if (!(rawStand instanceof BrewingStandBlockEntity stand)) throw new ProbeAbort("brewing stand block entity missing");
        ItemStack water = new ItemStack(Items.POTION);
        water.set(DataComponents.POTION_CONTENTS, new PotionContents(Potions.WATER));
        for (int slot = 0; slot < 3; slot++) stand.setItem(slot, water.copy());
        stand.setItem(3, new ItemStack(Items.NETHER_WART));
        stand.setItem(4, new ItemStack(Items.BLAZE_POWDER));
        loadPastTime(stand, level, CLOCK_KEY, MACHINE_AGE);
        BrewingStandBlockEntity.serverTick(level, BREWING_POS, level.getBlockState(BREWING_POS), stand);
        boolean brewed = true;
        for (int slot = 0; slot < 3; slot++) {
            var contents = stand.getItem(slot).get(DataComponents.POTION_CONTENTS);
            brewed &= contents != null && contents.potion().orElse(null) == Potions.AWKWARD;
        }
        report.check("brewing stand catches up three water bottles to awkward potions", brewed,
                "slot0=" + stand.getItem(0) + ", slot1=" + stand.getItem(1) + ", slot2=" + stand.getItem(2));

        level.setBlock(CAMPFIRE_POS, Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, true), 3);
        BlockEntity rawCampfire = level.getBlockEntity(CAMPFIRE_POS);
        if (!(rawCampfire instanceof CampfireBlockEntity campfire)) throw new ProbeAbort("campfire block entity missing");
        FakePlayer cook = fakePlayer(level);
        boolean foodPlaced = campfire.placeFood(level, cook, new ItemStack(Items.CHICKEN));
        if (!foodPlaced) throw new ProbeAbort("campfire refused probe food");
        loadPastTime(campfire, level, CLOCK_KEY, MACHINE_AGE);
        Set<UUID> beforeCook = entityIds(level);
        CampfireBlockEntity.cookTick(level, CAMPFIRE_POS, level.getBlockState(CAMPFIRE_POS), campfire,
                net.minecraft.world.item.crafting.RecipeManager.createCheck(
                        net.minecraft.world.item.crafting.RecipeType.CAMPFIRE_COOKING));
        List<ItemEntity> campfireDrops = newItems(level, beforeCook);
        int cookedCount = count(campfireDrops, Items.COOKED_CHICKEN);
        report.check("campfire catches up food and drops at most four cooked items",
                cookedCount == 1 && cookedCount <= 4, "cooked chicken count=" + cookedCount);

        loadPastTime(campfire, level, CLOCK_KEY, MACHINE_AGE);
        Set<UUID> beforeFreshFood = entityIds(level);
        campfire.placeFood(level, cook, new ItemStack(Items.CHICKEN));
        CampfireBlockEntity.cookTick(level, CAMPFIRE_POS, level.getBlockState(CAMPFIRE_POS), campfire,
                net.minecraft.world.item.crafting.RecipeManager.createCheck(net.minecraft.world.item.crafting.RecipeType.CAMPFIRE_COOKING));
        report.check("fresh campfire food does not inherit an old empty interval",
                count(newItems(level, beforeFreshFood), Items.COOKED_CHICKEN) == 0, "fresh food cooked retroactively");
    }

    private static void probeFurnace(ProbeReport report, ServerLevel level, BlockPos pos, BlockState state,
                                    ItemStack input, net.minecraft.world.item.Item expected, String name) {
        var inputType = input.getItem();
        level.setBlock(pos, state, 3);
        BlockEntity raw = level.getBlockEntity(pos);
        if (!(raw instanceof AbstractFurnaceBlockEntity furnace)) throw new ProbeAbort(name + " block entity missing");
        furnace.setItem(0, input);
        furnace.setItem(1, new ItemStack(Items.COAL));
        loadPastTime(furnace, level, CLOCK_KEY, MACHINE_AGE);
        AbstractFurnaceBlockEntity.serverTick(level, pos, level.getBlockState(pos), furnace);
        ItemStack result = furnace.getItem(2);
        report.check(name + " catches up three native smelts", result.is(expected) && result.getCount() == 3,
                "output=" + result + ", fuel=" + furnace.getItem(1));
        report.check(name + " consumes bounded fuel and input", furnace.getItem(0).isEmpty()
                        && furnace.getItem(1).isEmpty(),
                "input=" + furnace.getItem(0) + ", fuel=" + furnace.getItem(1));
        furnace.clearContent();
        loadPastTime(furnace, level, CLOCK_KEY, MACHINE_AGE);
        furnace.setItem(0, new ItemStack(inputType, 3));
        furnace.setItem(1, new ItemStack(Items.COAL));
        AbstractFurnaceBlockEntity.serverTick(level, pos, level.getBlockState(pos), furnace);
        report.check(name + " fresh resources do not inherit an old empty interval",
                furnace.getItem(2).isEmpty() && furnace.getItem(0).getCount() == 3,
                "fresh output=" + furnace.getItem(2));
    }

    private static void probeScopeOres(ProbeReport report, ServerLevel level) {
        level.setBlock(SCOPE_ORE_POS, Content.ORE.defaultBlockState(), 3);
        var player = fakePlayer(level);
        var oldPosition = player.position();
        var oldView = player.getChunkTrackingView();
        var holder = new eu.pb4.polymer.virtualentity.api.ElementHolder();
        try {
            player.setPos(SCOPE_ORE_POS.getX()+.5, SCOPE_ORE_POS.getY()+.5-player.getEyeHeight(), SCOPE_ORE_POS.getZ()+.5-511);
            player.setYRot(0); player.setXRot(0);
            player.setChunkTrackingView(net.minecraft.server.level.ChunkTrackingView.of(
                    ChunkPos.containing(player.blockPosition()), 32));
            new eu.pb4.polymer.virtualentity.api.attachment.ManualAttachment(holder, level, player::position);
            holder.startWatching(player);
            var scope = new ScopeOres(player, holder);
            for (int step = 0; step < 100; step++) scope.tick();
            boolean found = holder.getElements().stream().anyMatch(element ->
                    element instanceof eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement display
                    && Govnoshevanie2.id("scope_ore_marker").equals(display.getItem().get(DataComponents.ITEM_MODEL))
                    && display.getOverridePos().equals(Vec3.atCenterOf(SCOPE_ORE_POS)));
            report.check("scope scans tracked ore 511 blocks away without loading chunks", found,
                    "markers=" + holder.getElements().size());
            player.setChunkTrackingView(net.minecraft.server.level.ChunkTrackingView.EMPTY);
            scope.tick();
            report.check("scope removes ore volumes when chunks leave the viewer's tracking view",
                    holder.getElements().isEmpty(), "remaining markers=" + holder.getElements().size());
        } finally {
            holder.destroy();
            player.setPos(oldPosition); player.setChunkTrackingView(oldView);
        }
    }

    private static void probeLivingDrill(ProbeReport report, ServerLevel level) {
        long eightOreWork = DrillProductionData.accruedWork(0, 600, 8);
        long sixteenOreWork = DrillProductionData.accruedWork(0, 300, 16);
        long speedChangedWork = DrillProductionData.accruedWork(
                DrillProductionData.accruedWork(0, 300, 8), 300, 16);
        report.check("drill rate scales with ore count and preserves progress across speed changes",
                eightOreWork == DrillProductionData.WORK_PER_ROLL
                        && sixteenOreWork == DrillProductionData.WORK_PER_ROLL * 1L
                        && speedChangedWork == DrillProductionData.WORK_PER_ROLL + 2_400,
                "8-ore/600=" + eightOreWork + ", 16-ore/300=" + sixteenOreWork
                        + ", mixed-rate/600=" + speedChangedWork);
        FakePlayer placer = fakePlayer(level);
        placer.setYRot(90.0f); // Looks west; the block stores the opposite direction, east.
        ItemStack drillItem = new ItemStack(Content.LIVING_DRILL_ITEM);
        placer.setItemInHand(InteractionHand.MAIN_HAND, drillItem);
        BlockState offPatchState = Content.LIVING_DRILL.getStateForPlacement(
                context(placer, drillItem, FAILED_DRILL_POS));
        report.check("living drill placement is allowed off a valid patch", offPatchState != null,
                String.valueOf(offPatchState));
        if (offPatchState == null) return;
        level.setBlock(FAILED_DRILL_POS, offPatchState, 3);
        BlockEntity offPatchRaw = level.getBlockEntity(FAILED_DRILL_POS);
        if (!(offPatchRaw instanceof LivingDrillBlockEntity offPatchDrill))
            throw new ProbeAbort("off-patch living drill block entity missing");
        Set<UUID> beforeOffPatchWake = entityIds(level);
        offPatchDrill.wake(level);
        report.check("off-patch living drill stays inert", count(newItems(level, beforeOffPatchWake), Items.RAW_IRON) == 0,
                "off-patch drill produced raw iron");
        report.check("valid drill placement faces east", offPatchState
                        .getValue(BlockStateProperties.HORIZONTAL_FACING) == Direction.EAST,
                String.valueOf(offPatchState));

        List<BlockPos> initialDrills = List.of(DRILL_POS, DRILL_POS_2, DRILL_POS_3);
        for (BlockPos pos : initialDrills) level.setBlock(pos, offPatchState, 3);
        for (BlockPos pos : initialDrills) if (!(level.getBlockEntity(pos) instanceof LivingDrillBlockEntity))
            throw new ProbeAbort("living drill block entity missing at " + pos);

        long now = level.getGameTime();
        OrePatch initialPatch = new OrePatch(level, DRILL_ORE, false);
        OrePatch.Status patchStatus = initialPatch.step(256);
        if (patchStatus != OrePatch.Status.READY || initialPatch.positions.size() != 8)
            throw new ProbeAbort("drill fixture failed to form a natural eight-ore patch: "
                    + patchStatus + ", size=" + initialPatch.positions.size());
        long patchKey = initialPatch.patchKey();
        long agedCursor = DrillProductionData.cursor(level, patchKey, now - 1_800);
        report.check("shared patch cursor is aged by three production intervals", agedCursor == now - 1_800,
                "cursor=" + agedCursor + ", expected=" + (now - 1_800));
        var initialProduction = DrillProductionData.update(level, patchKey, now, initialPatch.positions.size(), initialPatch.averageHardnessMilli());
        report.check("eight ores accumulate one roll per 600 ticks", initialProduction.due() == 3,
                "due=" + initialProduction.due() + ", credit=" + initialProduction.credit());
        long expectedSequence = initialProduction.sequence() + 3;

        Set<UUID> beforeCatchup = entityIds(level);
        int wakePasses = 0;
        while (DrillProductionData.update(level, patchKey, now, 8, DrillWorkRate.BASELINE_HARDNESS_MILLI).due() > 0 && wakePasses++ < 24) {
            for (BlockPos pos : initialDrills) ((LivingDrillBlockEntity)level.getBlockEntity(pos)).wake(level);
        }
        List<ItemEntity> catchupDrops = newItems(level, beforeCatchup);
        int totalCatchupIron = count(catchupDrops, Items.RAW_IRON);
        int eastCatchupIron = countEastOf(catchupDrops, Items.RAW_IRON, DRILL_POS);
        long caughtUpCursor = DrillProductionData.cursor(level, patchKey, now);
        report.check("three drills share three catch-up rolls for one patch",
                caughtUpCursor == now && totalCatchupIron == 3
                        && DrillProductionData.update(level, patchKey, now, 8, DrillWorkRate.BASELINE_HARDNESS_MILLI).sequence() == expectedSequence,
                "cursor=" + caughtUpCursor + ", expected=" + now + ", raw iron=" + totalCatchupIron
                        + ", passes=" + wakePasses);
        report.check("shared drill output faces east", eastCatchupIron == totalCatchupIron,
                "east raw iron=" + eastCatchupIron + ", total=" + totalCatchupIron);

        // A later drill joins the existing patch record without resetting shared progress.
        level.setBlock(DRILL_POS_4, offPatchState, 3);
        OrePatch joinedPatch = new OrePatch(level, DRILL_ORE, false);
        OrePatch.Status joinedStatus = joinedPatch.step(256);
        long joinedCursor = DrillProductionData.cursor(level, patchKey, now);
        report.check("new drill joins the existing patch cursor", joinedStatus == OrePatch.Status.READY
                        && joinedPatch.drills.contains(DRILL_POS_4.asLong()) && joinedCursor == now,
                "status=" + joinedStatus + ", candidate=" + joinedPatch.drills.contains(DRILL_POS_4.asLong())
                        + ", cursor=" + joinedCursor);

    }

    private static DrillFallback probeDrillFallback(ProbeReport report, ServerLevel level) {
        long now = level.getGameTime();
        var patch = new OrePatch(level, DRILL_ORE, false);
        if (patch.step(256) != OrePatch.Status.READY) throw new ProbeAbort("fallback patch not ready");
        long patchKey = patch.patchKey();
        // Force one pending interval, persist its winner, then remove that drill. The revision hook
        // must invalidate the old scan, and the next election must choose a remaining active drill.
        List<BlockPos> allDrills = List.of(DRILL_POS, DRILL_POS_2, DRILL_POS_3, DRILL_POS_4);
        DrillProductionData.cursor(level, patchKey, now - 600);
        long fallbackCursor = DrillProductionData.update(level, patchKey, now, patch.positions.size(), patch.averageHardnessMilli()).sequence();
        OrePatch electionPatch = new OrePatch(level, DRILL_ORE, false);
        OrePatch.Status electionStatus = electionPatch.step(256);
        BlockPos selected = null;
        int selectedCount = 0;
        for (BlockPos pos : allDrills) if (DrillProductionData.selected(level, patchKey, fallbackCursor,
                pos.asLong(), electionPatch.drills, electionPatch.drillPositions, level.getRandom())) {
            selected = pos;
            selectedCount++;
        }
        report.check("shared patch elects exactly one loaded drill", electionStatus == OrePatch.Status.READY
                        && selectedCount == 1,
                "status=" + electionStatus + ", selected=" + selectedCount);
        var productionType = net.fabricmc.fabric.impl.attachment.AttachmentRegistryImpl.get(
                Govnoshevanie2.id("living_drill_production"));
        var productionTarget = (net.fabricmc.fabric.api.attachment.v1.AttachmentTarget)level.getChunkAt(DRILL_ORE);
        roundTripProduction(productionTarget, productionType, null);
        report.check("serialized patch roll sequence survives reload",
                DrillProductionData.update(level, patchKey, now, patch.positions.size(), patch.averageHardnessMilli()).sequence() == fallbackCursor,
                "shared roll sequence changed");
        if (selected != null) report.check("serialized random winner survives reload",
                DrillProductionData.selected(level, patchKey, fallbackCursor, selected.asLong(),
                        electionPatch.drills, electionPatch.drillPositions, level.getRandom()), "winner changed");
        if (selected != null) {
            level.setBlock(selected, Blocks.AIR.defaultBlockState(), 3);
            report.check("breaking a drill invalidates the cached patch candidate list",
                    electionPatch.validate() == OrePatch.Status.CHANGED, electionPatch.validate().toString());
            OrePatch fallbackPatch = new OrePatch(level, DRILL_ORE, false);
            OrePatch.Status fallbackStatus = fallbackPatch.step(256);
            BlockPos fallback = null;
            int fallbackCount = 0;
            for (BlockPos pos : allDrills) if (!pos.equals(selected)
                    && DrillProductionData.selected(level, patchKey, fallbackCursor, pos.asLong(),
                    fallbackPatch.drills, fallbackPatch.drillPositions, level.getRandom())) {
                fallback = pos;
                fallbackCount++;
            }
            report.check("removed election winner falls back to one remaining drill",
                    fallbackStatus == OrePatch.Status.READY && fallbackCount == 1 && fallback != null,
                    "status=" + fallbackStatus + ", fallback count=" + fallbackCount);
        }
        return new DrillFallback(patchKey, fallbackCursor + 1, count(newItems(level, Set.of()), Items.RAW_IRON));
    }

    private record DrillFallback(long patch, long expectedCursor, int initialIron) {}

    private static void probeDrillExperience(ProbeReport report, ServerLevel level) {
        var extra = new LinkedHashMap<BlockPos, BlockState>();
        for (int i = 0; i < 8; i++) {
            var pos = DRILL_ORE.offset(i, 0, 1);
            var original = level.getBlockState(pos);
            if (!original.isAir()) throw new ProbeAbort("extra drill ore fixture occupied: " + pos);
            extra.put(pos, original);
        }
        try {
            for (int row = 0; row < 2; row++) for (int i = 0; i < 8; i++) {
                var pos = DRILL_ORE.offset(i, 0, row);
                level.setBlock(pos, Blocks.DIAMOND_ORE.defaultBlockState(), 3);
                OreOrigins.markNatural(level, pos);
            }
            var patch = new OrePatch(level, DRILL_ORE, false);
            if (patch.step(1024) != OrePatch.Status.READY || patch.positions.size() != 16)
                throw new ProbeAbort("16-ore XP patch not ready");
            long then = level.getGameTime() - 300;
            DrillProductionData.cursor(level, patch.patchKey(), then);
            DrillProductionData.update(level, patch.patchKey(), then, 16, patch.averageHardnessMilli());
            var before = entityIds(level);
            for (int pass = 0; pass < 3; pass++) {
                for (var pos : List.of(DRILL_POS, DRILL_POS_2, DRILL_POS_3, DRILL_POS_4))
                    if (level.getBlockEntity(pos) instanceof LivingDrillBlockEntity drill) drill.wake(level);
                if (count(newItems(level, before), Items.DIAMOND) > 0) break;
            }
            int xp = level.getEntitiesOfClass(ExperienceOrb.class, new AABB(DRILL_POS).inflate(12),
                    orb -> !before.contains(orb.getUUID())).stream().mapToInt(ExperienceOrb::getValue).sum();
            report.check("16-ore patch emits one loot roll and native XP after 300 world ticks",
                    xp >= 3 && xp <= 7 && count(newItems(level, before), Items.DIAMOND) == 1,
                    "XP=" + xp + ", diamonds=" + count(newItems(level, before), Items.DIAMOND));
        } finally {
            for (var entry : extra.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
        }
    }

    private static boolean verifyDrillFallback(ProbeReport report, ServerLevel level, DrillFallback state) {
        // Respect the shared work allowance: cached scans can consume this tick's budget.
        // Observe across native ticks and count stack totals so item merges cannot hide output.
        for (var pos : List.of(DRILL_POS, DRILL_POS_2, DRILL_POS_3, DRILL_POS_4))
            if (level.getBlockEntity(pos) instanceof LivingDrillBlockEntity drill) drill.wake(level);
        long cursor = DrillProductionData.update(level, state.patch, level.getGameTime(), 8, DrillWorkRate.BASELINE_HARDNESS_MILLI).sequence();
        if (cursor < state.expectedCursor) return false;
        int output = count(newItems(level, Set.of()), Items.RAW_IRON) - state.initialIron;
        report.check("removed election winner falls back without duplicating patch output",
                cursor == state.expectedCursor && output == 1, "sequence=" + cursor + ", raw iron=" + output);
        return true;
    }

    private static BlockPlaceContext context(FakePlayer player, ItemStack stack, BlockPos pos) {
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        return new BlockPlaceContext(player, InteractionHand.MAIN_HAND, stack, hit);
    }

    private static <T> void roundTripProduction(net.fabricmc.fabric.api.attachment.v1.AttachmentTarget target,
            net.fabricmc.fabric.api.attachment.v1.AttachmentType<T> type, Long removePatch) {
        T value = target.getAttached(type);
        if (value == null) return;
        var codec = type.persistenceCodec();
        var encoded = codec.encodeStart(com.mojang.serialization.JsonOps.INSTANCE, value).getOrThrow();
        if (removePatch != null) {
            var records = encoded.getAsJsonArray();
            for (int i = records.size() - 1; i >= 0; i--)
                if (records.get(i).getAsJsonObject().get("patch").getAsLong() == removePatch) records.remove(i);
            if (records.isEmpty()) { target.removeAttached(type); return; }
        }
        target.setAttached(type, codec.parse(com.mojang.serialization.JsonOps.INSTANCE, encoded).getOrThrow());
    }

    private static void probePiston(ProbeReport report, ServerLevel level, boolean natural) {
        var source = PISTON_POS.east();
        var destination = source.east();
        level.setBlock(PISTON_POS.below(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
        var piston = Blocks.PISTON.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST);
        level.setBlock(PISTON_POS, piston, 3);
        level.setBlock(source, Blocks.DIAMOND_ORE.defaultBlockState(), 3);
        if (natural) OreOrigins.markNatural(level, source);
        boolean triggered = piston.triggerEvent(level, PISTON_POS, 0, Direction.EAST.get3DDataValue());
        var moving = level.getBlockEntity(destination);
        if (moving instanceof PistonMovingBlockEntity entity) entity.finalTick();
        var finalState = level.getBlockState(destination);
        report.check("piston preserves " + (natural ? "natural" : "placed") + " ore provenance",
                triggered && finalState.is(Blocks.DIAMOND_ORE)
                        && OreOrigins.isNatural(level, destination, finalState) == natural,
                "triggered=" + triggered + ", state=" + finalState);
        level.setBlock(PISTON_POS, Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(PISTON_POS.below(), Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(source, Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(destination, Blocks.AIR.defaultBlockState(), 3);
    }

    private static void probePearls(ProbeReport report, ServerLevel level) {
        probePearlPair(report, level, "Q then use, one pearl", 1, false, true, false, 0);
        probePearlPair(report, level, "use then Q, one pearl", 1, false, false, true, 0);
        probePearlPair(report, level, "Q then use, stack of three", 3, false, true, false, 2);
        probePearlPair(report, level, "use then Q, stack of three", 3, false, false, true, 2);
        probePearlPair(report, level, "Q-all then use, stack of three", 3, true, true, false, 0);
        probePearlPair(report, level, "use then Q-all, stack of three", 3, true, false, true, 0);
        probeRepeatedQ(report, level);
        probeHotbarSwitch(report, level);
        FakePlayer player = fakePlayer(level);
        var before = entityIds(level);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.ENDER_PEARL, 2));
        PhantomPearls.drop(player, false);
        PhantomPearls.disconnected(player);
        report.check("pending Q settles before disconnect inventory save without duplicating a pearl",
                player.getMainHandItem().getCount() == 1 && count(newItems(level, before), Items.ENDER_PEARL) == 1,
                "held=" + player.getMainHandItem().getCount());
        settlePearlAction(player);
    }

    private static void probePearlPair(ProbeReport report, ServerLevel level, String name, int stackSize,
                                       boolean all, boolean dropFirst, boolean dropAfterUse, int expectedHeld) {
        FakePlayer player = fakePlayer(level);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.ENDER_PEARL, stackSize));
        try {
            Set<UUID> before = entityIds(level);
            if (dropFirst) PhantomPearls.drop(player, all);
            InteractionResult result = Items.ENDER_PEARL.use(level, player, InteractionHand.MAIN_HAND);
            if (dropAfterUse) PhantomPearls.drop(player, all);

            List<ItemEntity> spawnedItems = newItems(level, before);
            int phantom = count(spawnedItems, Content.PHANTOM_ENDER_PEARL);
            int droppedPearls = count(spawnedItems, Items.ENDER_PEARL);
            int thrown = level.getEntitiesOfClass(ThrownEnderpearl.class, entityBounds(level),
                    entity -> !before.contains(entity.getUUID())).size();
            int held = player.getMainHandItem().getCount();
            boolean ok = result instanceof InteractionResult.Success && phantom == 1 && thrown == 1
                    && droppedPearls == stackSize - 1 - expectedHeld && held == expectedHeld;
            report.check(name, ok, "result=" + result.getClass().getSimpleName() + ", phantom=" + phantom
                    + ", thrown=" + thrown + ", dropped pearls=" + droppedPearls + ", held=" + held);
        } finally {
            settlePearlAction(player);
        }
    }

    private static void probeRepeatedQ(ProbeReport report, ServerLevel level) {
        FakePlayer player = fakePlayer(level);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.ENDER_PEARL, 3));
        try {
            Set<UUID> before = entityIds(level);
            PhantomPearls.drop(player, false);
            PhantomPearls.drop(player, false);
            InteractionResult result = Items.ENDER_PEARL.use(level, player, InteractionHand.MAIN_HAND);
            List<ItemEntity> spawnedItems = newItems(level, before);
            int phantom = count(spawnedItems, Content.PHANTOM_ENDER_PEARL);
            int droppedPearls = count(spawnedItems, Items.ENDER_PEARL);
            int thrown = level.getEntitiesOfClass(ThrownEnderpearl.class, entityBounds(level),
                    entity -> !before.contains(entity.getUUID())).size();
            report.check("repeated Q preserves one native drop and one paired throw",
                    result instanceof InteractionResult.Success && phantom == 1 && thrown == 1
                            && droppedPearls == 1 && player.getMainHandItem().getCount() == 1,
                    "phantom=" + phantom + ", thrown=" + thrown + ", dropped pearls=" + droppedPearls
                            + ", held=" + player.getMainHandItem().getCount());
        } finally {
            settlePearlAction(player);
        }
    }

    private static void probeHotbarSwitch(ProbeReport report, ServerLevel level) {
        FakePlayer player = fakePlayer(level);
        player.getInventory().setSelectedSlot(0);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.ENDER_PEARL));
        try {
            Set<UUID> before = entityIds(level);
            PhantomPearls.drop(player, false);
            player.getInventory().setSelectedSlot(1);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.ENDER_PEARL));
            InteractionResult result = Items.ENDER_PEARL.use(level, player, InteractionHand.MAIN_HAND);
            List<ItemEntity> spawnedItems = newItems(level, before);
            int phantom = count(spawnedItems, Content.PHANTOM_ENDER_PEARL);
            int droppedPearls = count(spawnedItems, Items.ENDER_PEARL);
            report.check("hotbar switch flushes old Q without pairing a new slot's throw",
                    result instanceof InteractionResult.Success && phantom == 0 && droppedPearls == 1,
                    "phantom=" + phantom + ", dropped pearls=" + droppedPearls);
        } finally {
            settlePearlAction(player);
        }
    }

    private static FakePlayer fakePlayer(ServerLevel level) {
        FakePlayer player = FakePlayer.get(level, PROBE_ACTOR);
        player.getInventory().clearContent();
        player.getInventory().setSelectedSlot(0);
        player.getAbilities().instabuild = false;
        player.setYRot(0.0f);
        player.setXRot(0.0f);
        player.setPos(PEARL_PROBE_POS.x, PEARL_PROBE_POS.y, PEARL_PROBE_POS.z);
        return player;
    }

    private static void settlePearlAction(FakePlayer player) {
        player.getInventory().setSelectedSlot(7);
        PhantomPearls.drop(player, false);
    }

    private static void loadPastTime(BlockEntity blockEntity, ServerLevel level, String key, long age) {
        CompoundTag saved = blockEntity.saveWithoutMetadata(level.registryAccess());
        saved.putLong(key, level.getGameTime() - age);
        blockEntity.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved));
    }

    private static int count(List<ItemEntity> entities, net.minecraft.world.item.Item item) {
        int count = 0;
        for (ItemEntity entity : entities) if (entity.getItem().is(item)) count += entity.getItem().getCount();
        return count;
    }

    private static int countEastOf(List<ItemEntity> entities, net.minecraft.world.item.Item item, BlockPos origin) {
        int count = 0;
        for (ItemEntity entity : entities) {
            if (entity.getItem().is(item) && entity.getX() > origin.getX() + 0.5) count += entity.getItem().getCount();
        }
        return count;
    }

    private static Set<UUID> entityIds(ServerLevel level) {
        Set<UUID> ids = new HashSet<>();
        for (Entity entity : level.getEntitiesOfClass(Entity.class, entityBounds(level), ignored -> true)) ids.add(entity.getUUID());
        return ids;
    }

    private static List<ItemEntity> newItems(ServerLevel level, Set<UUID> existing) {
        return level.getEntitiesOfClass(ItemEntity.class, entityBounds(level),
                entity -> !existing.contains(entity.getUUID()));
    }

    private static void removeNewProbeEntities(ServerLevel level, Set<UUID> existing) {
        for (Entity entity : level.getEntitiesOfClass(Entity.class, entityBounds(level), ignored -> true)) {
            if (existing.contains(entity.getUUID())) continue;
            if (entity instanceof ItemEntity || entity instanceof ThrownEnderpearl || entity instanceof ExperienceOrb) entity.discard();
        }
    }

    private static AABB entityBounds(ServerLevel level) {
        return new AABB(-608.0, level.getMinY() - 16.0, 464.0,
                -592.0, level.getMaxY() + 16.0, 496.0);
    }

    private static void writeResult(MinecraftServer server, ProbeReport report) {
        boolean passed = report.failures.isEmpty() && !report.checks.isEmpty();
        StringBuilder json = new StringBuilder("{\n  \"status\": \"")
                .append(passed ? "PASS" : "FAIL").append("\",\n  \"checks\": ");
        appendStrings(json, report.checks);
        json.append(",\n  \"failures\": ");
        appendStrings(json, report.failures);
        json.append("\n}\n");
        Path root = server.getServerDirectory().toAbsolutePath().normalize().getParent();
        Path fallback = (root == null ? server.getServerDirectory().toAbsolutePath().normalize() : root)
                .resolve(".tools").resolve("machine-probe-result.json");
        try {
            Path requested = Path.of(System.getProperty("govnoshevanie2.machineProbeResult", fallback.toString()));
            Path output = (requested.isAbsolute() ? requested : (root == null ? fallback.getParent() : root).resolve(requested))
                    .toAbsolutePath().normalize();
            Files.createDirectories(output.toAbsolutePath().getParent());
            Files.writeString(output, json);
            System.out.println(passed ? "GV2_MACHINE_PROBE_PASS" : "GV2_MACHINE_PROBE_FAIL");
            System.out.println(json);
        } catch (Throwable failure) {
            System.out.println("GV2_MACHINE_PROBE_FAIL");
            System.out.println("Unable to write machine probe result: " + failure);
            System.out.println(json);
        }
    }

    private static void appendStrings(StringBuilder json, List<String> values) {
        json.append('[');
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) json.append(',');
            json.append("\n    \"").append(escape(values.get(i))).append('\"');
        }
        if (!values.isEmpty()) json.append('\n').append("  ");
        json.append(']');
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\r", "\\r").replace("\n", "\\n");
    }

    private static final class Fixture {
        private final ServerLevel level;
        private final Set<BlockPos> written = new LinkedHashSet<>();
        private final Map<BlockPos, BlockState> original = new LinkedHashMap<>();
        private final List<BlockPos> orePositions = new ArrayList<>();

        Fixture(ServerLevel level) {
            this.level = level;
            for (int i = 0; i < 8; i++) {
                orePositions.add(MIXED_ORE.offset(i, i, i));
                orePositions.add(DRILL_ORE.offset(i, 0, 0));
            }
            for (int i = 0; i < 4; i++) {
                orePositions.add(BRIDGE_ORE.offset(i, 0, 0));
                orePositions.add(BRIDGE_ORE.offset(i + 5, 0, 0));
            }
            orePositions.add(BRIDGE_ORE.offset(4, 0, 0));
            written.addAll(orePositions);
            written.addAll(List.of(SCOPE_ORE_POS, FURNACE_POS, BLAST_POS, SMOKER_POS,
                    BREWING_POS, CAMPFIRE_POS, PISTON_POS, PISTON_POS.below(), PISTON_POS.east(), PISTON_POS.east(2)));
            written.addAll(DRILL_BLOCK_POSITIONS);
        }

        void guardAndSnapshot() {
            Set<BlockPos> inspected = new LinkedHashSet<>(written);
            for (BlockPos pos : orePositions) {
                for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                    inspected.add(pos.offset(dx, dy, dz));
                }
            }
            for (BlockPos pos : inspected) {
                if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) {
                    throw new ProbeAbort("fixture chunk is not already loaded: " + pos);
                }
            }
            for (BlockPos pos : written) {
                BlockState state = level.getBlockState(pos);
                if (!state.isAir()) throw new ProbeAbort("fixture position is not air: " + pos + " = " + state);
                original.put(pos.immutable(), state);
            }
            for (BlockPos pos : inspected) {
                if (written.contains(pos)) continue;
                if (OreOrigins.isOre(level.getBlockState(pos))) {
                    throw new ProbeAbort("unselected ore is adjacent to probe patch: " + pos);
                }
            }
        }

        void restore() {
            for (BlockPos pos : written) {
                BlockState state = original.get(pos);
                if (state != null && !level.getBlockState(pos).equals(state)) level.setBlock(pos, state, 3);
            }
            if (original.containsKey(DRILL_POS)) {
                var type = net.fabricmc.fabric.impl.attachment.AttachmentRegistryImpl.get(
                        Govnoshevanie2.id("living_drill_production"));
                roundTripProduction((net.fabricmc.fabric.api.attachment.v1.AttachmentTarget)level.getChunkAt(DRILL_ORE),
                        type, DRILL_ORE.asLong());
            }
            for (BlockPos drillPos : DRILL_BLOCK_POSITIONS) {
                if (!original.containsKey(drillPos)) continue;
                var chunk = level.getChunkSource().getChunkNow(drillPos.getX() >> 4, drillPos.getZ() >> 4);
                if (chunk != null && chunk.getBlockTicks() instanceof LevelChunkTicks<?> ticks)
                    ticks.removeIf(tick -> tick.pos().equals(drillPos) && tick.type() == Content.LIVING_DRILL);
            }
        }

        void release() {
            written.clear();
            original.clear();
            orePositions.clear();
        }
    }

    private static final class ProbeReport {
        final List<String> checks = new ArrayList<>();
        final List<String> failures = new ArrayList<>();
        void check(String name, boolean okay, String detail) {
            (okay ? checks : failures).add(name + (okay ? "" : ": " + detail));
        }
    }

    private static final class ProbeAbort extends RuntimeException {
        ProbeAbort(String message) { super(message); }
    }
}
