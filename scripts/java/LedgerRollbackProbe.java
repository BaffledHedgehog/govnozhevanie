package dev.govnoshevanie2;

import com.github.quiltservertools.ledger.database.DatabaseManager;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import kotlin.ResultKt;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import kotlin.coroutines.CoroutineContext;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlin.coroutines.intrinsics.IntrinsicsKt;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Isolated three-mechanic Ledger rollback test, without the unrelated machine regression suite. */
public final class LedgerRollbackProbe implements ModInitializer {
    private final LinkedHashMap<BlockPos,BlockState> original=new LinkedHashMap<>();
    private final List<String> checks=new ArrayList<>(),failures=new ArrayList<>();
    private ServerLevel level;private MinecraftServer server;private CompletableFuture<Void> actorReady;
    private boolean started,done;private int ticks;
    private static final GameProfile ACTOR=new GameProfile(UUID.nameUUIDFromBytes("GV2LedgerProbe".getBytes(java.nio.charset.StandardCharsets.UTF_8)),"GV2LedgerProbe");

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s->{server=s;level=s.overworld();
            var origin=new BlockPos(0,level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,0,0),0);
            String originBiome=level.getBiome(origin).unwrapKey().orElseThrow().identifier().toString();
            System.out.println("GV2_SEED_ORIGIN "+level.getSeed()+" "+origin+" "+originBiome);
            if(!originBiome.equals("minecraft:plains"))failures.add("origin is not plains: "+originBiome);
            level.setChunkForced(-38,30,true);actorReady=registerActor();});
        ServerTickEvents.END_SERVER_TICK.register(s->{
            if(s!=server || done)return;
            if(++ticks>1200){failures.add("probe timeout");finish();return;}
            if(started || !actorReady.isDone() || level.getChunkSource().getChunkNow(-38,30)==null)return;
            started=true;
            try {
                actorReady.join();
                for(var p:List.of(new BlockPos(-604,100,489),new BlockPos(-601,101,492),new BlockPos(-602,100,489)))rememberClear(p);
                for(int y=level.getMinY();y<=level.getMinY()+1;y++)for(int x=-605;x<=-601;x++)for(int z=487;z<=491;z++)rememberClear(new BlockPos(x,y,z));
                LedgerRollbackChecks.run(server,level,ACTOR,checks::add,failures::add,this::finish);
            }catch(Throwable e){failures.add(e.toString());finish();}
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s->{if(!done){failures.add("server stopped early");finish();}});
    }
    private void rememberClear(BlockPos p){original.putIfAbsent(p,level.getBlockState(p));level.setBlock(p,Blocks.AIR.defaultBlockState(),3);}
    private CompletableFuture<Void> registerActor() {
        var result=new CompletableFuture<Void>();
        Continuation<Unit> callback=new Continuation<>() {
            public CoroutineContext getContext(){return EmptyCoroutineContext.INSTANCE;}
            public void resumeWith(Object v){try{ResultKt.throwOnFailure(v);result.complete(null);}catch(Throwable e){result.completeExceptionally(e);}}
        };
        try{Object immediate=DatabaseManager.INSTANCE.logPlayer(ACTOR.id(),ACTOR.name(),callback);
            if(immediate!=IntrinsicsKt.getCOROUTINE_SUSPENDED())callback.resumeWith(immediate);
        }catch(Throwable e){result.completeExceptionally(e);}
        return result;
    }
    private void finish() {
        if(done)return;done=true;
        for(var entry:original.entrySet())level.setBlock(entry.getKey(),entry.getValue(),3);
        for(var entity:level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,new net.minecraft.world.phys.AABB(-612,level.getMinY(),480,-592,112,500)))entity.discard();
        level.setChunkForced(-38,30,false);
        var report=new LinkedHashMap<String,Object>();report.put("status",failures.isEmpty()?"PASS":"FAIL");report.put("checks",checks);report.put("failures",failures);
        String json=new com.google.gson.Gson().toJson(report);
        try{Files.writeString(Path.of("../.tools/ledger-rollback-result.json"),json);}catch(Exception e){e.printStackTrace();}
        System.out.println("GV2_LEDGER_ROLLBACK "+json);
    }
}
