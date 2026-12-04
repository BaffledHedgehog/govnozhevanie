package dev.govnoshevanie2;
import com.google.gson.Gson;
import dev.govnoshevanie2.probe.mixin.ItemMergePerfAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import java.nio.file.*;
import java.lang.management.ManagementFactory;
import java.util.*;

/** Fixed native merge workload: no chunk loads/merges are needed for rejected pairs. */
public final class ItemMergePerfProbe implements ModInitializer {
    ServerLevel world;boolean forced,placed,done;int ticks;final BlockPos floor=new BlockPos(40,290,8);
    final List<ItemEntity> owned=new ArrayList<>();final List<String> checks=new ArrayList<>();final Map<String,Object> metrics=new LinkedHashMap<>();
    public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{world=server.overworld();forced=world.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(2,0));if(!forced)world.setChunkForced(2,0,true);});
        ServerTickEvents.END_SERVER_TICK.register(server->{if(done||world==null||++ticks<60)return;try{
            if(!placed){if(!world.getBlockState(floor).isAir()||world.getBlockEntity(floor)!=null)throw new AssertionError("occupied fixture");world.setBlock(floor,Blocks.STONE.defaultBlockState(),3);placed=true;spawn(Items.DIRT,63);spawn(Items.DIRT,2);spawn(Items.COBBLESTONE,1);return;}
            if(ticks<66)return;
            var access=(ItemMergePerfAccess)owned.getFirst();measure("over_capacity",access,owned.get(1));measure("different_type",access,owned.get(2));
            if(owned.get(0).getItem().getCount()!=63||owned.get(1).getItem().getCount()!=2||owned.get(2).getItem().getCount()!=1)throw new AssertionError("incompatible pairs changed inventory");
            checks.add("both rejected native pair workloads preserve all 66 items");finish(null);
        }catch(Throwable failure){failure.printStackTrace();finish(failure);}});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done)finish(new AssertionError("stopped early"));});
    }
    void spawn(Item type,int count){var item=new ItemEntity(world,40.5,291,8.5,new ItemStack(type,count));item.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);world.addFreshEntity(item);owned.add(item);}
    void measure(String name,ItemMergePerfAccess source,ItemEntity other){
        var bean=(com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();long thread=Thread.currentThread().threadId();
        for(int i=0;i<2000;i++)source.gv2$tryMerge(other);
        long allocated=bean.getThreadAllocatedBytes(thread),started=System.nanoTime();for(int i=0;i<20000;i++)source.gv2$tryMerge(other);
        metrics.put(name,Map.of("attempts",20000,"elapsed_ns",System.nanoTime()-started,"allocated_bytes",bean.getThreadAllocatedBytes(thread)-allocated));
    }
    void finish(Throwable failure){if(done)return;done=true;owned.forEach(ItemEntity::discard);if(placed)world.setBlock(floor,Blocks.AIR.defaultBlockState(),3);if(world!=null&&!forced)world.setChunkForced(2,0,false);
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new Gson().toJson(Map.of("status",failure==null?"PASS":"FAIL","checks",checks,"metrics",metrics,"error",failure==null?"":failure.toString())));}catch(Exception error){throw new RuntimeException(error);}}
}
