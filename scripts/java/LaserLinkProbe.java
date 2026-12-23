package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** Disposable, bounded two-process checks for durable laser exchanger links. */
public final class LaserLinkProbe implements ModInitializer {
    private static final BlockPos HEART = new BlockPos(12000, 100, 12000);
    private static final BlockPos ROD = HEART.west();
    private static final BlockPos A = HEART.east();
    private static final BlockPos D = new BlockPos(20000, 100, 12000);
    private static final BlockPos BACKUP_SOURCE=D.above(4), BACKUP_DEST=BACKUP_SOURCE.east(),
            BACKUP_PEER=A.above(4), BACKUP_PISTON=BACKUP_SOURCE.west(), BACKUP_POWER=BACKUP_PISTON.north();
    private static final BlockPos BACKUP_PEER_DEST=BACKUP_PEER.east(), BACKUP_PEER_PISTON=BACKUP_PEER.west(),
            BACKUP_PEER_POWER=BACKUP_PEER_PISTON.north(), BACKUP_NORMAL_DEST=BACKUP_DEST.east(), BACKUP_NORMAL_PEER=A.above(5);
    private static final List<BlockPos> BACKUP_FIXTURE=List.of(BACKUP_SOURCE,BACKUP_DEST,BACKUP_PEER,BACKUP_PISTON,BACKUP_POWER,
            BACKUP_PEER_DEST,BACKUP_PEER_PISTON,BACKUP_PEER_POWER,BACKUP_NORMAL_DEST,BACKUP_NORMAL_PEER);
    private static final BlockPos POWER_HEART = new BlockPos(11998, 100, 12032);
    private static final BlockPos POWER_ROD = POWER_HEART.west();
    private static final List<BlockPos> POWER_WIRES = powerWires();
    private static final BlockPos POWER_END = POWER_WIRES.getLast();
    private static final ChunkPos MIDPOINT = new ChunkPos(1000, 750);
    private static final ChunkPos STALE_CHUNK = new ChunkPos(1750, 1750);
    private static final List<BlockPos> EXCHANGERS = List.of(A, D);
    private static final BlockPos OLD_PENDING = new BlockPos(12040,100,12004);
    private static final BlockPos SHIFT_A = new BlockPos(12041,100,12004);
    private static final BlockPos SHIFT_B = new BlockPos(12042,100,12004);
    private static final BlockPos NORMAL_A = new BlockPos(12043,100,12004);
    private static final BlockPos NORMAL_B = new BlockPos(12044,100,12004);
    private static final BlockPos CANCEL_A = new BlockPos(12045,100,12004);
    private static final BlockPos CANCEL_B = new BlockPos(12046,100,12004);
    private static final List<BlockPos> BREAK_FIXTURE = List.of(OLD_PENDING,SHIFT_A,SHIFT_B,
            NORMAL_A,NORMAL_B,CANCEL_A,CANCEL_B);
    private static final List<BlockPos> FIXTURE = fixturePositions();
    private static final List<ChunkPos> POWER_CHUNKS = List.of(new ChunkPos(749, 752), new ChunkPos(750, 752), new ChunkPos(751, 752));
    private static final Path WORK = Path.of(System.getProperty("gv2.laserLinkWork"));
    private final ArrayList<String> checks = new ArrayList<>();
    private final ArrayList<String> failures = new ArrayList<>();
    private final LinkedHashMap<Long,Boolean> previousForce = new LinkedHashMap<>();
    private MinecraftServer server;
    private ServerLevel level;
    private boolean restoreStage, cleanupStage, done, poweredOff, midpointRequested, staleChunkLoaded, staleTicketAdded;
    private int ticks, phase;

    @Override public void onInitialize() {
        ServerChunkEvents.CHUNK_LOAD.register((world,chunk,generated)->{
            if (world.dimension().equals(net.minecraft.world.level.Level.OVERWORLD)
                    && chunk.getPos().equals(STALE_CHUNK)) staleChunkLoaded=true;
        });
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            level = s.overworld();
            int runPhase=Integer.getInteger("gv2.laserLinkPhase", 1);
            restoreStage = runPhase == 2 || runPhase == 4;
            cleanupStage = runPhase == 3 || runPhase == 6;
            if (!restoreStage) {
                for (BlockPos pos : FIXTURE) {
                    var chunk = ChunkPos.containing(pos);
                    previousForce.putIfAbsent(chunk.pack(), level.getForceLoadedChunks().contains(chunk.pack()));
                    level.setChunkForced(chunk.x(), chunk.z(), true);
                }
            }
            if(runPhase==4){
                var chunk=ChunkPos.containing(A);
                previousForce.put(chunk.pack(),level.getForceLoadedChunks().contains(chunk.pack()));
                level.setChunkForced(chunk.x(),chunk.z(),true);
                checks.add("the primary link index was removed before startup; only the first endpoint was requested");
            }
            ServerTickEvents.END_SERVER_TICK.register(this::tick);
            ServerLifecycleEvents.SERVER_STOPPING.register(stopping -> {
                if (stopping == server && !done) finish(false, "server stopped before probe completed");
                // Add the deliberately obsolete saved ticket after the final topology
                // rebuild, so the restart stage can test startup validation itself.
                if (stopping == server && done && !restoreStage && !cleanupStage && staleTicketAdded) {
                    var network = CopperNetworks.get(level);
                    network.data.tickets.add(STALE_CHUNK.pack());
                    network.data.setDirty();
                }
            });
            System.out.println("GV2_LASER_LINK_STAGE " + (restoreStage ? "RESTORE" : "CREATE"));
        });
        PlayerBlockBreakEvents.BEFORE.register((world,player,pos,state,blockEntity)->!pos.equals(CANCEL_A));
    }

    private void tick(MinecraftServer tickingServer) {
        if (done || tickingServer != server) return;
        if (Files.exists(WORK.resolve("stop.flag"))) { server.halt(false); return; }
        if (!cleanupStage) {
            var circuitRod=level.getBlockState(POWER_ROD);
            if (circuitRod.hasProperty(BlockStateProperties.POWERED)
                    && !circuitRod.getValue(BlockStateProperties.POWERED))
                level.setBlock(POWER_ROD,circuitRod.setValue(BlockStateProperties.POWERED,true),3);
        }
        if (++ticks > 480) { finish(false, "timed out in phase " + phase + ": " + timeoutDiagnostic()); return; }
        try {
            if (cleanupStage) {
                if(Integer.getInteger("gv2.laserLinkPhase",1)==6){
                    if(ticks<20||!loaded(EXCHANGERS))return;
                    require(level.getBlockState(A).is(Content.LASER_EXCHANGER)
                            &&level.getBlockState(D).is(Content.LASER_EXCHANGER),
                            "both destroyed endpoints were replaced by new unlinked exchangers before restart");
                    require(LaserExchangers.peer(level,A.asLong())==Long.MIN_VALUE
                            &&LaserExchangers.peer(level,D.asLong())==Long.MIN_VALUE,
                            "old chunk backups do not resurrect deliberately destroyed and replaced links");
                }
                cleanupFixture();
            }
            else if (!restoreStage) createStage();
            else restoreStage();
        } catch (Throwable failure) {
            finish(false, failure.getClass().getSimpleName() + ": " + failure.getMessage());
        }
    }

    private void createStage() throws Exception {
        if (phase == 0) {
            if (!loaded(FIXTURE)) return;
            loadCallbackBeforePublication();
            for (BlockPos pos : FIXTURE) if (!level.getBlockState(pos).isAir()) {
                finish(false, "fixture coordinate is occupied: " + pos);
                return;
            }
            set(HEART, Content.MECHANISM_HEART.defaultBlockState());
            set(ROD, Blocks.LIGHTNING_ROD.weathering().unaffected().defaultBlockState().setValue(BlockStateProperties.FACING,
                    net.minecraft.core.Direction.EAST).setValue(BlockStateProperties.POWERED, true));
            set(POWER_HEART, Content.MECHANISM_HEART.defaultBlockState());
            set(POWER_ROD, Blocks.LIGHTNING_ROD.weathering().unaffected().defaultBlockState().setValue(BlockStateProperties.FACING,
                    net.minecraft.core.Direction.EAST).setValue(BlockStateProperties.POWERED, true));
            for (BlockPos pos : POWER_WIRES) set(pos, Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState());
            for (BlockPos pos : EXCHANGERS) set(pos, Content.LASER_EXCHANGER.defaultBlockState());
            LaserExchangers.connect(level, A, D);
            checks.add("fixture_has_one_long_laser_pair_and_a_separate_cross_chunk_circuit");
            phase = 1;
            return;
        }
        var network = CopperNetworks.get(level);
        if (network == null) return;
        var local = network.members.get(A.asLong());
        var remote = network.members.get(D.asLong());
        var powerCircuit = network.members.get(POWER_END.asLong());
        if (local == null || local != remote || local.dirty || local.hearts != 1
                || powerCircuit == null || powerCircuit.dirty || powerCircuit.hearts != 1) return;
        if (phase == 1) {
            if (local.voltage != 1000 || powerCircuit.voltage != 1000) return;
            for (ChunkPos chunk : POWER_CHUNKS) if (!network.installedTickets.contains(chunk.pack())) return;
            require(peer(A, D), "both endpoints of the long laser pair are saved under one heart");
            for (ChunkPos chunk : POWER_CHUNKS)
                require(network.installedTickets.contains(chunk.pack()), "ordinary circuit ticket installed for chunk " + chunk);
            if (!staleTicketAdded) {
                network.data.tickets.add(STALE_CHUNK.pack());
                network.data.setDirty();
                staleTicketAdded=true;
            }
            restoreForceFlags();
            set(ROD, level.getBlockState(ROD).setValue(BlockStateProperties.POWERED, false));
            poweredOff = true;
            phase = 2;
            return;
        }
        if (phase == 2) {
            if (local.voltage != 0 || powerCircuit.voltage != 1000 || !poweredOff) return;
            require(peer(A, D), "deenergizing the graph leaves the two laser endpoints paired");
            set(ROD, level.getBlockState(ROD).setValue(BlockStateProperties.POWERED, true));
            poweredOff = false;
            phase = 3;
            return;
        }
        if (phase == 3) {
            if (local.dirty || local.voltage != 1000) return;
            level.setChunkForced(MIDPOINT.x(), MIDPOINT.z(), true);
            midpointRequested = true;
            phase = 4;
            return;
        }
        if (phase == 4) {
            if (level.getChunkSource().getChunkNow(MIDPOINT.x(), MIDPOINT.z()) == null) return;
            require(peer(A, D), "loading an interspace edge chunk leaves the link intact");
            level.setChunkForced(MIDPOINT.x(), MIDPOINT.z(), false);
            midpointRequested = false;
            phase = 5;
            return;
        }
        if (phase == 5) {
            if (level.getChunkSource().getChunkNow(MIDPOINT.x(), MIDPOINT.z()) != null) return;
            require(peer(A, D), "unloading the interspace edge chunk leaves the link intact");
            if (!poweredOff) {
                set(ROD, level.getBlockState(ROD).setValue(BlockStateProperties.POWERED, false));
                poweredOff = true;
                return;
            }
            if (local.dirty || local.voltage != 0) return;
            shiftBreakReplace();
            backupPistonBeforeRecovery();
            phase=51;
            return;
        }
        if(phase==51){
            if(!peer(BACKUP_DEST,BACKUP_PEER_DEST))return;
            require(peer(BACKUP_DEST,BACKUP_PEER_DEST),"independent native piston moves of both endpoints before backup recovery preserve the relocated reciprocal pair");
            require(peer(BACKUP_NORMAL_DEST,BACKUP_NORMAL_PEER),"a train of linked and pending-backup exchangers preserves both pairs without erasing overlapping backups");
            require(LaserExchangers.peer(level,BACKUP_SOURCE.asLong())==Long.MIN_VALUE,
                    "the old piston position does not retain a recovered link");
            for(var pos:BACKUP_FIXTURE)set(pos,Blocks.AIR.defaultBlockState());
            require(peer(A, D), "the link remains paired while saved with zero network voltage");
            checks.add("fixture_ready_for_clean_restart");
            write(WORK.resolve("laser-create-checks.json"),new GsonBuilder().setPrettyPrinting().create().toJson(checks));
            write(WORK.resolve("laser-link-ready.json"), "READY");
            done = true;
        }
    }

    private void backupPistonBeforeRecovery(){
        for(var pos:BACKUP_FIXTURE)require(level.getBlockState(pos).isAir()&&level.getBlockEntity(pos)==null,
                "backup-piston fixture starts in empty sky at "+pos);
        set(BACKUP_SOURCE,Content.LASER_EXCHANGER.defaultBlockState());
        set(BACKUP_PEER,Content.LASER_EXCHANGER.defaultBlockState());
        set(BACKUP_DEST,Content.LASER_EXCHANGER.defaultBlockState());
        set(BACKUP_NORMAL_PEER,Content.LASER_EXCHANGER.defaultBlockState());
        LaserExchangers.connect(level,BACKUP_DEST,BACKUP_NORMAL_PEER);
        LaserExchangers.connect(level,BACKUP_SOURCE,BACKUP_PEER);
        var source=(net.fabricmc.fabric.api.attachment.v1.AttachmentTarget)level.getChunkAt(BACKUP_SOURCE);
        var target=(net.fabricmc.fabric.api.attachment.v1.AttachmentTarget)level.getChunkAt(BACKUP_PEER);
        var savedSource=source.getAttached(LaserExchangers.BACKUPS);
        var savedTarget=target.getAttached(LaserExchangers.BACKUPS);
        LaserExchangers.removed(level,BACKUP_SOURCE);
        source.setAttached(LaserExchangers.BACKUPS,savedSource);
        target.setAttached(LaserExchangers.BACKUPS,savedTarget);
        require(LaserExchangers.peer(level,BACKUP_SOURCE.asLong())==Long.MIN_VALUE,
                "backup-piston fixture has reciprocal backups but no primary index entry");
        set(BACKUP_PISTON,Blocks.STICKY_PISTON.defaultBlockState().setValue(
                net.minecraft.world.level.block.piston.PistonBaseBlock.FACING,net.minecraft.core.Direction.EAST));
        set(BACKUP_POWER,Blocks.REDSTONE_BLOCK.defaultBlockState());
        require(level.getBlockState(BACKUP_PISTON).triggerEvent(level,BACKUP_PISTON,0,
                net.minecraft.core.Direction.EAST.get3DDataValue()),"native piston pushes an endpoint awaiting backup recovery");
        var moving=(net.minecraft.world.level.block.piston.PistonMovingBlockEntity)level.getBlockEntity(BACKUP_DEST);
        require(moving!=null,"pending-backup endpoint has a native moving piston block entity");
        moving.finalTick();
        ((net.minecraft.world.level.block.piston.PistonMovingBlockEntity)level.getBlockEntity(BACKUP_NORMAL_DEST)).finalTick();
        set(BACKUP_PEER_PISTON,Blocks.STICKY_PISTON.defaultBlockState().setValue(
                net.minecraft.world.level.block.piston.PistonBaseBlock.FACING,net.minecraft.core.Direction.EAST));
        set(BACKUP_PEER_POWER,Blocks.REDSTONE_BLOCK.defaultBlockState());
        require(level.getBlockState(BACKUP_PEER_PISTON).triggerEvent(level,BACKUP_PEER_PISTON,0,
                net.minecraft.core.Direction.EAST.get3DDataValue()),"a separate native piston moves the other pending endpoint before recovery");
        ((net.minecraft.world.level.block.piston.PistonMovingBlockEntity)level.getBlockEntity(BACKUP_PEER_DEST)).finalTick();
        LaserExchangers.loaded(level,level.getChunkAt(BACKUP_DEST));
        LaserExchangers.loaded(level,level.getChunkAt(BACKUP_PEER_DEST));
    }

    private void loadCallbackBeforePublication() throws Exception {
        var a=new BlockPos(28000,100,28000);var b=a.east();
        var chunk=new net.minecraft.world.level.chunk.LevelChunk(level,ChunkPos.containing(a));
        require(level.getChunkSource().getChunkNow(a.getX()>>4,a.getZ()>>4)==null,
                "load callback fixture is not published in the level chunk lookup");
        chunk.setBlockState(a,Content.LASER_EXCHANGER.defaultBlockState(),2);
        chunk.setBlockState(b,Content.LASER_EXCHANGER.defaultBlockState(),2);
        require(!PistonLinks.matches(level,a,Content.LASER_EXCHANGER),
                "the previous lookup-based callback would incorrectly report this existing endpoint missing");
        LaserExchangers.connect(level,a,b);
        try {
            LaserExchangers.loaded(level,chunk);
            require(peer(a,b),"load callback validates its supplied chunk before lookup publication and preserves the pair");
            chunk.setBlockState(a,Blocks.AIR.defaultBlockState(),2);
            LaserExchangers.loaded(level,chunk);
            require(LaserExchangers.peer(level,a.asLong())==Long.MIN_VALUE
                    &&LaserExchangers.peer(level,b.asLong())==Long.MIN_VALUE,
                    "load callback still removes a confirmed missing endpoint from both ends");
        } finally { LaserExchangers.removed(level,a); }
        write(WORK.resolve("laser-load-publication.json"),new GsonBuilder().setPrettyPrinting().create().toJson(
                java.util.Map.of("status","PASS","checks",List.copyOf(checks))));
    }

    private void restoreStage() throws Exception {
        var staleCenter=level.getChunkSource().getChunkNow(STALE_CHUNK.x(),STALE_CHUNK.z());
        if (staleCenter!=null) staleChunkLoaded=true;
        if (!loaded(FIXTURE) || !loaded(POWER_WIRES)) return;
        if (phase == 0) {
            for (BlockPos pos : FIXTURE) if (!BREAK_FIXTURE.contains(pos) && level.getBlockState(pos).isAir()) {
                finish(false, "fixture block missing after restart: " + pos);
                return;
            }
            for (BlockPos pos : POWER_WIRES) if (!level.getBlockState(pos).is(Blocks.COPPER_BLOCK.waxed().unaffected())) {
                finish(false, "ordinary circuit block missing after restart: " + pos);
                return;
            }
            require(peer(A, D), "the long laser pair survives restart without any players online");
            if(Integer.getInteger("gv2.laserLinkPhase",1)==4)
                checks.add("reciprocal endpoint chunk backups restored the missing primary link index");
            phase = 1;
            return;
        }
        var network = CopperNetworks.get(level);
        if (network == null) return;
        var component = network.members.get(D.asLong());
        var laserLocal = network.members.get(A.asLong());
        var powerCircuit = network.members.get(POWER_END.asLong());
        if (component == null || laserLocal != component || component.dirty || component.hearts != 1
                || powerCircuit == null || powerCircuit.dirty || powerCircuit.hearts != 1) return;
        if (phase == 1) {
            if (component.voltage != 0 || powerCircuit.voltage != 1000) return;
            require(peer(A, D), "the restored zero-voltage link remains paired");
            for (ChunkPos chunk : POWER_CHUNKS) {
                if (level.getChunkSource().getChunkNow(chunk.x(),chunk.z()) == null
                        || !network.installedTickets.contains(chunk.pack()) || !network.data.tickets.contains(chunk.pack())) return;
            }
            require(true, "ordinary powered circuit chunks preload and remain ticketed across restart without players");
            phase=11;
            return;
        }
        if (phase == 11) {
            if (!staleChunkLoaded || network.data.tickets.contains(STALE_CHUNK.pack())
                    || network.installedTickets.contains(STALE_CHUNK.pack())
                    || network.desiredTickets.contains(STALE_CHUNK.pack())) return;
            require(true, "obsolete saved ticket chunk loads for validation and is pruned afterward");
            set(ROD, level.getBlockState(ROD).setValue(BlockStateProperties.POWERED, true));
            phase = 2;
            return;
        }
        if (phase == 2) {
            if (component.dirty || component.voltage != 1000 || powerCircuit.dirty || powerCircuit.voltage != 1000) return;
            require(peer(A, D), "one heart reenergizes the restored remote link");
            checks.add("links_saved_zero_volts_and_recovered_after_restart");
            for (BlockPos pos : FIXTURE) set(pos, Blocks.AIR.defaultBlockState());
            if(Integer.getInteger("gv2.laserLinkPhase",1)==4){
                set(A,Content.LASER_EXCHANGER.defaultBlockState());
                set(D,Content.LASER_EXCHANGER.defaultBlockState());
            }
            restoreForceFlags();
            finish(true, "PASS");
        }
    }

    private void cleanupFixture() throws Exception {
        if (!loaded(FIXTURE)) return;
        for (BlockPos pos : FIXTURE) {
            var state=level.getBlockState(pos);
            if (!state.isAir() && !expectedFixtureBlock(pos,state)) {
                finish(false,"cleanup refused unexpected block at "+pos+": "+state);
                return;
            }
        }
        for (BlockPos pos : FIXTURE) if (!level.getBlockState(pos).isAir()) set(pos,Blocks.AIR.defaultBlockState());
        var network=CopperNetworks.get(level);
        if (network==null) return;
        if (!network.restoreTickets.isEmpty() || !network.restoreTicketLoads.isEmpty()
                || network.startupValidationPending || network.rebuild!=null || !network.seeds.isEmpty()
                || !network.waiting.isEmpty()) return;
        network.desiredTickets.remove(STALE_CHUNK.pack());
        network.removeTickets.add(STALE_CHUNK.pack());
        network.ticketsDirty=true;
        if (LaserExchangers.peer(level,A.asLong())!=Long.MIN_VALUE
                || LaserExchangers.peer(level,D.asLong())!=Long.MIN_VALUE
                || network.members.containsKey(A.asLong()) || network.members.containsKey(D.asLong())
                || network.members.containsKey(POWER_END.asLong())) return;
        if (network.data.tickets.contains(STALE_CHUNK.pack())
                || network.installedTickets.contains(STALE_CHUNK.pack())
                || network.desiredTickets.contains(STALE_CHUNK.pack())) return;
        for (BlockPos pos : FIXTURE) {
            long key=ChunkPos.pack(pos.getX()>>4,pos.getZ()>>4);
            if (network.data.tickets.contains(key) || network.installedTickets.contains(key)
                    || network.desiredTickets.contains(key)) return;
        }
        checks.add("known_fixture_blocks_and_stale_ticket_cleaned");
        finish(true,"CLEANUP");
    }

    private boolean expectedFixtureBlock(BlockPos pos,BlockState state) {
        if (pos.equals(HEART) || pos.equals(POWER_HEART)) return state.is(Content.MECHANISM_HEART);
        if (pos.equals(ROD) || pos.equals(POWER_ROD)) return state.is(Blocks.LIGHTNING_ROD.weathering().unaffected());
        if (EXCHANGERS.contains(pos)||BREAK_FIXTURE.contains(pos)) return state.is(Content.LASER_EXCHANGER);
        return POWER_WIRES.contains(pos) && state.is(Blocks.COPPER_BLOCK.waxed().unaffected());
    }

    private boolean peer(BlockPos first, BlockPos second) {
        return LaserExchangers.peer(level, first.asLong()) == second.asLong()
                && LaserExchangers.peer(level, second.asLong()) == first.asLong();
    }

    private static List<BlockPos> powerWires() {
        var result = new ArrayList<BlockPos>();
        for (int step=1;step<=20;step++) result.add(POWER_HEART.east(step));
        return List.copyOf(result);
    }

    private static List<BlockPos> fixturePositions() {
        var result = new ArrayList<BlockPos>(List.of(HEART, ROD, A, D, POWER_HEART, POWER_ROD));
        result.addAll(BREAK_FIXTURE);
        result.addAll(POWER_WIRES);
        return List.copyOf(result);
    }

    private void shiftBreakReplace() {
        for(var pos:BREAK_FIXTURE)set(pos,Content.LASER_EXCHANGER.defaultBlockState());
        LaserExchangers.connect(level,SHIFT_A,SHIFT_B);
        LaserExchangers.connect(level,NORMAL_A,NORMAL_B);
        LaserExchangers.connect(level,CANCEL_A,CANCEL_B);
        var actor=ProbeActors.create(level,new com.mojang.authlib.GameProfile(
                java.util.UUID.randomUUID(),"GV2LaserBreakProbe"));
        actor.setGameMode(GameType.CREATIVE);
        actor.setPos(SHIFT_A.getX()+.5,SHIFT_A.getY()+1,SHIFT_A.getZ()+.5);
        var previous=GlobalPos.of(level.dimension(),OLD_PENDING.immutable());
        var replacement=GlobalPos.of(level.dimension(),SHIFT_B.immutable());
        LaserExchangers.setPending(actor,previous);
        require(previous.equals(LaserExchangers.pending(actor))
                        &&LaserExchangers.pendingBeamRuntimeCount(actor)==1,
                "shift-break probe begins with a live pending marker and beam");

        actor.setShiftKeyDown(true);
        require(actor.gameMode.destroyBlock(SHIFT_A)&&level.getBlockState(SHIFT_A).isAir(),
                "native shifted block break succeeds");
        require(LaserExchangers.pending(actor).equals(replacement),
                "successful shift-break replaces an older pending marker with the former partner");
        require(LaserExchangers.peer(level,SHIFT_A.asLong())==Long.MIN_VALUE
                        &&LaserExchangers.peer(level,SHIFT_B.asLong())==Long.MIN_VALUE
                        &&level.getBlockState(SHIFT_B).is(Content.LASER_EXCHANGER),
                "shift-break unlinks the pair and leaves its partner block in place");
        require(LaserExchangers.pendingBeamRuntimeCount(actor)==1,
                "replacing pending state leaves one beam in its target dimension");

        actor.setShiftKeyDown(false);
        require(actor.gameMode.destroyBlock(NORMAL_A)&&level.getBlockState(NORMAL_A).isAir(),
                "native unshifted block break succeeds");
        require(replacement.equals(LaserExchangers.pending(actor))
                        &&LaserExchangers.peer(level,NORMAL_A.asLong())==Long.MIN_VALUE
                        &&LaserExchangers.peer(level,NORMAL_B.asLong())==Long.MIN_VALUE,
                "ordinary break unlinks its pair without replacing the pending marker");

        actor.setShiftKeyDown(true);
        require(!actor.gameMode.destroyBlock(CANCEL_A)&&level.getBlockState(CANCEL_A).is(Content.LASER_EXCHANGER),
                "native cancelled break leaves its exchanger in place");
        require(replacement.equals(LaserExchangers.pending(actor))
                        &&LaserExchangers.peer(level,CANCEL_A.asLong())==CANCEL_B.asLong(),
                "cancelled shift-break leaves both the pending marker and pair unchanged");
        LaserExchangers.removed(level,CANCEL_A);
        LaserExchangers.clearPending(actor);
        for(var pos:BREAK_FIXTURE)set(pos,Blocks.AIR.defaultBlockState());
    }

    private boolean loaded(List<BlockPos> positions) {
        for (BlockPos pos : positions) {
            if (restoreStage && BREAK_FIXTURE.contains(pos)) continue;
            if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) return false;
        }
        return true;
    }

    private void set(BlockPos pos, BlockState state) { level.setBlock(pos, state, 3); }
    private void require(boolean pass, String check) {
        if (!pass) throw new AssertionError(check);
        if (!checks.contains(check)) checks.add(check);
    }
    private void restoreForceFlags() {
        for (var entry : previousForce.entrySet()) {
            if (entry.getValue()) continue;
            var chunk = ChunkPos.unpack(entry.getKey());
            level.setChunkForced(chunk.x(), chunk.z(), false);
        }
    }
    private static void write(Path path, String value) throws Exception {
        Files.createDirectories(path.getParent());
        Files.writeString(path, value);
    }

    private String timeoutDiagnostic() {
        var network = level == null ? null : CopperNetworks.get(level);
        if (network == null) return "network=missing";
        var laser = network.members.get(D.asLong());
        var circuit = network.members.get(POWER_END.asLong());
        long waitingPositions=0;
        for (var positions : network.waiting.values()) waitingPositions+=positions.size();
        return "restoreTickets=" + network.restoreTickets.size()
                + ",restoreTicketLoads=" + network.restoreTicketLoads.size()
                + ",startupValidationPending=" + network.startupValidationPending
                + ",seeds=" + network.seeds.size()
                + ",waitingChunks=" + network.waiting.size()
                + ",waitingPositions=" + waitingPositions
                + ",pendingPorts=" + network.pendingPorts.size()
                + ",heartSections=" + network.heartSections.size()
                + ",rebuild=" + (network.rebuild!=null)
                + ",components=" + network.components.size()
                + ",tickets=" + network.data.tickets.size()
                + ",installedTickets=" + network.installedTickets.size()
                + ",laser=" + componentState(laser)
                + ",circuit=" + componentState(circuit)
                + ",laserRodPowered=" + level.getBlockState(ROD).getValue(BlockStateProperties.POWERED)
                + ",circuitRodPowered=" + level.getBlockState(POWER_ROD).getValue(BlockStateProperties.POWERED)
                + ",staleChunkLoaded=" + staleChunkLoaded;
    }

    private static String componentState(CopperNetworks.Component component) {
        return component==null ? "missing" : "hearts:"+component.hearts+"/voltage:"+component.voltage+"/dirty:"+component.dirty;
    }

    private void finish(boolean success, String status) {
        if (done && success) return;
        done = true;
        failures.addAll(success ? List.of() : List.of(status));
        if (level != null && !restoreStage) {
            restoreForceFlags();
            if (midpointRequested) level.setChunkForced(MIDPOINT.x(), MIDPOINT.z(), false);
        }
        try {
            Files.createDirectories(WORK);
            var report = new LinkedHashMap<String,Object>();
            report.put("status", success ? status : "FAIL");
            report.put("checks", checks);
            report.put("failures", failures);
            if (!success) report.put("diagnostics", status);
            Files.writeString(WORK.resolve("laser-link-result.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
            if (!success) Files.deleteIfExists(WORK.resolve("laser-link-ready.json"));
        } catch (Exception e) { throw new RuntimeException(e); }
        System.out.println("GV2_LASER_LINK " + (success ? status : "FAIL") + " " + checks + " " + failures);
    }
}
