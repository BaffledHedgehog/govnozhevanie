package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundContainerClosePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.ticks.LevelChunkTicks;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Console-only scheduled-tick and interruption regression probe for carried block entities. */
public final class PistonDropperRaceProbe implements ModInitializer {
    private static final int X0 = 5, X1 = 11, Z0 = 6, Z1 = 10, FLOOR_Y = 299;
    private static final BlockPos DROP_POS = new BlockPos(8, FLOOR_Y + 1, 8);
    private static final BlockPos PISTON_POS = new BlockPos(7, FLOOR_Y + 1, 8);
    private static final BlockPos DEST_POS = DROP_POS.east();
    private static final BlockPos FLOOR_POWER = PISTON_POS.below();
    private static final BlockPos DROP_POWER = DROP_POS.below();
    private static final Path RESULT = Path.of(System.getProperty("gv2.pistonRaceReport", "../.tools/piston-race-result.json"));
    private static final int MAX_CASE_TICKS = 24;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> new Session(server).start());
    }

    private record RaceCase(Block block, String name, int triggerOffset) {}

    private static final class ActiveRace {
        final RaceCase test;
        final long due;
        long triggerAt;
        int age;
        boolean triggered, sawMoving;

        ActiveRace(RaceCase test, long due) { this.test = test; this.due = due; }
    }

    private static final class Session {
        final MinecraftServer server;
        final ServerLevel level;
        final Map<BlockPos, BlockState> original = new LinkedHashMap<>();
        final Set<UUID> foreignItems = new HashSet<>(), ownedItems = new HashSet<>();
        final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
        final List<RaceCase> races = List.of(
                new RaceCase(Blocks.DISPENSER, "dispenser_tick_queued_before_move", 4),
                new RaceCase(Blocks.DROPPER, "dropper_tick_queued_before_move", 4),
                new RaceCase(Blocks.DISPENSER, "dispenser_tick_during_move", 1),
                new RaceCase(Blocks.DROPPER, "dropper_tick_during_move", 1),
                new RaceCase(Blocks.DISPENSER, "dispenser_tick_at_completion", 2),
                new RaceCase(Blocks.DROPPER, "dropper_tick_at_completion", 2));
        boolean wasForced, done, setup, guiStarted, guiDone, barrelBreakDone, shulkerBreakDone, playerBreakDone, pulseStarted;
        int ticks, raceIndex, pulseAge;
        ActiveRace race;
        ServerPlayer menuActor;
        boolean menuActorOp;
        ProbePackets menuPackets;

        Session(MinecraftServer server) { this.server = server; this.level = server.overworld(); }

        void start() {
            long key = new ChunkPos(0, 0).pack();
            wasForced = level.getForceLoadedChunks().contains(key);
            if (!wasForced) level.setChunkForced(0, 0, true);
            ServerTickEvents.END_SERVER_TICK.register(this::tick);
            ServerLifecycleEvents.SERVER_STOPPING.register(s -> {
                if (s == server && !done) { fail("server stopped before probe completion"); finish(); }
            });
            System.out.println("GV2_PISTON_RACE_PROBE waiting for bounded fixture chunk");
        }

        void tick(MinecraftServer current) {
            if (current != server || done) return;
            if (++ticks > 120) { fail("probe exceeded 120 staged server ticks"); finish(); return; }
            if (level.getChunkSource().getChunkNow(0, 0) == null) return;
            try {
                if (!setup) { setup(); return; }
                if (raceIndex < races.size()) { tickRace(); return; }
                if (!guiDone) { runGuiMove(); return; }
                if (!barrelBreakDone) { runBarrelBreak(); return; }
                if (!shulkerBreakDone) { runShulkerBreak(); return; }
                if (!playerBreakDone) { runPlayerBreaks(); return; }
                if (!pulseStarted) { startRapidPulse(); return; }
                checkRapidPulse();
            } catch (Throwable error) {
                error.printStackTrace();
                fail(error.getClass().getSimpleName() + ": " + error.getMessage());
                finish();
            }
        }

        void setup() {
            // Verify every fixture position is original air before installing even the floor.
            for (int x = X0; x <= X1; x++) for (int z = Z0; z <= Z1; z++)
                for (int y = FLOOR_Y; y <= FLOOR_Y + 2; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    BlockState state = level.getBlockState(pos);
                    if (!state.isAir() || level.getBlockEntity(pos) != null)
                        throw new IllegalStateException("fixture is not empty at " + pos + ": " + state);
                    original.put(pos, state);
                }
            for (ItemEntity entity : fixtureItems()) foreignItems.add(entity.getUUID());
            for (int x = X0; x <= X1; x++) level.setBlock(new BlockPos(x, FLOOR_Y, 8), Blocks.STONE.defaultBlockState(), 3);
            setup = true;
            checks.add("fixture air and block-entity absence checked before floor placement");
        }

        void tickRace() {
            if (race == null) { startRace(races.get(raceIndex)); return; }
            race.age++;
            if (!race.triggered && level.getGameTime() >= race.triggerAt) {
                BlockState piston = level.getBlockState(PISTON_POS);
                level.setBlock(FLOOR_POWER, Blocks.REDSTONE_BLOCK.defaultBlockState(), 2);
                boolean moved = piston.triggerEvent(level, PISTON_POS, 0, Direction.EAST.get3DDataValue());
                require(moved, race.test.name + ": native extension event accepted");
                race.triggered = true;
            }
            if (level.getBlockEntity(DEST_POS) instanceof PistonMovingBlockEntity) {
                race.sawMoving = true;
                String movingCheck = race.test.name + ": observed native moving-block phase";
                if (!checks.contains(movingCheck)) checks.add(movingCheck);
            }

            long total = totalItemCount(Items.DIAMOND);
            long inContainers = containerItemCount(Items.DIAMOND);
            long spawned = total - inContainers;
            boolean arrived = level.getBlockState(DEST_POS).is(race.test.block)
                    && !(level.getBlockEntity(DEST_POS) instanceof PistonMovingBlockEntity);
            if (arrived && total == 64 && inContainers == 63 && spawned == 1) {
                require(level.getBlockEntity(DEST_POS) instanceof Container,
                        race.test.name + ": dispenser/dropper BE arrived with one item remaining");
                require(race.sawMoving, race.test.name + ": movement used a native moving block entity");
                require(outputEntityCount(Items.DIAMOND) == 1,
                        race.test.name + ": exactly one diamond was emitted by the scheduled tick");
                checks.add(race.test.name + ": 64 total items conserved across destination slot and emitted item");
                cleanupCase();
                raceIndex++; race = null;
                return;
            }
            if (race.age > MAX_CASE_TICKS)
                throw new AssertionError(race.test.name + ": did not settle; total=" + total
                        + " container=" + inContainers + " emitted=" + spawned
                        + " due=" + race.due + " gameTime=" + level.getGameTime());
        }

        void startRace(RaceCase test) {
            preparePiston(false);
            placeDropper(test.block, Items.DIAMOND, 64);
            level.setBlock(DROP_POWER, Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
            var chunk = level.getChunkSource().getChunkNow(0, 0);
            long due = ((LevelChunkTicks<Block>) chunk.getBlockTicks()).getAll()
                    .filter(t -> t.pos().equals(DROP_POS) && t.type() == test.block)
                    .mapToLong(t -> t.triggerTick()).min()
                    .orElseThrow(() -> new AssertionError(test.name + ": vanilla redstone did not queue a block tick"));
            race = new ActiveRace(test, due);
            race.triggerAt = due - test.triggerOffset;
            require(level.getBlockTicks().hasScheduledTick(DROP_POS, test.block),
                    test.name + ": genuine LevelTicks entry is pending before movement");
            checks.add(test.name + ": vanilla redstone queued tick for game time " + due);
            if (level.getGameTime() >= race.triggerAt) {
                level.setBlock(FLOOR_POWER, Blocks.REDSTONE_BLOCK.defaultBlockState(), 2);
                level.setBlock(FLOOR_POWER, Blocks.REDSTONE_BLOCK.defaultBlockState(), 2);
            boolean moved = level.getBlockState(PISTON_POS).triggerEvent(level, PISTON_POS, 0,
                        Direction.EAST.get3DDataValue());
                require(moved, test.name + ": native extension event accepted");
                race.triggered = true;
            }
        }

        void runGuiMove() {
            if (guiStarted) {
                if (level.getBlockEntity(DEST_POS) instanceof PistonMovingBlockEntity) return;
                require(level.getBlockState(DEST_POS).is(Blocks.BARREL)
                                && level.getBlockEntity(DEST_POS) instanceof Container c
                                && c.getItem(0).getCount() == 64,
                        "barrel inventory remains intact after GUI closure and native completion");
                removeActor(); cleanupCase(); guiDone = true;
                return;
            }
            preparePiston(false);
            placeDropper(Blocks.BARREL, Items.EMERALD, 64);
            var profile=new GameProfile(UUID.randomUUID(),"GV2PistonMenu");
            ProbeActors.create(level,profile).discard();
            menuActor=new ServerPlayer(server,level,profile,net.minecraft.server.level.ClientInformation.createDefault());
            server.getPlayerList().getPlayers().add(menuActor);
            menuPackets = new ProbePackets(menuActor);
            menuActor.initInventoryMenu();
            menuActor.setPos(DROP_POS.getX() + .5, DROP_POS.getY() + .5, DROP_POS.getZ() + .5);
            BlockEntity source = level.getBlockEntity(DROP_POS);
            require(menuActor.openMenu((net.minecraft.world.MenuProvider) source).isPresent(),
                    "fake player opens barrel menu before piston move");
            int closeBefore = closePacketCount(menuPackets);
            level.setBlock(FLOOR_POWER, Blocks.REDSTONE_BLOCK.defaultBlockState(), 2);
            boolean moved = level.getBlockState(PISTON_POS).triggerEvent(level, PISTON_POS, 0,
                    Direction.EAST.get3DDataValue());
            require(moved, "GUI barrel accepts native piston movement");
            require(menuActor.containerMenu == menuActor.inventoryMenu,
                    "open barrel menu is closed before block-entity detachment");
            require(closePacketCount(menuPackets) > closeBefore,
                    "fake player receives native container-close packet during move");
            checks.add("GUI closure checked with ProbePackets on a real fake-player menu");
            guiStarted = true;
        }

        void runBarrelBreak() {
            preparePiston(false);
            placeDropper(Blocks.BARREL, Items.DIAMOND, 64);
            level.setBlock(FLOOR_POWER, Blocks.REDSTONE_BLOCK.defaultBlockState(), 2);
            boolean moved = level.getBlockState(PISTON_POS).triggerEvent(level, PISTON_POS, 0,
                    Direction.EAST.get3DDataValue());
            require(moved && level.getBlockEntity(DEST_POS) instanceof PistonMovingBlockEntity,
                    "barrel enters native moving phase before interruption");
            require(level.destroyBlock(DEST_POS, true), "in-flight barrel destruction succeeds");
            trackOwnedItems();
            require(totalItemCount(Items.DIAMOND) == 64 && containerItemCount(Items.DIAMOND) == 0,
                    "breaking in-flight barrel spills its 64 diamonds exactly once");
            checks.add("in-flight barrel destruction releases cargo once and leaves no inventory copy");
            cleanupCase(); barrelBreakDone = true;
        }

        void runShulkerBreak() {
            preparePiston(false);
            placeDropper(Blocks.SHULKER_BOX, Items.DIAMOND, 64);
            level.setBlock(FLOOR_POWER, Blocks.REDSTONE_BLOCK.defaultBlockState(), 2);
            boolean moved = level.getBlockState(PISTON_POS).triggerEvent(level, PISTON_POS, 0,
                    Direction.EAST.get3DDataValue());
            require(moved && level.getBlockState(DEST_POS).isAir()&&!(level.getBlockEntity(DROP_POS) instanceof net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity),
                    "piston destroys shulker in its original cell without creating moving cargo");
            trackOwnedItems();
            List<ItemEntity> boxes = outputEntities(Items.SHULKER_BOX);
            require(boxes.size() == 1 && boxes.getFirst().getItem().getCount() == 1,
                    "piston-destroyed shulker drops exactly one box item");
            var contents = boxes.isEmpty() ? null : boxes.getFirst().getItem().get(DataComponents.CONTAINER);
            require(contents != null && contents.nonEmptyItemCopyStream()
                            .mapToInt(stack -> stack.is(Items.DIAMOND) ? stack.getCount() : 0).sum() == 64,
                    "shulker item contains all 64 diamonds with no loose duplicate");
            require(outputEntityCount(Items.DIAMOND) == 0,
                    "piston-destroyed shulker contents are not spilled as loose diamonds");
            require(level.getBlockState(DEST_POS).isAir() && level.getBlockEntity(DEST_POS) == null,
                    "destroyed shulker leaves no invalid moving block entity");
            checks.add("native piston destruction preserves shulker one-item container component");
            cleanupCase(); shulkerBreakDone = true;
        }

        void startRapidPulse() {
            preparePiston(true);
            placeDropper(Blocks.BARREL, Items.EMERALD, 64);
            level.setBlock(FLOOR_POWER, Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
            pulseStarted = true;
            pulseAge = 0;
            checks.add("started two short redstone pulses while piston movement ticks naturally");
        }
        void runPlayerBreaks() {
            for(boolean creative:new boolean[]{false,true}){
                preparePiston(false);placeDropper(creative?Blocks.SHULKER_BOX:Blocks.BARREL,Items.DIAMOND,64);
                var profile=new GameProfile(UUID.randomUUID(),"GV2PistonBreak");ProbeActors.create(level,profile).discard();
                menuActor=new ServerPlayer(server,level,profile,net.minecraft.server.level.ClientInformation.createDefault());
                server.getPlayerList().op(new net.minecraft.server.players.NameAndId(profile));menuActorOp=true;
                menuPackets=new ProbePackets(menuActor);menuActor.initInventoryMenu();
                menuActor.setGameMode(creative?net.minecraft.world.level.GameType.CREATIVE:net.minecraft.world.level.GameType.SURVIVAL);
                menuActor.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
                menuActor.setPos(DROP_POS.getX()+.5,DROP_POS.getY(),DROP_POS.getZ()+.5);
                if(!creative){
                    level.setBlock(FLOOR_POWER,Blocks.REDSTONE_BLOCK.defaultBlockState(),2);
                    require(level.getBlockState(PISTON_POS).triggerEvent(level,PISTON_POS,0,Direction.EAST.get3DDataValue()),"player-break fixture enters native moving phase");
                }
                require(menuActor.gameMode.destroyBlock(creative?DROP_POS:DEST_POS),"native player game mode destroys the expected container");
                if(creative){var boxes=outputEntities(Items.SHULKER_BOX);
                    require(boxes.size()==1 && boxes.getFirst().getItem().get(DataComponents.CONTAINER).nonEmptyItemCopyStream().mapToInt(s->s.is(Items.DIAMOND)?s.getCount():0).sum()==64
                            && outputEntityCount(Items.DIAMOND)==0,"creative player breaking a filled shulker keeps native one-box contents");
                }else require(outputEntityCount(Items.DIAMOND)==64 && containerItemCount(Items.DIAMOND)==0,"survival player breaking an in-flight barrel releases contents exactly once");
                cleanupCase();
            }
            playerBreakDone=true;
        }

        void checkRapidPulse() {
            pulseAge++;
            if (pulseAge <= 3) level.setBlock(FLOOR_POWER, pulseAge % 2 == 1
                    ? Blocks.AIR.defaultBlockState() : Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
            else if (pulseAge == 4) level.setBlock(FLOOR_POWER, Blocks.AIR.defaultBlockState(), 3);
            if (pulseAge < 16) return;
            // Let the real piston and moving-BE tickers settle before checking ownership.
            boolean moving = fixtureBlockEntities().stream().anyMatch(PistonMovingBlockEntity.class::isInstance);
            if (moving) return;
            long items = containerItemCount(Items.EMERALD);
            require(items == 64, "rapid short pulses preserve all 64 barrel items after native tick completion");
            long barrels = fixtureBlockEntities().stream().filter(e -> e.getType().isValid(Blocks.BARREL.defaultBlockState())).count();
            require(barrels == 1, "rapid pulses leave exactly one barrel block entity");
            checks.add("rapid redstone pulses settle through ordinary server ticks without cargo duplication");
            finish();
        }

        void preparePiston(boolean sticky) {
            cleanupCase();
            Block block = sticky ? Blocks.STICKY_PISTON : Blocks.PISTON;
            level.setBlock(FLOOR_POWER, Blocks.AIR.defaultBlockState(), 2);
            level.setBlock(PISTON_POS, block.defaultBlockState()
                    .setValue(BlockStateProperties.FACING, Direction.EAST), 3);
        }

        void placeDropper(Block block, Item item, int count) {
            level.setBlock(DROP_POS, block.defaultBlockState(), 3);
            BlockEntity entity = level.getBlockEntity(DROP_POS);
            if (!(entity instanceof Container container)) throw new IllegalStateException("container BE missing for " + block);
            container.setItem(0, new ItemStack(item, count));
            entity.setChanged();
        }

        long totalItemCount(Item item) { return containerItemCount(item) + outputEntityCount(item); }

        long containerItemCount(Item item) {
            long count = 0;
            for (BlockEntity entity : fixtureBlockEntities()) if (entity instanceof Container container)
                for (int slot = 0; slot < container.getContainerSize(); slot++) {
                    ItemStack stack = container.getItem(slot);
                    if (stack.is(item)) count += stack.getCount();
                }
            if (menuActor != null) {
                ServerPlayer player = menuActor;
                for(int slot=0;slot<player.getInventory().getContainerSize();slot++){var stack=player.getInventory().getItem(slot);if(stack.is(item))count+=stack.getCount();}
            }
            return count;
        }

        long outputEntityCount(Item item) {
            return outputEntities(item).stream().mapToLong(e -> e.getItem().getCount()).sum();
        }

        List<ItemEntity> outputEntities(Item item) {
            trackOwnedItems();
            return fixtureItems().stream().filter(e -> ownedItems.contains(e.getUUID()) && e.getItem().is(item)).toList();
        }

        List<ItemEntity> fixtureItems() {
            return level.getEntitiesOfClass(ItemEntity.class,
                    new net.minecraft.world.phys.AABB(X0, FLOOR_Y, Z0, X1 + 1, FLOOR_Y + 3, Z1 + 1));
        }

        List<BlockEntity> fixtureBlockEntities() {
            List<BlockEntity> result = new ArrayList<>();
            for (int x = X0; x <= X1; x++) for (int z = Z0; z <= Z1; z++)
                for (int y = FLOOR_Y; y <= FLOOR_Y + 2; y++) {
                    BlockEntity entity = level.getBlockEntity(new BlockPos(x, y, z));
                    if (entity != null) result.add(entity);
                }
            return result;
        }

        void trackOwnedItems() {
            for (ItemEntity item : fixtureItems()) if (!foreignItems.contains(item.getUUID())) ownedItems.add(item.getUUID());
        }

        int closePacketCount(ProbePackets packets) {
            return (int) packets.sent.stream().filter(ClientboundContainerClosePacket.class::isInstance).count();
        }

        void removeActor() {
            if (menuActor == null) return;
            menuActor.closeContainer();
            if(menuActorOp){server.getPlayerList().deop(new net.minecraft.server.players.NameAndId(menuActor.getGameProfile()));menuActorOp=false;}
            server.getPlayerList().getPlayers().remove(menuActor);
            level.removePlayerImmediately(menuActor, Entity.RemovalReason.DISCARDED);
            menuActor = null; menuPackets = null;
        }

        void cleanupCase() {
            removeActor();
            // Remove only item entities created by this probe; preserve pre-existing entities.
            trackOwnedItems();
            for (ItemEntity item : fixtureItems()) if (ownedItems.contains(item.getUUID())) item.discard();
            ownedItems.clear();
            for (int x = X0; x <= X1; x++) for (int z = Z0; z <= Z1; z++)
                for (int y = FLOOR_Y + 1; y <= FLOOR_Y + 2; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!level.getBlockState(pos).isAir()) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                }
            level.setBlock(DROP_POWER, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(FLOOR_POWER, Blocks.AIR.defaultBlockState(), 3);
            for (int x = X0; x <= X1; x++) {
                BlockPos floor = new BlockPos(x, FLOOR_Y, 8);
                if (!level.getBlockState(floor).is(Blocks.STONE)) level.setBlock(floor, Blocks.STONE.defaultBlockState(), 3);
            }
            // Replacements can spill a carried inventory during native pre-remove handling.
            trackOwnedItems();
            for (ItemEntity item : fixtureItems()) if (ownedItems.contains(item.getUUID())) item.discard();
            ownedItems.clear();
        }

        void require(boolean passed, String label) {
            if (!passed) throw new AssertionError(label);
            checks.add(label);
        }

        void fail(String message) {
            failures.add(message);
            System.err.println("GV2_PISTON_RACE_FAIL " + message);
        }

        void finish() {
            if (done) return;
            done = true;
            try {
                cleanupCase();
                for (var entry : original.entrySet()) level.setBlock(entry.getKey(), entry.getValue(), 3);
            } catch (Throwable error) {
                failures.add("fixture cleanup: " + error.getClass().getSimpleName() + ": " + error.getMessage());
            }
            long key = new ChunkPos(0, 0).pack();
            if (!wasForced && level.getForceLoadedChunks().contains(key)) level.setChunkForced(0, 0, false);
            JsonObject report = new JsonObject();
            report.addProperty("status", failures.isEmpty() ? "PASS" : "FAIL");
            report.add("checks", new Gson().toJsonTree(checks));
            report.add("failures", new Gson().toJsonTree(failures));
            report.addProperty("ticks", ticks);
            try {
                Path parent = RESULT.toAbsolutePath().getParent();
                if (parent != null) Files.createDirectories(parent);
                Files.writeString(RESULT, report.toString());
            } catch (Exception error) { System.err.println("GV2_PISTON_RACE_REPORT_FAILED " + error); }
            System.out.println("GV2_PISTON_RACE_PROBE " + report);
        }
    }

}
