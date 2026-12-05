package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.*;
import net.minecraft.world.Container;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Native boat seats/teleport packets and two idle/resume cycles in independently forced Nether chunks. */
public final class IdleRoofProbe implements ModInitializer {
    final List<String> checks = new ArrayList<>();
    final Map<BlockPos, BlockState> saved = new LinkedHashMap<>();
    final List<Entity> owned = new ArrayList<>();
    final BlockPos factoryPos = new BlockPos(69, 100, 8), furnacePos = new BlockPos(11, 100, 8), lamp = new BlockPos(12, 100, 8);
    final AtomicBoolean queued = new AtomicBoolean();
    ScheduledExecutorService poller; DedicatedServer server; ServerLevel nether; ServerPlayer witness;
    SteelFurnaceBlockEntity factory; AbstractFurnaceBlockEntity furnace;
    int previousPause, stage, stable, samples, cycles, progress; long previousTime, startTime, pauseTime, overworldTime, endTime;
    boolean done, wasForced, netherTicking; CompoundTag furnaceBefore;
    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(raw -> {
            server = (DedicatedServer) raw; previousPause = server.pauseWhenEmptySeconds(); server.setPauseWhenEmptySeconds(0);
            poller = Executors.newSingleThreadScheduledExecutor(r -> { var thread = new Thread(r, "gv2-idle-roof-probe"); thread.setDaemon(true); return thread; });
            poller.scheduleAtFixedRate(() -> {
                if (!queued.compareAndSet(false, true)) return;
                server.execute(() -> { try { if (!done) step(); } catch (Throwable failure) { failure.printStackTrace(); finish(failure); } finally { queued.set(false); } });
            }, 100, 100, TimeUnit.MILLISECONDS);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(raw -> { if (!done) finish(new AssertionError("stopped early")); });
        ServerTickEvents.START_LEVEL_TICK.register(level -> { if (level == nether) netherTicking = true; });
        ServerTickEvents.END_LEVEL_TICK.register(level -> { if (level == nether) netherTicking = false; });
    }
    void step() {
        if (netherTicking) return;
        if (++samples > 500) throw new AssertionError("idle/resume fixture timed out at stage " + stage);
        if (stage == 0) {
            require(server.getPlayerList().getPlayerCount() == 0, "fixture starts without real players");
            nether = server.getLevel(Level.NETHER); wasForced = nether.getForceLoadedChunks().contains(ChunkPos.pack(0, 0));
            if (!wasForced) nether.setChunkForced(0, 0, true);
            nether.getChunk(0, 0); nether.getChunk(4, 0);
            roofs(); machinery();
            witness = actor(server.overworld(), "GV2IdleWitness"); witness.setPos(-2000.5, 200, -2000.5);
            server.getPlayerList().getPlayers().add(witness); server.setPauseWhenEmptySeconds(1);
            startTime = nether.getGameTime(); stage = 1; return;
        }
        if (stage == 1) {
            if (nether.getGameTime() - startTime < 25 || factory.progress() < 10) return;
            require(CopperNetworks.get(nether).installedTickets.contains(ChunkPos.pack(4, 0)), "chain owns its independent forced chunk ticket");
            require(furnace.saveCustomOnly(nether.registryAccess()).getIntOr("lit_time_remaining", 0) > 0
                    || furnace.getBlockState().getValue(BlockStateProperties.LIT), "manually forced vanilla furnace is running");
            require(factory.progress() > 0, "remote copper-powered factory runs while the only player is in another dimension");
            leave(); return;
        }
        if (stage == 2) {
            long now = nether.getGameTime();
            if (now == previousTime) stable++; else stable = 0;
            previousTime = now;
            if (stable < 3) return;
            pauseTime = now; overworldTime = server.overworld().getGameTime(); endTime = server.getLevel(Level.END).getGameTime();
            progress = factory.progress(); furnaceBefore = furnace.saveCustomOnly(nether.registryAccess());
            put(lamp, Blocks.REDSTONE_LAMP.defaultBlockState().setValue(BlockStateProperties.LIT, true));
            nether.scheduleTick(lamp, Blocks.REDSTONE_LAMP, 5);
            stable = 0; stage = 3; return;
        }
        if (stage == 3) {
            requireSilent(nether.getGameTime() == pauseTime && server.overworld().getGameTime() == overworldTime
                    && server.getLevel(Level.END).getGameTime() == endTime, "all dimension clocks must stay frozen");
            requireSilent(factory.progress() == progress && furnaceBefore.equals(furnace.saveCustomOnly(nether.registryAccess())), "forced factory/furnace must not advance while paused");
            requireSilent(nether.getBlockState(lamp).getValue(BlockStateProperties.LIT), "scheduled block tick must stay queued while paused");
            if (++stable < 12) return;
            require(nether.getForceLoadedChunks().contains(ChunkPos.pack(0, 0))
                    && CopperNetworks.get(nether).installedTickets.contains(ChunkPos.pack(4, 0)), "pause retains manual and chain-owned chunk tickets");
            checks.add("idle cycle " + (cycles + 1) + ": all world clocks, forced native furnace, factory and queued redstone tick stay paused");
            server.getPlayerList().getPlayers().add(witness); stage = 4; return;
        }
        if (nether.getGameTime() - pauseTime < 20) return;
        require(factory.progress() - progress == nether.getGameTime() - pauseTime,
                "resume advances factory exactly by world ticks, with no offline catch-up or lost progress");
        require(!furnaceBefore.equals(furnace.saveCustomOnly(nether.registryAccess()))
                && !nether.getBlockState(lamp).getValue(BlockStateProperties.LIT),
                "joining far away resumes forced furnace and previously queued redstone tick");
        if (++cycles < 2) leave(); else finish(null);
    }
    void leave() {
        server.getPlayerList().getPlayers().remove(witness);
        require(server.getPlayerList().getPlayerCount() == 0, "last simulated player leaves");
        previousTime = nether.getGameTime(); stable = 0; stage = 2;
    }
    ServerPlayer actor(ServerLevel level, String name) {
        var profile = new GameProfile(UUID.randomUUID(), name); ProbeActors.create(level, profile);
        var result = new ServerPlayer(server, level, profile, ClientInformation.createDefault());
        new ProbePackets(result); result.setGameMode(GameType.SURVIVAL); owned.add(result); return result;
    }
    void roofs() {
        for (int x = 7; x <= 9; x++) for (int z = 7; z <= 9; z++) {
            put(new BlockPos(x, 99, z), Blocks.STONE.defaultBlockState());
            for (int y = 100; y <= 126; y++) put(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
            put(new BlockPos(x, 127, z), Blocks.BEDROCK.defaultBlockState());
        }
        boolean reproduced = false;
        for (var type : List.of(EntityTypes.OAK_BOAT, EntityTypes.OAK_CHEST_BOAT, EntityTypes.BAMBOO_RAFT)) {
            var boat = (AbstractBoat) type.create(nether, EntitySpawnReason.COMMAND);
            boat.setPos(8.5, 128, 8.5); boat.setNoGravity(true); nether.addFreshEntity(boat); owned.add(boat);
            if (boat instanceof Container chest) chest.setItem(0, new ItemStack(Items.DIAMOND, 7));
            var rider = actor(nether, "GV2RoofRider");
            require(rider.startRiding(boat, true, true), "native riding succeeds for " + type);
            boat.positionRider(rider);
            reproduced |= rider.getY() < 128;
            require(boat.getY() >= 128, "native boat seat: rider=" + rider.getY() + ", hull=" + boat.getY());
            NetherRoofSafety.check(rider); rescued(rider);
            require(!boat.isRemoved() && boat.getY() == 128, "roof rescue preserves boat entity");
            if (boat instanceof Container chest) require(chest.getItem(0).getCount() == 7, "rescue preserves chest boat cargo");
            boat.discard();
        }
        require(reproduced, "native boat seat reproduces rider below roof cutoff");
        var boat = EntityTypes.OAK_BOAT.create(nether, EntitySpawnReason.COMMAND);
        boat.setPos(8.5, 128, 8.5); boat.setNoGravity(true); nether.addFreshEntity(boat); owned.add(boat);
        var first = actor(nether, "GV2RoofFirst"); var second = actor(nether, "GV2RoofSecond");
        first.startRiding(boat, true, true); second.startRiding(boat, true, true);
        boat.positionRider(first); boat.positionRider(second);
        NetherRoofSafety.check(first); NetherRoofSafety.check(second); rescued(first); rescued(second);
        boat.setPos(8.5, 100, 8.5); first.startRiding(boat, true, true); boat.positionRider(first);
        var before = first.position(); NetherRoofSafety.check(first);
        require(first.getVehicle() == boat && first.position().equals(before), "boat below roof remains mounted and untouched");
        first.stopRiding(); boat.discard();
        first.setPos(8.5, 130, 8.5); first.setYRot(37); first.setXRot(21); first.fallDistance = 25;
        NetherRoofSafety.check(first); rescued(first);
        require(first.getYRot() == 37 && first.getXRot() == 21 && first.fallDistance == 0, "ordinary rescue retains look direction and resets fall damage");
        require(!SafeLanding.isSafe(nether, new BlockPos(8, 126, 8)), "roof ceiling cannot be selected as two-air-block landing");
    }
    void rescued(ServerPlayer rider) {
        require(!rider.isPassenger() && rider.getY() == 100 && SafeLanding.isSafe(nether, rider.blockPosition()), "rider dismounts onto safe floor below roof");
        var packet = ((ProbePackets) rider.connection).sent.stream().filter(p -> p instanceof ClientboundPlayerPositionPacket)
                .map(p -> (ClientboundPlayerPositionPacket) p).reduce((a, b) -> b).orElseThrow();
        require(packet.change().position().y() == 100, "final native teleport packet targets landing below roof");
    }
    void machinery() {
        put(furnacePos, Blocks.FURNACE.defaultBlockState()); furnace = (AbstractFurnaceBlockEntity) nether.getBlockEntity(furnacePos);
        furnace.setItem(0, new ItemStack(Items.IRON_ORE, 64)); furnace.setItem(1, new ItemStack(Items.COAL, 64));
        put(factoryPos, Content.STEEL_FURNACE.defaultBlockState()); factory = (SteelFurnaceBlockEntity) nether.getBlockEntity(factoryPos);
        factory.setItem(0, new ItemStack(Items.COAL, 64)); factory.setItem(1, new ItemStack(Items.IRON_INGOT, 32));
        put(factoryPos.east(), Blocks.COPPER_BLOCK.weathering().unaffected().defaultBlockState());
        put(factoryPos.east(2), Content.MECHANISM_HEART.defaultBlockState());
        var rod = Blocks.LIGHTNING_ROD.weathering().unaffected().defaultBlockState();
        put(factoryPos.east(2).above(), rod);
        put(factoryPos.east(2).above(), rod.setValue(BlockStateProperties.POWERED, true));
    }
    void put(BlockPos pos, BlockState state) {
        if (!saved.containsKey(pos)) {
            if (nether.getBlockEntity(pos) != null) throw new AssertionError("occupied fixture block entity: " + pos);
            saved.put(pos, nether.getBlockState(pos));
        }
        nether.setBlock(pos, state, Block.UPDATE_CLIENTS);
    }
    void require(boolean valid, String label) { requireSilent(valid, label); checks.add(label); }
    void requireSilent(boolean valid, String label) { if (!valid) throw new AssertionError(label); }
    void finish(Throwable failure) {
        if (done) return; done = true;
        if (poller != null) poller.shutdownNow();
        if (witness != null) server.getPlayerList().getPlayers().remove(witness);
        owned.forEach(Entity::discard);
        if (furnace != null) furnace.clearContent(); if (factory != null) factory.clearContent();
        saved.forEach((pos, state) -> nether.setBlock(pos, state, Block.UPDATE_CLIENTS));
        if (nether != null && !wasForced) nether.setChunkForced(0, 0, false);
        if (server != null) server.setPauseWhenEmptySeconds(previousPause);
        try { Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), new Gson().toJson(Map.of(
                "status", failure == null ? "PASS" : "FAIL", "checks", checks, "error", failure == null ? "" : failure.toString()))); }
        catch (Exception error) { throw new RuntimeException(error); }
    }
}
