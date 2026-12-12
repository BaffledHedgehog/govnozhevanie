package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Focused native fixture for bounded Nether roof displacement and preservation. */
public final class NetherRoofDisplacementProbe implements ModInitializer {
    private static final Path REPORT = Path.of(System.getProperty("gv2.edgeReport", "../.tools/nether-roof-displacement.json"));
    private static final int X = 8, Z = 8, FLOOR = 180;

    private final Map<BlockPos, BlockState> original = new LinkedHashMap<>();
    private final List<String> checks = new ArrayList<>();
    private final List<String> failures = new ArrayList<>();
    private final List<Entity> owned = new ArrayList<>();
    private final Set<UUID> foreignItems = new HashSet<>();
    private MinecraftServer server;
    private ServerLevel level;
    private ServerPlayer menuPlayer, boatRider;
    private Entity boat;
    private boolean wasForced, done, fixtureOwned;
    private int phase, ticks;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            level = s.getLevel(Level.NETHER);
            if (level == null) { finish(new AssertionError("Nether dimension missing")); return; }
            long key = new ChunkPos(0, 0).pack();
            wasForced = level.getForceLoadedChunks().contains(key);
            if (!wasForced) level.setChunkForced(0, 0, true);
            ServerTickEvents.END_SERVER_TICK.register(tickServer -> {
                if (tickServer != server || done) return;
                try { tick(); } catch (Throwable failure) { finish(failure); }
            });
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> {
            if (s == server && !done) finish(new AssertionError("server stopped before displacement fixture finished"));
        });
    }

    private void tick() {
        if (++ticks>300) throw new AssertionError("displacement fixture did not become entity-accessible; phase="+phase);
        if (level.getChunkSource().getChunkNow(0, 0) == null) return;
        switch (phase) {
            case 0 -> prepare();
            case 1 -> stackAndChestCase();
            case 2 -> verifyStackAndStartBoatCase();
            case 21 -> liftBoatCase();
            case 3 -> verifyBoatAndStartHeightCase();
            case 4 -> verifyHeightFailureAndFinish();
            case 5 -> verifyBedAndFinish();
            default -> throw new AssertionError("unknown displacement probe phase " + phase);
        }
    }

    private void prepare() {
        for (ItemEntity entity : fixtureItems()) foreignItems.add(entity.getUUID());
        menuPlayer = actor("GV2RoofMenu", 8.5, FLOOR + 4, 8.5);
        boatRider = actor("GV2RoofBoat", 12.5, FLOOR + 1, 8.5);
        checks.add("fixture actors and target Nether chunk are ready");
        phase = 1; // Run the first world query on the following server tick.
    }

    private void stackAndChestCase() {
        if (!level.getEntities((Entity)null,menuPlayer.getBoundingBox().inflate(1)).contains(menuPlayer)) return;
        BlockPos bedrock = new BlockPos(X, FLOOR, Z);
        BlockPos sideBedrock = bedrock.east();
        place(bedrock, Blocks.BEDROCK.defaultBlockState());
        place(sideBedrock, Blocks.BEDROCK.defaultBlockState());
        place(bedrock.above(), Blocks.STONE.defaultBlockState());
        place(sideBedrock.above(), Blocks.STONE.defaultBlockState());
        BlockPos furnacePos = bedrock.above(2);
        place(furnacePos, Blocks.FURNACE.defaultBlockState());
        place(sideBedrock.above(2), Blocks.STONE.defaultBlockState());
        BlockPos chestA = bedrock.above(3), chestB = sideBedrock.above(3);
        reserve(chestA.above()); reserve(chestB.above());
        var chestState = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH);
        place(chestA, chestState.setValue(ChestBlock.TYPE, ChestType.LEFT));
        place(chestB, chestState.setValue(ChestBlock.TYPE, ChestType.RIGHT));
        require(level.getBlockState(chestA).getValue(ChestBlock.TYPE) != ChestType.SINGLE
                        && level.getBlockState(chestB).getValue(ChestBlock.TYPE) != ChestType.SINGLE,
                "fixture created a native paired chest");

        var furnace = level.getBlockEntity(furnacePos);
        require(furnace instanceof AbstractFurnaceBlockEntity, "furnace block entity created");
        ((AbstractFurnaceBlockEntity) furnace).setItem(0, new ItemStack(Items.IRON_INGOT, 7));
        ((net.minecraft.world.Container) level.getBlockEntity(chestA)).setItem(0, new ItemStack(Items.DIAMOND, 5));
        ((net.minecraft.world.Container) level.getBlockEntity(chestB)).setItem(0, new ItemStack(Items.EMERALD, 6));
        furnace.setChanged(); level.getBlockEntity(chestA).setChanged(); level.getBlockEntity(chestB).setChanged();
        level.scheduleTick(bedrock.above(), Blocks.STONE, 120);

        menuPlayer.setPos(8.5, FLOOR + 4, 8.5); // Feet stand on the source chest.
        var menuEntity = level.getBlockEntity(chestA);
        require(menuPlayer.openMenu((net.minecraft.world.MenuProvider) menuEntity).isPresent(),
                "native menu opened on the chest that will move");
        ((ProbePackets) menuPlayer.connection).sent.clear();
        double playerY = menuPlayer.getY();
        LevelChunk chunk = level.getChunkSource().getChunkNow(0, 0);
        require(NetherRoofDisplacement.raise(level, chunk, X, Z, FLOOR, FLOOR + 1),
                "bounded stack displacement accepted a clear destination");
        require(menuPlayer.getY() == playerY + 1.0, "player standing on moved chest was lifted exactly one block"
                + " expected="+(playerY+1)+" actual="+menuPlayer.getY()+" bounds="+menuPlayer.getBoundingBox()
                + " nearby="+level.getEntities((Entity)null,new AABB(X,FLOOR,Z,X+2,FLOOR+7,Z+1)).stream()
                    .map(e->e.getType()+":"+e.getY()).toList());
        require(menuPlayer.containerMenu == menuPlayer.inventoryMenu, "moving chest menu closed before inventory snapshot transfer");
        require(((ProbePackets) menuPlayer.connection).sent.stream().anyMatch(
                        p -> p instanceof net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket),
                "server player received native position synchronization");
        phase = 2;
    }

    private void verifyStackAndStartBoatCase() {
        BlockPos bedrock = new BlockPos(X, FLOOR, Z);
        BlockPos furnaceDest = bedrock.above(3);
        BlockPos chestADest = bedrock.above(4), chestBDest = bedrock.east().above(4);
        require(level.getBlockState(bedrock.above()).is(Blocks.BEDROCK), "roof cell filled after displacement");
        require(level.getBlockState(bedrock.above(2)).is(Blocks.STONE)
                        && level.getBlockState(bedrock.east().above(2)).is(Blocks.STONE),
                "both stone support columns moved up exactly one block");
        require(level.getBlockState(furnaceDest).is(Blocks.FURNACE), "furnace moved with the full vertical stack");
        require(level.getBlockState(chestADest).is(Blocks.CHEST) && level.getBlockState(chestBDest).is(Blocks.CHEST)
                        && level.getBlockEntity(chestADest) instanceof net.minecraft.world.Container
                        && level.getBlockEntity(chestBDest) instanceof net.minecraft.world.Container,
                "both paired chest halves arrived with native block entities");
        require(countInFixture(Items.IRON_INGOT) == 7 && countInFixture(Items.DIAMOND) == 5
                        && countInFixture(Items.EMERALD) == 6,
                "furnace and paired chest inventories are present exactly once after transfer");
        require(noNewDrops(), "block entity transfer produced no ItemEntity drops");
        require(level.getBlockTicks().hasScheduledTick(bedrock.above(2), Blocks.STONE),
                "scheduled block tick followed the moved stone");
        require(level.getBlockEntity(bedrock.above(3)) instanceof AbstractFurnaceBlockEntity
                        && level.getBlockEntity(bedrock.above(2)) == null,
                "moved furnace block entity has one owner and source position is empty");

        // Move a mounted player/boat pair into the new bedrock cell. This uses the
        // air-column path while checking each root/passenger position is shifted once.
        BlockPos boatRoof = new BlockPos(12, FLOOR, Z);
        reserve(boatRoof.above());
        place(boatRoof, Blocks.BEDROCK.defaultBlockState());
        boat = EntityTypes.OAK_BOAT.create(level, EntitySpawnReason.COMMAND);
        boat.setNoGravity(true); boat.setPos(12.5, FLOOR + 1, 8.5);
        require(level.addFreshEntity(boat), "native boat added for displacement case");
        owned.add(boat);
        boatRider.setPos(12.5, FLOOR + 1.2, 8.5);
        require(boatRider.startRiding(boat, true, true), "native player mounted the boat");
        boat.positionRider(boatRider);
        phase = 21;
    }

    private void liftBoatCase() {
        if (!level.getEntities((Entity)null,boat.getBoundingBox().inflate(2)).contains(boat)) return;
        BlockPos boatRoof = new BlockPos(12, FLOOR, Z);
        double boatY = boat.getY(), riderY = boatRider.getY();
        ((ProbePackets) boatRider.connection).sent.clear();
        require(NetherRoofDisplacement.raise(level, level.getChunkSource().getChunkNow(0, 0),
                        boatRoof.getX(), boatRoof.getZ(), FLOOR, FLOOR + 1),
                "air-column displacement accepted mounted entities");
        require(boat.getY() == boatY + 1.0 && boatRider.getY() == riderY + 1.0,
                "boat root and player passenger each moved exactly one block");
        require(boatRider.getVehicle() == boat, "passenger remained mounted after the lift");
        require(((ProbePackets) boatRider.connection).sent.stream().anyMatch(
                        p -> p instanceof net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket),
                "mounted player received native position synchronization");
        phase = 3;
    }

    private void verifyBoatAndStartHeightCase() {
        require(boat != null && !boat.isRemoved() && boatRider.getVehicle() == boat,
                "mounted boat and passenger remain live on the next server tick");
        require(boat.getY() == FLOOR + 2.0, "boat remains at its exact lifted position");
        checks.add("mounted player/boat displacement remained stable through a native tick");
        BlockPos ceiling = new BlockPos(12,FLOOR+4,Z);
        place(ceiling,Blocks.STONE.defaultBlockState());
        double boatBefore=boat.getY(), riderBefore=boatRider.getY();
        require(!NetherRoofDisplacement.raise(level,level.getChunkSource().getChunkNow(0,0),
                        12,Z,FLOOR+1,FLOOR+2),
                "new ceiling above the passenger prevents the next lift");
        require(boat.getY()==boatBefore && boatRider.getY()==riderBefore
                        && level.getBlockState(new BlockPos(12,FLOOR+2,Z)).isAir(),
                "rejected mounted lift leaves boat, passenger and roof unchanged");

        int maxY = level.getMaxY();
        BlockPos roof = new BlockPos(14, maxY - 4, Z);
        place(roof, Blocks.BEDROCK.defaultBlockState());
        place(roof.above(), Blocks.STONE.defaultBlockState());
        BlockPos furnacePos = roof.above(2);
        place(furnacePos, Blocks.FURNACE.defaultBlockState());
        ((AbstractFurnaceBlockEntity) level.getBlockEntity(furnacePos)).setItem(0, new ItemStack(Items.GOLD_INGOT, 9));
        level.getBlockEntity(furnacePos).setChanged();
        place(roof.above(3), Blocks.STONE.defaultBlockState()); // Last valid source cell; destination is outside height.
        List<BlockState> before = List.of(level.getBlockState(roof), level.getBlockState(roof.above()),
                level.getBlockState(furnacePos), level.getBlockState(roof.above(3)));
        require(!NetherRoofDisplacement.raise(level, level.getChunkSource().getChunkNow(0, 0),
                        roof.getX(), roof.getZ(), roof.getY(), roof.getY() + 1),
                "upper world boundary rejects a stack without headroom");
        require(before.equals(List.of(level.getBlockState(roof), level.getBlockState(roof.above()),
                        level.getBlockState(furnacePos), level.getBlockState(roof.above(3))))
                        && ((AbstractFurnaceBlockEntity) level.getBlockEntity(furnacePos)).getItem(0).getCount() == 9,
                "failed top-boundary preflight leaves every block and inventory unchanged");
        phase = 4;
    }

    private void verifyHeightFailureAndFinish() {
        BlockPos reversibleRoof = new BlockPos(2, FLOOR + 18, Z);
        place(reversibleRoof, Blocks.BEDROCK.defaultBlockState());
        place(reversibleRoof.above(), Blocks.STONE.defaultBlockState());
        BlockPos sideMushroomSupport = reversibleRoof.east();
        BlockPos sideMushroom = sideMushroomSupport.above();
        place(sideMushroomSupport, Blocks.BEDROCK.defaultBlockState());
        place(sideMushroom, Blocks.BROWN_MUSHROOM.defaultBlockState());
        require(NetherRoofDisplacement.raise(level, level.getChunkSource().getChunkNow(0, 0),
                        reversibleRoof.getX(), reversibleRoof.getZ(), reversibleRoof.getY(), reversibleRoof.getY() + 1),
                "ordinary displaced stack rises before roof growth");
        require(NetherRoofDisplacement.lower(level, level.getChunkSource().getChunkNow(0, 0),
                        reversibleRoof.getX(), reversibleRoof.getZ(), reversibleRoof.getY() + 1, reversibleRoof.getY()),
                "ordinary displaced stack returns when the roof falls");
        require(level.getBlockState(reversibleRoof).is(Blocks.BEDROCK)
                        && level.getBlockState(reversibleRoof.above()).is(Blocks.STONE)
                        && level.getBlockState(reversibleRoof.above(2)).isAir()
                        && level.getBlockState(sideMushroom).is(Blocks.BROWN_MUSHROOM),
                "rise and fall restore the original blocks without duplicates");
        checks.add("roof wave lowering reverses an ordinary displaced stack");

        BlockPos burialRoof = new BlockPos(7, FLOOR + 10, 12);
        place(burialRoof, Blocks.BEDROCK.defaultBlockState());
        place(burialRoof.above(), Blocks.STONE.defaultBlockState());
        NetherRoofDynamicTerrain.markInitial(level.getChunkSource().getChunkNow(0, 0),
                burialRoof.getX(), burialRoof.getZ(), burialRoof.getY(), false);
        menuPlayer.setPos(burialRoof.getX() + 0.5, burialRoof.getY() + 0.45, burialRoof.getZ() + 0.5);
        NetherRoofDynamicTerrain.repairLoadedEntity(level, menuPlayer);
        require(menuPlayer.getY() >= burialRoof.getY() + 2.0,
                "live entity with feet inside an owned roof block clears an adjacent stone ceiling");
        menuPlayer.setPos(burialRoof.getX()+.5,burialRoof.getY()+.6,burialRoof.getZ()+.5);
        require(NetherRoofDynamicTerrain.liftForInitialTerrain(level,menuPlayer,burialRoof.getY())
                        &&menuPlayer.getY()>=burialRoof.getY()+2.0,
                "initial terrain also rescues feet inside the upper half of the new bedrock surface");
        NetherRoofDynamicTerrain.clearOwnership(level.getChunkSource().getChunkNow(0, 0),
                burialRoof.getX(), burialRoof.getZ());
        checks.add("live roof burial recovery checks feet against the occupied block");

        BlockPos firstStack = new BlockPos(X,FLOOR,Z);
        require(NetherRoofDisplacement.lower(level,level.getChunkSource().getChunkNow(0,0),X,Z,FLOOR+1,FLOOR),
                "falling wave returns the paired chest and furnace stack atomically");
        require(level.getBlockEntity(firstStack.above(2)) instanceof AbstractFurnaceBlockEntity
                        &&level.getBlockState(firstStack.above(3)).is(Blocks.CHEST)
                        &&level.getBlockState(firstStack.east().above(3)).is(Blocks.CHEST)
                        &&countInFixture(Items.IRON_INGOT)==7&&countInFixture(Items.DIAMOND)==5&&countInFixture(Items.EMERALD)==6,
                "returning furnace and both chest halves preserve each inventory exactly once");
        require(level.getBlockTicks().hasScheduledTick(firstStack.above(),Blocks.STONE)&&noNewDrops(),
                "reverse transfer returns the scheduled tick without emitting inventory drops");

        BlockPos roof = new BlockPos(3, FLOOR + 30, Z);
        place(roof, Blocks.BEDROCK.defaultBlockState());
        place(roof.above(), Blocks.STONE.defaultBlockState());
        place(roof.above(2), Blocks.STONE.defaultBlockState());
        var state=Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING,Direction.NORTH);
        BlockPos a=roof.above(3), b=a.east();
        reserve(a.above()); reserve(b.above());
        place(a,state.setValue(ChestBlock.TYPE,ChestType.LEFT));
        place(b,state.setValue(ChestBlock.TYPE,ChestType.RIGHT));
        ((net.minecraft.world.Container)level.getBlockEntity(b)).setItem(0,new ItemStack(Items.DIAMOND,2));
        require(NetherRoofDisplacement.raise(level,level.getChunkSource().getChunkNow(0,0),
                        roof.getX(),roof.getZ(),roof.getY(),roof.getY()+1),
                "paired chest moves even when its other half floats above an air gap");
        require(level.getBlockState(b).isAir() && level.getBlockState(b.above()).is(Blocks.CHEST)
                        && ((net.minecraft.world.Container)level.getBlockEntity(b.above())).getItem(0).getCount()==2,
                "floating paired half and its items arrive once at the matching height");
        BlockPos bedFloor=new BlockPos(5,FLOOR+40,11);
        place(bedFloor,Blocks.BEDROCK.defaultBlockState());
        place(bedFloor.east(),Blocks.BEDROCK.defaultBlockState());
        reserve(bedFloor.above(2));reserve(bedFloor.east().above(2));
        var bedState=Blocks.BED.red().defaultBlockState().setValue(net.minecraft.world.level.block.BedBlock.FACING,Direction.EAST);
        place(bedFloor.above(),bedState.setValue(net.minecraft.world.level.block.AbstractBedBlock.PART,
                net.minecraft.world.level.block.state.properties.BedPart.FOOT));
        place(bedFloor.east().above(),bedState.setValue(net.minecraft.world.level.block.AbstractBedBlock.PART,
                net.minecraft.world.level.block.state.properties.BedPart.HEAD));
        require(NetherRoofDisplacement.raise(level,level.getChunkSource().getChunkNow(0,0),
                        bedFloor.getX(),bedFloor.getZ(),bedFloor.getY(),bedFloor.getY()+1),
                "paired bed displacement accepted both halves");
        phase=5;
    }

    private void verifyBedAndFinish() {
        BlockPos foot=new BlockPos(5,FLOOR+42,11),head=foot.east();
        require(level.getBlockState(foot).is(Blocks.BED.red()) && level.getBlockState(head).is(Blocks.BED.red())
                        && level.getBlockState(foot).getValue(net.minecraft.world.level.block.AbstractBedBlock.PART)
                            ==net.minecraft.world.level.block.state.properties.BedPart.FOOT
                        && level.getBlockState(head).getValue(net.minecraft.world.level.block.AbstractBedBlock.PART)
                            ==net.minecraft.world.level.block.state.properties.BedPart.HEAD,
                "both native bed halves survive deferred neighbor updates and the next tick");
        require(noNewDrops(),"paired bed transfer produced no drops");
        BlockPos machineRoof=new BlockPos(14,FLOOR+40,12);
        place(machineRoof,Blocks.BEDROCK.defaultBlockState());
        place(machineRoof.above(),Content.LASER_EXCHANGER.defaultBlockState());
        require(!NetherRoofDisplacement.raise(level,level.getChunkSource().getChunkNow(0,0),
                        machineRoof.getX(),machineRoof.getZ(),machineRoof.getY(),machineRoof.getY()+1),
                "position-bound linked machinery safely holds its roof column");
        require(level.getBlockState(machineRoof.above()).is(Content.LASER_EXCHANGER)
                        && level.getBlockState(machineRoof).is(Blocks.BEDROCK),
                "held column preserves the machine and its original position");
        finish(null);
    }

    private ServerPlayer actor(String name, double x, double y, double z) {
        GameProfile profile = new GameProfile(UUID.randomUUID(), name);
        ProbeActors.create(level, profile);
        ServerPlayer player = new NativeProbePlayer(level, profile);
        new ProbePackets(player);
        player.initInventoryMenu();
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        player.setNoGravity(true);
        player.setPos(x, y, z);
        server.getPlayerList().getPlayers().add(player);
        level.addNewPlayer(player);
        owned.add(player);
        return player;
    }

    /** Native menus and riding; Fabric FakePlayer deliberately disables both. */
    private static final class NativeProbePlayer extends ServerPlayer {
        NativeProbePlayer(ServerLevel level, GameProfile profile) {
            super(level.getServer(),level,profile,net.minecraft.server.level.ClientInformation.createDefault());
        }
        @Override public void tick() {}
    }

    private void place(BlockPos pos, BlockState state) {
        reserve(pos);
        fixtureOwned = true;
        level.setBlock(pos, state, 3);
    }

    private void reserve(BlockPos pos) {
        if (!original.containsKey(pos)) {
            BlockState old = level.getBlockState(pos);
            if (!old.isAir() || level.getBlockEntity(pos) != null)
                throw new IllegalStateException("fixture cell was occupied at " + pos + ": " + old);
            original.put(pos.immutable(), old);
        }
    }

    private long countInFixture(Item item) {
        long count = 0;
        for (int x = 7; x <= 15; x++) for (int y = FLOOR; y <= FLOOR + 8; y++) {
            BlockEntity entity = level.getBlockEntity(new BlockPos(x, y, Z));
            if (entity instanceof net.minecraft.world.Container container)
                for (int slot = 0; slot < container.getContainerSize(); slot++)
                    if (container.getItem(slot).is(item)) count += container.getItem(slot).getCount();
        }
        for (ItemEntity entity : fixtureItems()) if (!foreignItems.contains(entity.getUUID()) && entity.getItem().is(item))
            count += entity.getItem().getCount();
        return count;
    }

    private List<ItemEntity> fixtureItems() {
        return level.getEntitiesOfClass(ItemEntity.class, new AABB(6, FLOOR - 2, 6, 16, FLOOR + 12, 11));
    }

    private boolean noNewDrops() {
        return fixtureItems().stream().noneMatch(entity -> !foreignItems.contains(entity.getUUID()));
    }

    private void require(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
        checks.add(message);
    }

    private void finish(Throwable failure) {
        if (done) return;
        done = true;
        if (failure != null) {
            failures.add(failure.getClass().getSimpleName() + ": " + failure.getMessage());
            failure.printStackTrace();
        }
        try {
            if (level != null) {
                for (BlockPos pos : original.keySet()) {
                    if (level.getBlockEntity(pos) != null) level.removeBlockEntity(pos);
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS);
                    PistonBlockEntities.clearTicks(level, pos);
                }
                for (Entity entity : owned) {
                    if (entity instanceof ServerPlayer player) server.getPlayerList().getPlayers().remove(player);
                    entity.discard();
                }
                for (ItemEntity entity : fixtureItems()) if (!foreignItems.contains(entity.getUUID())) entity.discard();
                for (var entry : original.entrySet())
                    if (!level.getBlockState(entry.getKey()).equals(entry.getValue()) || level.getBlockEntity(entry.getKey()) != null)
                        throw new IllegalStateException("fixture cleanup failed at " + entry.getKey());
                if (fixtureOwned) checks.add("all fixture blocks, block entities, scheduled ticks and owned entities were removed");
                long key = new ChunkPos(0, 0).pack();
                if (!wasForced && level.getForceLoadedChunks().contains(key)) level.setChunkForced(0, 0, false);
                require(level.getForceLoadedChunks().contains(key) == wasForced, "fixture forceload state restored");
            }
        } catch (Throwable cleanupFailure) {
            failures.add("cleanup: " + cleanupFailure.getClass().getSimpleName() + ": " + cleanupFailure.getMessage());
        }
        JsonObject report = new JsonObject();
        report.addProperty("status", failures.isEmpty() ? "PASS" : "FAIL");
        report.add("checks", new Gson().toJsonTree(checks));
        report.add("failures", new Gson().toJsonTree(failures));
        try {
            Path parent = REPORT.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            Files.writeString(REPORT, report.toString());
        } catch (Exception writeFailure) {
            System.err.println("GV2_ROOF_DISPLACEMENT_REPORT_FAILED " + writeFailure);
        }
        System.out.println("GV2_ROOF_DISPLACEMENT_PROBE " + report);
    }
}
