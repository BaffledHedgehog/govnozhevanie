package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import dev.govnoshevanie2.barrelrefreshprobe.mixin.LinkedBarrelRefreshAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerBlockEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Publishes a native barrel-load callback in the middle of a comparator refresh lookup. */
public final class LinkedBarrelRefreshProbe implements ModInitializer {
    private static final BlockPos A=new BlockPos(4,280,4),B=A.east(3),C=A.south(3);
    private static Runnable publication;
    public static void lookup(BlockPos pos) {if(pos.equals(A)&&publication!=null){var action=publication;publication=null;action.run();}}
    private final Map<BlockPos,BlockState> originals=new LinkedHashMap<>();
    private final List<String> checks=new ArrayList<>();
    private ServerLevel level;
    private Set<BlockPos> previousQueue;
    private LinkedBarrelBlockEntity first,second;
    private boolean forced,done,owned;
    private int age;
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server->{level=server.overworld();forced=level.getForceLoadedChunks().contains(0L);level.setChunkForced(0,0,true);level.getChunk(0,0);});
        ServerTickEvents.END_SERVER_TICK.register(server->{if(done||++age<40)return;
            try {if(age==40)run();if(age==41){check(first.getItem(0).getCount()==13&&first.getItem(0)==second.getItem(0),"native following tick retains one shared inventory");finish("");}}
            catch(Throwable error){error.printStackTrace();finish(error.toString());}
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done)finish("early stop");});
    }
    private void run() {
        previousQueue=LinkedBarrelRefreshAccess.pending().remove(level);owned=true;
        for(var pos:List.of(A,B,C)) {
            if(!level.getBlockState(pos).isAir()||level.getBlockEntity(pos)!=null)throw new AssertionError("occupied fixture "+pos);
            originals.put(pos,level.getBlockState(pos));level.setBlock(pos,Content.LINKED_BARREL.defaultBlockState(),2);
        }
        first=(LinkedBarrelBlockEntity)level.getBlockEntity(A);second=(LinkedBarrelBlockEntity)level.getBlockEntity(B);
        check(LinkedBarrels.connect(level,first,second),"fixture connects real native endpoints");first.setItem(0,new ItemStack(Items.DIAMOND,13));
        seed(A,C);
        publication=()->ServerBlockEntityEvents.BLOCK_ENTITY_LOAD.invoker().onLoad(second,level);
        LinkedBarrels.refreshOutputs(level);
        check(pending().equals(Set.of(B)),"new endpoint publication during lookup is retained for next pass without CME");
        LinkedBarrels.refreshOutputs(level);check(pending().isEmpty(),"next pass drains newly published endpoint");
        seed(A,C);publication=()->ServerBlockEntityEvents.BLOCK_ENTITY_LOAD.invoker().onLoad(first,level);
        LinkedBarrels.refreshOutputs(level);check(pending().equals(Set.of(A)),"current endpoint can requeue itself without iterator invalidation");
        LinkedBarrels.refreshOutputs(level);check(pending().isEmpty(),"self-requeued endpoint drains on the next pass");
        var many=new LinkedHashSet<BlockPos>();for(int i=0;i<35;i++)many.add(new BlockPos(2+i%8,282,2+i/8));
        LinkedBarrelRefreshAccess.pending().put(level,many);
        LinkedBarrels.refreshOutputs(level);check(pending().size()==19,"one pass consumes exactly the 16-entry budget");
        LinkedBarrels.refreshOutputs(level);check(pending().size()==3,"second pass preserves remaining work");
        LinkedBarrels.refreshOutputs(level);check(pending().isEmpty(),"third pass completes the bounded backlog");
        var missing=new BlockPos(1_000_000,280,1_000_000);check(!PistonChunkGuard.isLoaded(level,missing),"missing-chunk fixture starts unloaded");
        seed(missing,A);LinkedBarrels.refreshOutputs(level);
        check(!PistonChunkGuard.isLoaded(level,missing)&&pending().isEmpty(),"unloaded stale endpoint is discarded without requesting its chunk");
        ServerBlockEntityEvents.BLOCK_ENTITY_LOAD.invoker().onLoad(first,level);
        check(pending().equals(Set.of(A)),"later native BE publication queues comparator refresh again");
        LinkedBarrels.refreshOutputs(level);
        check(first.getItem(0).getCount()==13&&first.getItem(0)==second.getItem(0),"reentrant refresh never copies or removes shared contents");
    }
    private Set<BlockPos> pending(){return LinkedBarrelRefreshAccess.pending().getOrDefault(level,Set.of());}
    private void seed(BlockPos... positions){LinkedBarrelRefreshAccess.pending().put(level,new LinkedHashSet<>(List.of(positions)));}
    private void check(boolean passed,String detail){if(!passed)throw new AssertionError(detail);checks.add(detail);}
    private void finish(String error) {
        if(done)return;done=true;publication=null;
        if(owned){for(var entry:originals.entrySet()){if(level.getBlockEntity(entry.getKey())instanceof Container container)container.clearContent();level.setBlock(entry.getKey(),entry.getValue(),2);}LinkedBarrelRefreshAccess.pending().remove(level);if(previousQueue!=null)LinkedBarrelRefreshAccess.pending().put(level,previousQueue);}
        if(!forced&&level!=null)level.setChunkForced(0,0,false);
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error))+"\n");}
        catch(Exception failure){throw new RuntimeException(failure);}
    }
}
