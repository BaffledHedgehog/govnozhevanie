package dev.govnoshevanie2.async;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.govnoshevanie2.async.core.LocateExecutor;
import dev.govnoshevanie2.async.core.PendingMaps;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MapItem;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MerchantContainer;
import net.minecraft.world.inventory.MerchantResultSlot;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.Merchant;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Disposable console-only probe for async structure admission, native commands and exploration maps. */
public final class AsyncStructureProbe implements ModInitializer {
    private static final Path RESULT = Path.of("../.tools/async-structure-result.json");

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> new Session(server).start()));
    }

    private static final class Session {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final List<String> failures = new ArrayList<>();
        private final CountDownLatch workerEntered = new CountDownLatch(1);
        private final CountDownLatch releaseWorker = new CountDownLatch(1);
        private long queueStartTick, queueFinishedBase, rejectedBase;
        private long locateFinishedBase, locateFailedBase, locateStartTick;
        private long locateSubmittedBase;
        private long originFinishedBase, originFailedBase, originStartTick, mapStartTick;
        private BlockPos mapOrigin;
        private ItemStack map;
        private String pendingMapId;
        private int referenceCountBefore = -1;
        private int referenceCountAfter = -1;
        private int legacyGetterBefore = -1;
        private int legacyGetterAfter = -1;
        private int referenceObservedCalls;
        private int referenceCountAtMainHead = -1;
        private int referenceCountAtMainTail = -1;
        private int phase;
        private int heartbeatTicks;
        private boolean done;

        Session(MinecraftServer server) {
            this.server = server;
            this.level = server.overworld();
        }

        void start() {
            ServerTickEvents.END_SERVER_TICK.register(this::tick);
            verifyMerchantPickupGuard();
            LocateExecutor.start(1, false);
            queueStartTick = server.getTickCount();
            queueFinishedBase = LocateExecutor.FINISHED.get();
            rejectedBase = LocateExecutor.REJECTED.get();
            LocateExecutor.Task<Integer> blocker = LocateExecutor.submit(
                "async structure probe blocker",
                () -> {
                    workerEntered.countDown();
                    try {
                        if (!releaseWorker.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("probe release timeout");
                        return 1;
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("probe blocker interrupted", e);
                    }
                }, server, ignored -> {}, () -> fail("queue blocker failed")
            );
            if (blocker == null) {
                fail("could not enqueue the queue blocker");
                finish();
                return;
            }
            for (int i = 0; i < 32; i++) {
                int value = i;
                LocateExecutor.Task<Integer> task = LocateExecutor.submit("async structure probe queued", () -> value, server, ignored -> {}, () -> {});
                if (task == null) fail("bounded queue rejected before its 32 slots were filled");
            }
            LocateExecutor.Task<Integer> overflow = LocateExecutor.submit("async structure probe overflow", () -> 0, server, ignored -> {}, () -> {});
            if (overflow != null) fail("bounded queue accepted the 34th pending search");
            if (LocateExecutor.REJECTED.get() <= rejectedBase) fail("queue rejection counter did not advance");
            phase = 1;
        }

        private void verifyMerchantPickupGuard() {
            ItemStack pendingMap = new ItemStack(Items.FILLED_MAP);
            pendingMap.set(DataComponents.MAP_ID, new net.minecraft.world.level.saveddata.maps.MapId(0));
            CompoundTag pending = new CompoundTag();
            pending.putString("id", "merchant-pickup-probe");
            CompoundTag custom = new CompoundTag();
            custom.put(PendingMaps.TAG, pending);
            CustomData.set(DataComponents.CUSTOM_DATA, pendingMap, custom);

            MerchantOffers offers = new MerchantOffers();
            offers.add(new MerchantOffer(new ItemCost(Items.EMERALD), pendingMap, 1, 1, 0.05F));
            Merchant merchant = new ProbeMerchant(offers);
            MerchantContainer container = new MerchantContainer(merchant);
            container.setItem(0, new ItemStack(Items.EMERALD));
            container.updateSellItem();
            MerchantResultSlot resultSlot = new MerchantResultSlot(null, merchant, container, 2, 0, 0);
            if (container.getActiveOffer() == null || MapLogic.pendingId(container.getItem(2)) == null) {
                fail("merchant probe did not create an active pending-map result");
                return;
            }
            int paymentBefore = container.getItem(0).getCount();
            boolean mayPickup;
            try {
                mayPickup = resultSlot.mayPickup(null);
            } catch (Throwable error) {
                fail("merchant result slot guard did not intercept pending-map pickup: " + error);
                return;
            }
            if (mayPickup) fail("merchant result slot allowed purchase of a pending map");
            if (container.getItem(0).getCount() != paymentBefore) fail("pending map pickup consumed the emerald payment");
        }

        private void tick(MinecraftServer current) {
            if (done) return;
            try {
                switch (phase) {
                    case 1 -> waitForQueueDrain();
                    case 2 -> waitForLocate();
                    case 3 -> startMapStructureSearch();
                    case 4 -> waitForMapOrigin();
                    case 5 -> waitForMapCompletion();
                    default -> { }
                }
            } catch (Throwable error) {
                fail("probe exception: " + error);
                finish();
            }
        }

        private void waitForQueueDrain() throws CommandSyntaxException {
            long elapsed = server.getTickCount() - queueStartTick;
            if (elapsed >= 5 && workerEntered.getCount() == 0) {
                heartbeatTicks = (int) elapsed;
                releaseWorker.countDown();
            }
            if (elapsed > 100) {
                releaseWorker.countDown();
                fail("server tick heartbeat stopped while a locator worker was busy");
                finish();
                return;
            }
            if (LocateExecutor.FINISHED.get() >= queueFinishedBase + 33) {
                if (heartbeatTicks < 5) fail("server did not advance five ticks with the worker blocked");
                LocateExecutor.start(AsyncStructureSearch.config().threads, AsyncStructureSearch.config().logSearches);
                runLocateCommand();
            }
        }

        private void runLocateCommand() throws CommandSyntaxException {
            locateFinishedBase = LocateExecutor.FINISHED.get();
            locateFailedBase = LocateExecutor.FAILED.get();
            locateSubmittedBase = LocateExecutor.SUBMITTED.get();
            locateStartTick = server.getTickCount();
            var dispatcher = server.getCommands().getDispatcher();
            int commandResult = dispatcher.execute(dispatcher.parse(
                "locate structure minecraft:shipwreck", server.createCommandSourceStack()
            ));
            if (commandResult != 0) fail("/locate did not return immediate result 0: " + commandResult);
            if (LocateExecutor.SUBMITTED.get() <= locateSubmittedBase) fail("/locate did not submit an async structure search");
            phase = 2;
        }

        private void waitForLocate() {
            long elapsed = server.getTickCount() - locateStartTick;
            if (LocateExecutor.FINISHED.get() > locateFinishedBase) {
                if (LocateExecutor.FAILED.get() > locateFailedBase) fail("/locate search failed");
                phase = 3;
                startMapStructureSearch();
            } else if (LocateExecutor.FAILED.get() > locateFailedBase) {
                fail("/locate search failed");
                finish();
            } else if (elapsed > 1400) {
                fail("/locate search did not finish within its 60 second deadline");
                finish();
            }
        }

        private void startMapStructureSearch() {
            phase = 4;
            originFinishedBase = LocateExecutor.FINISHED.get();
            originFailedBase = LocateExecutor.FAILED.get();
            originStartTick = server.getTickCount();
            boolean accepted = Locating.nearestMapStructure(
                level, StructureTags.ON_TREASURE_MAPS, BlockPos.ZERO, 100, false,
                found -> {
                    if (found == null) {
                        fail("no treasure-map structure was found for the loot-table probe");
                        finish();
                        return;
                    }
                    mapOrigin = found;
                    verifyReferenceHandoff();
                },
                () -> {
                    fail("map origin search failed");
                    finish();
                }
            ) != null;
            if (!accepted) {
                fail("could not enqueue map origin search");
                finish();
            }
        }

        private void verifyReferenceHandoff() {
            var structureTag = level.registryAccess().lookupOrThrow(Registries.STRUCTURE)
                .get(StructureTags.ON_TREASURE_MAPS).orElseThrow();
            boolean accepted = LocateExecutor.submit("structure reference probe lookup", () -> {
                var structureChunk = level.getChunkSource().getChunk(
                    mapOrigin.getX() >> 4,
                    mapOrigin.getZ() >> 4,
                    net.minecraft.world.level.chunk.status.ChunkStatus.STRUCTURE_STARTS,
                    true
                );
                for (var holder : structureTag) {
                    var candidate = structureChunk.getStartForStructure(holder.value());
                    if (candidate.isValid()) return candidate;
                }
                return null;
            }, server, start -> startStructureReferenceHandoff(start), () -> {
                fail("structure reference probe lookup failed");
                finish();
            }) != null;
            if (!accepted) {
                fail("could not enqueue structure reference probe lookup");
                finish();
            }
        }

        private void startStructureReferenceHandoff(net.minecraft.world.level.levelgen.structure.StructureStart start) {
            if (start == null) {
                fail("could not retrieve the located treasure structure start for reference probe");
                finish();
                return;
            }
            int legacyBefore = start.getReferences();
            int referencesBefore = serializedReferenceCount(start);
            legacyGetterBefore = legacyBefore;
            referenceCountBefore = referencesBefore;
            AsyncStructureReferenceState.watch(server, start);
            boolean accepted = LocateExecutor.submit("structure reference handoff probe", () -> {
                level.structureManager().addReference(start);
                return true;
            }, server, ignored -> {
                int legacyAfter = start.getReferences();
                int referencesAfter = serializedReferenceCount(start);
                legacyGetterAfter = legacyAfter;
                referenceCountAfter = referencesAfter;
                referenceObservedCalls = AsyncStructureReferenceState.observedCalls();
                referenceCountAtMainHead = AsyncStructureReferenceState.referencesAtHead();
                referenceCountAtMainTail = AsyncStructureReferenceState.referencesAtTail();
                if (referencesAfter != referencesBefore + 1) fail("serialized structure reference count was " + referencesBefore + " before and " + referencesAfter + " after addReference");
                if (!AsyncStructureReferenceState.observedServerThread()) fail("StructureStart.addReference ran off the server thread");
                AsyncStructureReferenceState.clear();
                generatePendingMap();
            }, () -> {
                AsyncStructureReferenceState.clear();
                fail("structure reference handoff probe failed");
                finish();
            }) != null;
            if (!accepted) {
                AsyncStructureReferenceState.clear();
                fail("could not enqueue structure reference handoff probe");
                finish();
            }
        }

        private int serializedReferenceCount(net.minecraft.world.level.levelgen.structure.StructureStart start) {
            return start.createTag(
                net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext.fromLevel(level),
                start.getChunkPos()
            ).getInt("references").orElse(0);
        }

        private void generatePendingMap() {
            ResourceKey<LootTable> tableKey = ResourceKey.create(
                Registries.LOOT_TABLE, Identifier.fromNamespaceAndPath("minecraft", "chests/shipwreck_map")
            );
            LootTable table = server.reloadableRegistries().getLootTable(tableKey);
            LootParams params = new LootParams.Builder(level)
                .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(mapOrigin))
                .create(LootContextParamSets.CHEST);
            map = table.getRandomItems(params).stream()
                .filter(stack -> stack.getItem() instanceof MapItem && stack.has(DataComponents.MAP_ID))
                .findFirst().orElse(null);
            if (map == null) {
                fail("shipwreck_map loot did not return a map with MAP_ID");
                finish();
                return;
            }
            pendingMapId = MapLogic.pendingId(map);
            if (pendingMapId == null) {
                fail("exploration_map function did not leave a pending map id");
                finish();
                return;
            }
            var pendingDecorations = map.get(DataComponents.MAP_DECORATIONS);
            if (pendingDecorations != null && pendingDecorations.decorations().containsKey("+"))
                fail("pending map already has its target decoration");

            // Simulate a stop/restart between pending-stack creation and result publication.
            LocateExecutor.stop();
            PendingMaps.clear();
            MapLogic.clearTransient();
            LocateExecutor.start(AsyncStructureSearch.config().threads, AsyncStructureSearch.config().logSearches);
            if (!MapLogic.resolve(map, level, null)) fail("pending map did not restart its search");
            if (!pendingMapId.equals(MapLogic.pendingId(map))) fail("restart changed the pending map id");
            mapStartTick = server.getTickCount();
            phase = 5;
        }

        private void waitForMapOrigin() {
            long elapsed = server.getTickCount() - originStartTick;
            if (LocateExecutor.FINISHED.get() > originFinishedBase) {
                if (LocateExecutor.FAILED.get() > originFailedBase) fail("map origin search failed");
            } else if (elapsed > 1400) {
                fail("map origin search did not finish within its 60 second deadline");
                finish();
            }
        }

        private void waitForMapCompletion() {
            MapLogic.resolve(map, level, null);
            if (MapLogic.pendingId(map) == null) {
                if (map.isEmpty()) {
                    fail("restarted exploration map was discarded without a target");
                } else {
                    MapItemSavedData data = level.getMapData(map.get(DataComponents.MAP_ID));
                    var decorations = map.get(DataComponents.MAP_DECORATIONS);
                    if (!(map.getItem() instanceof MapItem)) fail("completed exploration item is not a map");
                    if (data == null) fail("native map SavedData was not registered for MAP_ID");
                    if (decorations == null || !decorations.decorations().containsKey("+")) fail("completed map is missing its target decoration");
                }
                finish();
            } else if (server.getTickCount() - mapStartTick > 1400) {
                fail("restarted exploration map did not finish within its deadline/backoff window");
                finish();
            }
        }

        private void fail(String message) {
            failures.add(message);
            System.err.println("GV2_ASYNC_STRUCTURE_PROBE_FAIL " + message);
        }

        private void finish() {
            if (done) return;
            done = true;
            releaseWorker.countDown();
            LocateExecutor.stop();
            PendingMaps.clear();
            MapLogic.clearTransient();
            LocateExecutor.start(AsyncStructureSearch.config().threads, AsyncStructureSearch.config().logSearches);
            JsonObject report = new JsonObject();
            report.addProperty("status", failures.isEmpty() ? "PASS" : "FAIL");
            report.addProperty("queueCapacity", 32);
            report.addProperty("queueHeartbeatTicks", heartbeatTicks);
            report.addProperty("mapRestartPendingId", pendingMapId);
            report.addProperty("referenceCountBefore", referenceCountBefore);
            report.addProperty("referenceCountAfter", referenceCountAfter);
            report.addProperty("legacyGetterBefore", legacyGetterBefore);
            report.addProperty("legacyGetterAfter", legacyGetterAfter);
            report.addProperty("referenceObservedCalls", referenceObservedCalls);
            report.addProperty("legacyGetterAtMainHead", referenceCountAtMainHead);
            report.addProperty("legacyGetterAtMainTail", referenceCountAtMainTail);
            report.add("failures", new Gson().toJsonTree(failures));
            try {
                Files.writeString(RESULT, report.toString());
                System.out.println("GV2_ASYNC_STRUCTURE_PROBE " + report);
            } catch (Exception error) {
                System.err.println("GV2_ASYNC_STRUCTURE_PROBE_FAIL write result: " + error);
            }
        }
    }

    private static final class ProbeMerchant implements Merchant {
        private final MerchantOffers offers;
        private Player tradingPlayer;

        ProbeMerchant(MerchantOffers offers) { this.offers = offers; }
        @Override public void setTradingPlayer(Player player) { tradingPlayer = player; }
        @Override public Player getTradingPlayer() { return tradingPlayer; }
        @Override public MerchantOffers getOffers() { return offers; }
        @Override public void overrideOffers(MerchantOffers value) { offers.clear(); offers.addAll(value); }
        @Override public void notifyTrade(MerchantOffer offer) {}
        @Override public void notifyTradeUpdated(ItemStack stack) {}
        @Override public int getVillagerXp() { return 0; }
        @Override public void overrideXp(int xp) {}
        @Override public boolean showProgressBar() { return false; }
        @Override public SoundEvent getNotifyTradeSound() { return null; }
        @Override public boolean isClientSide() { return false; }
        @Override public boolean stillValid(Player player) { return true; }
    }
}
