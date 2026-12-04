package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import java.nio.file.*;
import java.util.*;

/** Native item ticks verify same-belt merging, capacity, component safety and cross-belt isolation. */
public final class ConveyorMergeProbe implements ModInitializer {
    final Path work=Path.of(System.getProperty("gv2.beamWork"));final BlockPos a=new BlockPos(33,250,1),b=a.east();
    final Map<BlockPos,BlockState> saved=new LinkedHashMap<>();final List<ItemEntity> items=new ArrayList<>();final List<String> checks=new ArrayList<>();
    ServerLevel world;boolean forced,done,cleaned;int phase=-1,age;
    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{world=server.overworld();forced=world.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(2,0));if(!forced)world.setChunkForced(2,0,true);});
        ServerTickEvents.END_SERVER_TICK.register(server->{if(done || world==null)return;try{
            if(phase<0){if(!world.hasChunkAt(a))return;set(a,Content.MECHANICAL_CONVEYOR.defaultBlockState().setValue(BlockStateProperties.FACING,Direction.EAST));set(b,world.getBlockState(a));begin(0);}
            if(phase==1){Conveyors.work(world,a,world.getBlockState(a));Conveyors.work(world,b,world.getBlockState(b));}
            if(phase==2)for(var item:items)if(!item.isRemoved())Conveyors.markResident(item,item.getX()<34?a:b,world.getGameTime());
            if(++age<85)return;
            var alive=items.stream().filter(item->!item.isRemoved()).toList();
            if(phase==0){require(alive.size()==2 && count(false)==64 && count(true)==1,"inactive belt merges 64 single ores; differently named ore stays separate");begin(1);}
            else if(phase==1){require(alive.size()==2 && count(false)==96 && alive.stream().allMatch(item->item.getItem().getCount()<=64),"active blocked vertical belt merges 96 ores into two bounded stacks without loss");begin(2);}
            else if(phase==2){require(alive.size()==2 && alive.stream().mapToInt(item->item.getItem().getCount()).sum()==33,"adjacent active vertical belts do not merge neighboring 16 and 17 item stacks");begin(3);}
            else{require(alive.size()==1 && count(false)==32,"ordinary items away from conveyors retain native merging");done=true;cleanup();write("PASS","");}
        }catch(Throwable failure){failure.printStackTrace();done=true;cleanup();write("FAIL",failure.toString());}});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done){done=true;cleanup();write("FAIL","stopped before native item ticks completed");}});
    }
    void set(BlockPos pos,BlockState state){if(world.getBlockEntity(pos)!=null)throw new AssertionError("occupied probe cell");saved.putIfAbsent(pos,world.getBlockState(pos));world.setBlock(pos,state,3);}
    void begin(int next){items.forEach(ItemEntity::discard);items.clear();phase=next;age=0;
        if(phase==0){for(int i=0;i<64;i++)spawn(33.5,1,false);spawn(33.5,1,true);}
        else if(phase==1){set(a,world.getBlockState(a).setValue(BlockStateProperties.FACING,Direction.UP));set(b,world.getBlockState(a));set(a.above().north(),Blocks.STONE.defaultBlockState());set(b.above().north(),Blocks.STONE.defaultBlockState());for(int i=0;i<96;i++)spawn(33.5,1,false);}
        else if(phase==2){spawn(33.9,16,false);spawn(34.1,17,false);}
        else{for(int i=0;i<32;i++)spawn(38.5,1,false);}
    }
    void spawn(double x,int count,boolean named){var stack=new ItemStack(Items.IRON_ORE,count);if(named)stack.set(DataComponents.CUSTOM_NAME,Component.literal("separate"));var item=new ItemEntity(world,x,phase==0?251.01:250.7,phase==0?1.5:.875,stack);item.setNoGravity(true);item.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);world.addFreshEntity(item);items.add(item);if(phase==2)Conveyors.markResident(item,x<34?a:b,world.getGameTime());}
    int count(boolean named){return items.stream().filter(item->!item.isRemoved() && item.getItem().has(DataComponents.CUSTOM_NAME)==named).mapToInt(item->item.getItem().getCount()).sum();}
    void require(boolean valid,String message){if(!valid)throw new AssertionError(message);checks.add(message);}
    void cleanup(){if(cleaned || world==null)return;cleaned=true;items.forEach(ItemEntity::discard);saved.forEach((pos,state)->world.setBlock(pos,state,3));if(!forced)world.setChunkForced(2,0,false);}
    void write(String status,String error){try{Path report=System.getProperty("gv2.edgeReport")==null?work.resolve("conveyor-merge.json"):Path.of(System.getProperty("gv2.edgeReport"));Files.writeString(report,new Gson().toJson(Map.of("status",status,"checks",checks,"error",error)));}catch(Exception failure){throw new RuntimeException(failure);}}
}
