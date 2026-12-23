package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import dev.vox.lss.common.PositionUtil;
import dev.vox.lss.common.processing.*;
import dev.vox.lss.networking.server.*;
import dev.govnoshevanie2.lssprobe.mixin.LssProbeServiceAccess;
import dev.govnoshevanie2.lssprobe.mixin.LssProbeQueueAccess;
import it.unimi.dsi.fastutil.longs.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Native byte parity, immutable-copy, stale guard and routing-gate regression. */
public final class LssAsyncProbe implements ModInitializer {
    private MinecraftServer server;
    private ServerLevel level;
    private ServerPlayer player;
    private RequestProcessingService service;
    private FabricOffThreadProcessor processor;
    private PlayerRequestState state;
    private LssAsyncColumns columns;
    private final Map<BlockPos, BlockState> originals = new LinkedHashMap<>();
    private final List<String> checks = new ArrayList<>();
    private CompletableFuture<LoadedColumnData> frozen;
    private ExecutorService worker;
    private LoadedColumnData expected, ready;
    private Long2ObjectMap<LoadedColumnData> rows;
    private final IncomingRequest request = new IncomingRequest(0, 0, 0);
    private final long position = PositionUtil.packPosition(0, 0);
    private int age, stage, settle;
    private boolean done;
    private boolean wasForced;
    private final Map<Long,Boolean> stressForced=new LinkedHashMap<>();
    private final CountDownLatch releaseEncoder=new CountDownLatch(1);
    private final CompletableFuture<Void> encoderBlocked=new CompletableFuture<>();
    private Runnable blocker;

    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> server=s);
        ServerTickEvents.END_SERVER_TICK.register(s -> {
            if (s!=server || done) return;
            try { tick(); } catch (Throwable failure) { finish(failure); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> {
            if (!done) finish(new AssertionError("LSS probe stopped before completion"));
        });
    }

    private void setup() {
        service=LSSServerNetworking.getRequestService();
        require(service!=null,"native LSS service is running");
        processor=(FabricOffThreadProcessor)service.getOffThreadProcessor();
        level=server.overworld();
        wasForced=level.getForceLoadedChunks().contains(new net.minecraft.world.level.ChunkPos(0,0).pack());
        if(!wasForced)level.setChunkForced(0,0,true);
        var chunk=level.getChunk(0,0);
        set(new BlockPos(8,96,8),Blocks.STONE.defaultBlockState());
        set(new BlockPos(9,96,8),Blocks.DIAMOND_ORE.defaultBlockState());
        set(new BlockPos(8,97,8),Blocks.WATER.defaultBlockState());
        set(new BlockPos(10,96,8),Content.DAY_SKY_BLOCK.defaultBlockState());
        set(new BlockPos(11,96,8),Content.NIGHT_SKY_BLOCK.defaultBlockState());
        set(new BlockPos(12,96,8),Content.END_SKY_BLOCK.defaultBlockState());
        set(new BlockPos(13,96,8),Content.STEEL_BLOCK.defaultBlockState());
        worker=Executors.newSingleThreadExecutor(task->{
            var thread=new Thread(task,"gv2-lod-proof");thread.setDaemon(true);
            thread.setPriority(Thread.NORM_PRIORITY-1);return thread;
        });
        player=ProbeActors.create(level,new GameProfile(UUID.randomUUID(),"GV2LodCopy"));
        state=new PlayerRequestState(player,4,4);
        state.setRegisteredDimension("minecraft:overworld");
        ((LssProbeServiceAccess)service).gv2$players().put(player.getUUID(),state);
        // No handshake: the native live service leaves this private actor alone.
        columns=new LssAsyncColumns(server,processor);
        state.offerIncomingBatch(new IncomingBatch(new IncomingRequest[]{request}));
        stage=1;
    }

    private TickSnapshot snapshot(Long2ObjectMap<LoadedColumnData> data) {
        return new TickSnapshot(Map.of(player.getUUID(),"minecraft:overworld"),
                Map.of(player.getUUID(),data),128,false);
    }

    private Long2ObjectMap<LoadedColumnData> captureRows() {
        var held=state.takeFreshIncomingBatchForProbe();
        var data=columns.probe(state,level,null,2048,held==null?null:held.batch());
        if(held!=null)state.republishHeldBatch(held.batch(),held.offerGeneration(),data.isEmpty()?null:data);
        return data;
    }

    private void tick() {
        if (++age>300) throw new AssertionError("LSS native check timed out at stage "+stage);
        if (stage==0) { setup(); return; }
        if (stage==1) {
            if (age<10) return; // Finish native light work from fixture placement first.
            if (frozen==null) {
                expected=SectionSerializer.serializeColumn(level,level.getChunk(0,0),0,0);
                var copy=LssColumnSnapshot.capture(level,level.getChunk(0,0),0,0);
                set(new BlockPos(8,96,8),Blocks.GOLD_BLOCK.defaultBlockState());
                frozen=CompletableFuture.supplyAsync(copy::encode,worker);
                return;
            }
            if (!frozen.isDone()) return;
            require(Arrays.equals(expected.serializedSections(),frozen.join().serializedSections()),
                    "worker wire bytes equal native serializer before a later live block edit");
            require(level.getBlockState(new BlockPos(8,96,8)).is(Blocks.GOLD_BLOCK),
                    "snapshot encoding preserves the edited live world");
            set(new BlockPos(8,96,8),Blocks.STONE.defaultBlockState());
            settle=age;stage=10;return;
        }
        if (stage==10) {
            if (age-settle<8) return;
            expected=SectionSerializer.serializeColumn(level,level.getChunk(0,0),0,0);
            rows=captureRows();
            require(rows.isEmpty(),"capture returns without waiting for encoding");
            require(LssAsyncColumns.mustWait(processor,state,snapshot(new Long2ObjectOpenHashMap<>()),request),
                    "pending loaded snapshot blocks disk fallback");
            stage=2;return;
        }
        if (stage==2) {
            rows=captureRows();
            ready=rows.get(position);
            if (ready==null) return;
            require(Arrays.equals(expected.serializedSections(),ready.serializedSections()),
                    "production worker bytes match native serialization including sky and steel blocks");
            require(captureRows().get(position)==ready,
                    "completed row survives repeated latest-wins publication");
            require(LssAsyncColumns.mustWait(processor,state,snapshot(new Long2ObjectOpenHashMap<>()),request),
                    "completion alone cannot bypass an older empty routing snapshot");
            require(!LssAsyncColumns.mustWait(processor,state,snapshot(rows),request),
                    "matching ready snapshot releases the native routing gate");
            long liveMarks=LssLiveUpdates.notifications();
            set(new BlockPos(8,96,8),Blocks.GOLD_BLOCK.defaultBlockState());
            set(new BlockPos(9,96,8),Blocks.EMERALD_ORE.defaultBlockState());
            set(new BlockPos(8,96,8),Blocks.STONE.defaultBlockState());
            long marked=LssLiveUpdates.notifications()-liveMarks;
            require(marked<=1,"multiple edits in one loaded column coalesce within the server tick");
            require(service.getDirtyTracker().isPending("minecraft:overworld",position),
                    "live edits of an already encoded column enter native dirty tracking without a disk save");
            require(service.settingsConfig().dirtyBroadcastIntervalTicks()==20,"native effective LSS config broadcasts live edits every 20 ticks");
            checks.add("Live edits: existing encoded column marked dirty without a disk save; same-tick changes coalesced; native broadcast interval 20 ticks");
            processor.invalidateTimestamps("minecraft:overworld",new long[]{position});
            require(LssAsyncColumns.mustWait(processor,state,snapshot(rows),request),
                    "overtaking invalidation blocks stale ready bytes");
            stage=3;return;
        }
        if (stage==3) {
            rows=captureRows();
            var replacement=rows.get(position);
            if (replacement==null || replacement==ready) return;
            require(!LssAsyncColumns.mustWait(processor,state,snapshot(rows),request),
                    "stale copy is recaptured with new invalidation authority");
            require(columns.statistics().stale()>0,"stale guard rejection was observed");
            LssAsyncColumns.consumed(processor,state,position);
            require(columns.statistics().pending()==0&&columns.statistics().retainedBytes()==0,
                    "consumption releases metadata and retained byte reservation");
            captureRows();
            processor.notifyPlayerRemoved(player.getUUID(),state.registration());
            require(columns.statistics().pending()==0,"native disconnect clears pending loaded metadata");
            stage=4;return;
        }
        if (stage==4) {
            if (columns.statistics().retainedBytes()!=0) return;
            require(columns.statistics().completed()>=2&&!columns.statistics().failed(),
                    "background jobs completed without contained synchronous fallback");
            blocker=()->{
                encoderBlocked.complete(null);
                try{releaseEncoder.await();}catch(InterruptedException stopped){Thread.currentThread().interrupt();}
            };
            ((LssProbeQueueAccess)(Object)columns).gv2$executor().execute(blocker);
            stage=5;return;
        }
        if(stage==5){
            if(!encoderBlocked.isDone())return;
            state=new PlayerRequestState(player,4,4);
            state.setRegisteredDimension("minecraft:overworld");
            ((LssProbeServiceAccess)service).gv2$players().put(player.getUUID(),state);
            IncomingRequest[] requests=new IncomingRequest[33];
            for(int i=0;i<requests.length;i++){
                int cx=16+i;
                long key=new net.minecraft.world.level.ChunkPos(cx,0).pack();
                boolean forced=level.getForceLoadedChunks().contains(key);stressForced.put(key,forced);
                if(!forced)level.setChunkForced(cx,0,true);
                level.getChunk(cx,0);
                requests[i]=new IncomingRequest(cx,0,0);
            }
            state.offerIncomingBatch(new IncomingBatch(requests));
            settle=age;stage=6;return;
        }
        if(stage==6){
            captureRows();
            require(columns.statistics().retainedBytes()>=0&&columns.statistics().retainedBytes()<=32L*1024*1024,
                    "blocked encoder retains at most its 32 MiB reservation");
            if(age-settle<20)return;
            int queued=((LssProbeQueueAccess)(Object)columns).gv2$executor().getQueue().size();
            require(queued>0&&queued<=32&&columns.statistics().pending()==33,
                    "33 loaded requests preserve metadata while bounded encoder queue is saturated");
            // Exercise the compatibility transition while jobs still await the worker.
            ((LssProbeQueueAccess)(Object)columns).gv2$disable(new IllegalStateException("intentional LSS probe failure"));
            var fallbackRequest=new IncomingRequest(16,0,0);
            long fallbackPosition=PositionUtil.packPosition(16,0);
            require(LssAsyncColumns.mustWait(processor,state,snapshot(new Long2ObjectOpenHashMap<>()),fallbackRequest),
                    "failure transition retains the gate against the preceding empty snapshot");
            var firstFallback=fallbackColumn(16,0);
            Long2ObjectMap<LoadedColumnData> fallbackA=new Long2ObjectOpenHashMap<>();
            fallbackA.put(fallbackPosition,firstFallback);
            columns.fallbackRows(state,fallbackA);
            var snapshotA=snapshot(fallbackA);
            require(!LssAsyncColumns.mustWait(processor,state,snapshotA,fallbackRequest),
                    "exact synchronous fallback row releases the compatibility gate");
            Long2ObjectMap<LoadedColumnData> fallbackB=new Long2ObjectOpenHashMap<>();
            fallbackB.put(fallbackPosition,fallbackColumn(16,0));
            columns.fallbackRows(state,fallbackB);
            require(fallbackB.get(fallbackPosition)==firstFallback
                            && !LssAsyncColumns.mustWait(processor,state,snapshotA,fallbackRequest),
                    "new fallback publication preserves the identity held by a lagging router");
            processor.invalidateTimestamps("minecraft:overworld",new long[]{fallbackPosition});
            require(LssAsyncColumns.mustWait(processor,state,snapshotA,fallbackRequest),
                    "fallback authority is also revoked by an overtaking invalidation");
            Long2ObjectMap<LoadedColumnData> fallbackC=new Long2ObjectOpenHashMap<>();
            fallbackC.put(fallbackPosition,fallbackColumn(16,0));columns.fallbackRows(state,fallbackC);
            require(!LssAsyncColumns.mustWait(processor,state,snapshot(fallbackC),fallbackRequest),
                    "new fallback authority permits the replacement row");
            processor.notifyPlayerRemoved(player.getUUID(),state.registration());
            require(columns.statistics().pending()==0&&columns.statistics().retainedBytes()==0,
                    "disconnect cancels every queued or unadmitted snapshot before worker resumes");
            releaseEncoder.countDown();finish(null);
        }
    }

    private LoadedColumnData fallbackColumn(int cx,int cz){
        var authority=processor.captureLoadedProbe("minecraft:overworld",PositionUtil.packPosition(cx,cz),state.registration());
        return authority.bind(SectionSerializer.serializeColumn(level,level.getChunk(cx,cz),cx,cz));
    }

    private void set(BlockPos pos,BlockState value) {
        originals.putIfAbsent(pos,level.getBlockState(pos));level.setBlock(pos,value,3);
    }
    private void require(boolean valid,String text) {
        if(!valid)throw new AssertionError(text);checks.add(text);
    }
    private void finish(Throwable failure) {
        if(done)return;done=true;
        if(failure!=null)failure.printStackTrace();
        var statistics=columns==null?null:columns.statistics();
        var diagnostic=new LinkedHashMap<String,Object>();
        if(state!=null){
            diagnostic.put("incoming",state.peekIncomingBatch()==null?-1:state.peekIncomingBatch().size());
            diagnostic.put("wantSet",state.peekWantSet()==null?-1:state.peekWantSet().size());
            diagnostic.put("skipProbe",state.skipProbe(position));
            diagnostic.put("retired",state.registration().isRetired());
        }
        if(level!=null)diagnostic.put("chunkLoaded",level.getChunkSource().getChunkNow(0,0)!=null);
        releaseEncoder.countDown();
        if(columns!=null){
            if(blocker!=null)((LssProbeQueueAccess)(Object)columns).gv2$executor().remove(blocker);
            columns.close();
        }
        if(worker!=null)worker.shutdownNow();
        if(player!=null){((LssProbeServiceAccess)service).gv2$players().remove(player.getUUID(),state);player.discard();}
        if(level!=null)for(var entry:originals.entrySet())level.setBlock(entry.getKey(),entry.getValue(),3);
        if(level!=null&&!wasForced)level.setChunkForced(0,0,false);
        if(level!=null)for(var entry:stressForced.entrySet()){
            var cp=net.minecraft.world.level.ChunkPos.unpack(entry.getKey());
            level.setChunkForced(cp.x(),cp.z(),entry.getValue());
        }
        try {
            var result=new LinkedHashMap<String,Object>();
            result.put("status",failure==null?"PASS":"FAIL");result.put("mode","lss-async");
            result.put("checks",checks);result.put("ticks",age);result.put("statistics",statistics);
            result.put("compatibility_failure_injected",stage==6);
            if(failure!=null)result.put("diagnostic",diagnostic);
            if(failure!=null)result.put("error",failure.toString());
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(result));
        }catch(Exception error){throw new RuntimeException(error);}
    }
}
