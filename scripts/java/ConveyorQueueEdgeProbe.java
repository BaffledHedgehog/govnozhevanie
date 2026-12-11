package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

/** Native item ticks test a capped column whose horizontal output is backed up. */
public final class ConveyorQueueEdgeProbe implements ModInitializer {
    final BlockPos base=new BlockPos(40,290,8),cap=base.above(2),output=cap.east();
    final Map<BlockPos,BlockState> saved=new LinkedHashMap<>();
    final List<String> checks=new ArrayList<>(),failures=new ArrayList<>();
    final List<ItemEntity> owned=new ArrayList<>();
    ServerLevel world;ItemEntity front,rear;boolean forced,ready,done,handoffActive;int age,phase;
    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{world=server.overworld();forced=world.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(2,0));if(!forced)world.setChunkForced(2,0,true);});
        ServerTickEvents.END_SERVER_TICK.register(server->{
            if(done||world==null||world.getChunkSource().getChunkNow(2,0)==null)return;
            try{
                if(!ready){
                    for(int x=38;x<=42;x++)for(int z=6;z<=10;z++)for(int y=289;y<=294;y++){
                        var pos=new BlockPos(x,y,z);if(!world.getBlockState(pos).isAir()||world.getBlockEntity(pos)!=null)throw new AssertionError("occupied fixture: "+pos);
                    }
                    ready=true;beginHandoff();
                }
                if(handoffActive){tickHandoff();return;}
                age++;
                if(age==35){
                    int expected=phase==0?2:70;
                    check(owned.stream().filter(e->!e.isRemoved()).mapToInt(e->e.getItem().getCount()).sum()==expected,"phase "+phase+": blocked output conserves all "+expected+" items");
                    if(phase==0)check(front.isAlive()&&rear.isAlive()&&!front.getBoundingBox().intersects(rear.getBoundingBox()),
                            "different incoming item queues before occupied cap instead of overlapping its resident; front="+front.position()+", rear="+rear.position());
                    else check(owned.stream().filter(e->!e.isRemoved()).allMatch(e->e.getItem().getCount()<=64),"same-item handoff never exceeds native stack capacity");
                    ((Container)world.getBlockEntity(output)).clearContent();
                }
                var container=(Container)world.getBlockEntity(output);
                if(age>35&&container.countItem(Items.IRON_ORE)==(phase==0?2:70)&&owned.stream().allMatch(ItemEntity::isRemoved)){
                    check(true,"phase "+phase+": clearing the output drains the entire queue exactly once");
                    if(phase++==1){finish(null);return;}begin();
                }
                if(age>70)throw new AssertionError("queue did not drain; phase="+phase+", age="+age);
                Conveyors.work(world,base,world.getBlockState(base));
                Conveyors.work(world,base.above(),world.getBlockState(base.above()));
                Conveyors.work(world,cap,world.getBlockState(cap));
            }catch(Throwable failure){failure.printStackTrace();finish(failure);}
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done)finish(new AssertionError("stopped early"));});
    }
    void beginHandoff(){
        clean();age=0;handoffActive=true;
        var vertical=base.east().above();
        set(base,belt(Direction.EAST));set(vertical,belt(Direction.UP));set(vertical.above(),belt(Direction.UP));
        front=spawn(base.getX()+.5,base.getY()+1.01,base.getZ()+.5,1,"handoff");
    }
    void tickHandoff(){
        age++;
        Conveyors.work(world,base,world.getBlockState(base));
        if(front.isAlive()&&front.getY()>base.getY()+1.12){
            check(true,"horizontal-to-UP handoff rises within "+age+" native item ticks; y="+front.getY());
            handoffActive=false;clean();begin();return;
        }
        if(age>8)throw new AssertionError("horizontal-to-UP handoff stayed at lip for 8 ticks; item="
                +front.position()+", velocity="+front.getDeltaMovement());
    }
    void begin(){
        clean();age=0;
        for(int x=38;x<=42;x++)for(int z=6;z<=10;z++)set(new BlockPos(x,289,z),Blocks.STONE.defaultBlockState());
        set(base,belt(Direction.UP));set(base.above(),belt(Direction.UP));set(cap,belt(Direction.EAST));set(output,Blocks.BARREL.defaultBlockState());
        var container=(Container)world.getBlockEntity(output);for(int i=0;i<container.getContainerSize();i++)container.setItem(i,new ItemStack(Items.STONE,64));
        front=spawn(cap.getX()+.5,cap.getY()+1,cap.getZ()+.5,phase==0?1:60,"front");
        rear=spawn(base.getX()+.5,base.getY()+.05,base.getZ()-.126,phase==0?1:10,phase==0?"rear":"front");
    }
    BlockState belt(Direction direction){return Content.MECHANICAL_CONVEYOR.defaultBlockState().setValue(BlockStateProperties.FACING,direction);}
    void set(BlockPos pos,BlockState state){saved.putIfAbsent(pos,world.getBlockState(pos));world.setBlock(pos,state,3);}
    ItemEntity spawn(double x,double y,double z,int count,String name){
        var stack=new ItemStack(Items.IRON_ORE,count);stack.set(DataComponents.CUSTOM_NAME,Component.literal(name));
        var item=new ItemEntity(world,x,y,z,stack);item.setDeltaMovement(Vec3.ZERO);world.addFreshEntity(item);owned.add(item);return item;
    }
    void check(boolean valid,String message){(valid?checks:failures).add(message);}
    void clean(){owned.forEach(ItemEntity::discard);owned.clear();if(output!=null&&world.getBlockEntity(output) instanceof Container c)c.clearContent();saved.forEach((p,s)->world.setBlock(p,s,3));saved.clear();}
    void finish(Throwable failure){
        if(done)return;done=true;if(failure!=null)failures.add(failure.toString());
        if(world!=null){clean();if(!forced)world.setChunkForced(2,0,false);}
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new Gson().toJson(Map.of("status",failures.isEmpty()?"PASS":"FAIL","checks",checks,"failures",failures)));}catch(Exception error){throw new RuntimeException(error);}
    }
}
