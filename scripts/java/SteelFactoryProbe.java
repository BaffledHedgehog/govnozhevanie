package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Console-only paid-energy, clock-persistence and container regression for the steel furnace. */
public final class SteelFactoryProbe implements ModInitializer {
    private static final int CHUNK_X = -38, CHUNK_Z = 30, X = -600, Z = 485;
    private static final Path RESULT = Path.of(System.getProperty("gv2.factoryResult", "../.tools/steel-factory-result.json"));
    private static final int STARTUP_GRACE = 80, MAX_TICKS = 620;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> new Session(server).start()));
    }

    private static final class Session {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
        private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
        private final ChunkPos chunkPos = new ChunkPos(CHUNK_X, CHUNK_Z);
        private final long chunkKey = chunkPos.pack();
        private final boolean forcedBefore;
        private CopperNetworks.Network network;
        private SteelFurnaceBlockEntity furnace;
        private BlockPos heart, copperA, machine, rod;
        private long phaseStart, startedAt;
        private int phase, ticks;
        private boolean fixtureWritten, done;

        Session(MinecraftServer server) {
            this.server = server;
            this.level = server.overworld();
            this.forcedBefore = level.getForceLoadedChunks().contains(chunkKey);
        }

        void start() {
            if (!forcedBefore) level.setChunkForced(CHUNK_X, CHUNK_Z, true);
            ServerTickEvents.START_SERVER_TICK.register(tickingServer -> {
                if (tickingServer == server && !done && rod != null && phase >= 1 && phase != 3
                        && level.hasChunkAt(rod)) {
                    // Keep the native powered-rod fixture stable; vanilla otherwise schedules its normal
                    // short auto-off tick. The deliberate unpaid interval (phase 3) skips this hold.
                    level.getBlockTicks().clearArea(new BoundingBox(rod));
                }
            });
            ServerTickEvents.END_SERVER_TICK.register(this::tick);
            ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
                if (stopping == server && !done) { fail("server stopped before factory probe completed"); finish(); }
            });
            System.out.println("GV2_STEEL_FACTORY waiting for fixture chunk");
        }

        private void tick(MinecraftServer tickingServer) {
            if (done || tickingServer != server) return;
            if (++ticks > MAX_TICKS) { fail("probe exceeded " + MAX_TICKS + " ticks"); finish(); return; }
            if (ticks <= STARTUP_GRACE) return;
            try {
                switch (phase) {
                    case 0 -> prepare();
                    case 1 -> awaitStablePower();
                    case 2 -> awaitHalfProgress();
                    case 3 -> awaitGap();
                    case 4 -> awaitRestart();
                    case 5 -> awaitCraft();
                    default -> throw new IllegalStateException("unknown phase " + phase);
                }
            } catch (Throwable error) {
                fail(error.getClass().getSimpleName() + ": " + error.getMessage());
                finish();
            }
        }

        private void prepare() {
            if (level.getChunkSource().getChunkNow(CHUNK_X, CHUNK_Z) == null) return;
            network = CopperNetworks.get(level);
            require(network != null, "CopperNetworks is initialized for the fixture level");
            int y = level.getMaxY() - 8;
            heart = new BlockPos(X, y, Z);
            copperA = heart.east();
            machine = heart.east(2);
            rod = copperA.above();
            var positions = List.of(heart, copperA, machine, rod);
            for (BlockPos pos : positions) {
                if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null)
                    throw new IllegalStateException("fixture unexpectedly crosses an unloaded chunk: " + pos);
                BlockState old = level.getBlockState(pos);
                if (!old.isAir() || level.getBlockEntity(pos) != null || network.data.nodes.containsKey(pos.asLong())
                        || network.data.terminals.containsKey(pos.asLong()))
                    throw new IllegalStateException("fixture position is occupied or retained by copper data: " + pos + " = " + old);
                originals.put(pos.immutable(), old);
            }
            fixtureWritten = true;
            level.setBlock(heart, Content.MECHANISM_HEART.defaultBlockState(), 3);
            var copper = Blocks.COPPER_BLOCK.weathering().unaffected().defaultBlockState();
            level.setBlock(copperA, copper, 3);
            level.setBlock(machine, Content.STEEL_FURNACE.defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH), 3);
            level.setBlock(rod, Blocks.LIGHTNING_ROD.weathering().unaffected().defaultBlockState()
                    .setValue(BlockStateProperties.FACING, Direction.UP)
                    .setValue(BlockStateProperties.POWERED, true), 3);
            furnace = (SteelFurnaceBlockEntity) level.getBlockEntity(machine);
            require(furnace != null, "steel furnace block creates its native two-slot block entity");
            for (int i = 0; i < 12; i++) network.tick();
            phase = 1;
            phaseStart = level.getGameTime();
            System.out.println("GV2_STEEL_FACTORY fixture placed at " + heart + " through " + rod);
        }

        private void awaitStablePower() {
            if (level.getGameTime() - phaseStart > 40) throw new AssertionError("copper source did not stabilize");
            int voltage = CopperNetworks.voltage(level, copperA);
            if (voltage != 1000) return;
            require(voltage == 1000, "native powered lightning rod supplies 1000 energy");
            require(furnace.progress() == 0 && furnace.isEmpty(), "factory without inputs consumes no energy or time");
            require(CopperNetworks.voltage(level, copperA) == 1000, "failed no-input work refunds the full energy reservation");
            checkInputRoutingAndMenu();
            furnace.setItem(0, new ItemStack(Items.COAL, 2));
            furnace.setItem(1, new ItemStack(Items.IRON_INGOT));
            furnace.setChanged();
            phase = 2;
            phaseStart = level.getGameTime();
        }

        private void checkInputRoutingAndMenu() {
            require(furnace.getContainerSize() == 2 && furnace.machineInputSlot(new ItemStack(Items.COAL)) == 0
                            && furnace.machineInputSlot(new ItemStack(Items.IRON_INGOT)) == 1
                            && furnace.machineInputSlot(new ItemStack(Items.DIRT)) == -1,
                    "machine input routing accepts coal-family fuel and iron only in their native slots");
            require(furnace.getSlotsForFace(Direction.UP).length == 2
                            && furnace.canPlaceItemThroughFace(0, new ItemStack(Items.COAL), Direction.UP)
                            && furnace.canPlaceItemThroughFace(1, new ItemStack(Items.IRON_INGOT), Direction.UP)
                            && !furnace.canPlaceItem(1, new ItemStack(Items.COAL))
                            && !furnace.canPlaceItem(0, new ItemStack(Items.IRON_INGOT)),
                    "all machine faces expose the two correctly typed input slots");
            var profile = new GameProfile(UUID.randomUUID(), "FactoryProbe");
            ProbeActors.create(level, profile);
            var actor = new net.minecraft.server.level.ServerPlayer(server, level, profile,
                    net.minecraft.server.level.ClientInformation.createDefault());
            new ProbePackets(actor);
            actor.setPos(machine.getX() + .5, machine.getY() + .5, machine.getZ() + .5);
            actor.initInventoryMenu();
            try {
                require(actor.openMenu(furnace).isPresent(), "native factory input menu opens");
                var slots = actor.containerMenu.slots;
                require(slots.size() == 45 && slots.get(0).container == furnace && slots.get(1).container == furnace,
                        "menu has exactly two real factory slots and the normal player inventory");
                for (int slot = 2; slot < 9; slot++)
                    require(!slots.get(slot).mayPlace(new ItemStack(Items.COAL))
                                    && !slots.get(slot).mayPlace(new ItemStack(Items.IRON_INGOT))
                                    && !slots.get(slot).mayPickup(actor),
                            "unused menu slot " + slot + " is disabled for insertion and pickup");
                require(slots.get(0).getMaxStackSize() == 64 && slots.get(1).getMaxStackSize() == 64,
                        "both native input slots retain 64-item stack limits");
            } finally {
                level.removePlayerImmediately(actor, Entity.RemovalReason.DISCARDED);
            }
        }

        private void awaitHalfProgress() {
            if (furnace.progress() >= 100) {
                require(furnace.progress() == 100, "factory reaches halfway after 100 paid ticks");
                require(furnace.getItem(0).getCount() == 2 && furnace.getItem(1).getCount() == 1,
                        "halfway production leaves inputs untouched");
                var saved = furnace.saveWithFullMetadata(level.registryAccess());
                BlockEntity restored = BlockEntity.loadStatic(machine, level.getBlockState(machine), saved, level.registryAccess());
                require(restored instanceof SteelFurnaceBlockEntity, "full metadata reconstructs the native factory block entity");
                restored.setLevel(level);
                var copy = (SteelFurnaceBlockEntity) restored;
                require(copy.progress() == 100 && copy.getItem(0).getCount() == 2 && copy.getItem(1).getCount() == 1,
                        "paid clock and both input stacks survive block entity save/reload");
                var off = level.getBlockState(rod).setValue(BlockStateProperties.POWERED, false);
                level.setBlock(rod, off, 3);
                phaseStart = level.getGameTime();
                phase = 3;
            } else if (level.getGameTime() - phaseStart > 130) {
                throw new AssertionError("factory failed to reach halfway under 1000-energy supply: voltage="
                        + CopperNetworks.voltage(level, copperA) + ", rodPowered="
                        + level.getBlockState(rod).getValue(BlockStateProperties.POWERED) + ", progress=" + furnace.progress());
            }
        }

        private void awaitGap() {
            if (level.getGameTime() - phaseStart < 3) return;
            require(furnace.progress() == 0, "three unpaid ticks cancel partial production progress");
            require(furnace.getItem(0).getCount() == 2 && furnace.getItem(1).getCount() == 1,
                    "power loss does not consume coal or iron");
            require(newFactoryDrops().isEmpty(), "power loss before completion emits no steel ingot");
            level.setBlock(rod, level.getBlockState(rod).setValue(BlockStateProperties.POWERED, true), 3);
            phaseStart = level.getGameTime();
            phase = 4;
        }

        private void awaitRestart() {
            if (furnace.progress() > 0) {
                startedAt = level.getGameTime();
                require(furnace.progress() == 1, "re-powered factory restarts from zero");
                require(CopperNetworks.voltage(level, copperA) == 800,
                        "factory reserves exactly 200 from the 1000-energy lightning source");
                phase = 5;
            } else if (level.getGameTime() - phaseStart > 45) {
                throw new AssertionError("factory did not resume after lightning rod repowered");
            }
        }

        private void awaitCraft() {
            List<ItemEntity> outputs = newFactoryDrops();
            if (!outputs.isEmpty()) {
                require(outputs.size() == 1 && outputs.getFirst().getItem().getCount() == 1,
                        "fresh 200 paid ticks emit exactly one steel ingot");
                require(level.getGameTime() - startedAt + 1 == SteelFurnaceBlockEntity.DURATION,
                        "one output is emitted on the 200th fresh paid tick");
                require(furnace.getItem(0).isEmpty() && furnace.getItem(1).isEmpty() && furnace.progress() == 0,
                        "completed production consumes two coal and one iron exactly once");
                checkBreakDrops();
                finish();
            } else if (level.getGameTime() - startedAt > 205) {
                throw new AssertionError("fresh production did not finish within 200 paid ticks");
            }
        }

        private void checkBreakDrops() {
            furnace.setItem(0, new ItemStack(Items.COAL, 64));
            furnace.setItem(1, new ItemStack(Items.IRON_INGOT, 64));
            furnace.setChanged();
            require(level.destroyBlock(machine, true), "native block break succeeds for a loaded steel furnace");
            int coal = droppedCount(Items.COAL), iron = droppedCount(Items.IRON_INGOT);
            require(coal == 64 && iron == 64 && level.getBlockEntity(machine) == null,
                    "breaking the factory drops and clears both complete input stacks");
            for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, area())) item.discard();
            checks.add("factory break drops cleared");
        }

        private List<ItemEntity> newFactoryDrops() {
            return level.getEntitiesOfClass(ItemEntity.class, area(), entity -> entity.getItem().is(Content.STEEL_INGOT));
        }

        private int droppedCount(net.minecraft.world.item.Item item) {
            return level.getEntitiesOfClass(ItemEntity.class, area(), entity -> entity.getItem().is(item))
                    .stream().mapToInt(entity -> entity.getItem().getCount()).sum();
        }

        private AABB area() { return new AABB(machine).inflate(5); }

        private void require(boolean ok, String check) {
            if (!ok) throw new AssertionError(check);
            checks.add(check);
        }

        private void fail(String message) {
            failures.add(message);
            System.err.println("GV2_STEEL_FACTORY_FAIL " + message);
        }

        private void finish() {
            if (done) return;
            done = true;
            if (fixtureWritten) {
                for (var entry : originals.entrySet()) {
                    try {
                        BlockPos pos = entry.getKey();
                        if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null)
                            level.setBlock(pos, entry.getValue(), 3);
                    } catch (Throwable error) { fail("restore " + entry.getKey() + ": " + error); }
                }
                if (network != null) try { for (int i = 0; i < 16; i++) network.tick(); }
                catch (Throwable error) { fail("network cleanup: " + error); }
                for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, area())) item.discard();
            }
            try {
                if (!forcedBefore && level.getForceLoadedChunks().contains(chunkKey)) level.setChunkForced(CHUNK_X, CHUNK_Z, false);
            } catch (Throwable error) { fail("force-load cleanup: " + error); }
            var report = new LinkedHashMap<String, Object>();
            report.put("status", failures.isEmpty() ? "PASS" : "FAIL");
            report.put("checks", checks);
            report.put("failures", failures);
            report.put("ticks", ticks);
            try {
                Path parent = RESULT.toAbsolutePath().getParent();
                if (parent != null) Files.createDirectories(parent);
                Files.writeString(RESULT, new GsonBuilder().setPrettyPrinting().create().toJson(report));
            } catch (Throwable error) { fail("write report: " + error); }
            System.out.println("GV2_STEEL_FACTORY " + report);
            server.halt(false);
        }
    }
}
