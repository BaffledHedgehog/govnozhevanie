package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.*;
import java.nio.file.*;
import java.util.*;

/** Real item ticks start beside the riser, never pre-positioned on the cap. */
public final class ConveyorCapProbe implements ModInitializer {
    private final BlockPos base=new BlockPos(40,290,8),cap=base.above(2);
    private final Map<BlockPos,BlockState> saved=new LinkedHashMap<>();
    private final List<String> checks=new ArrayList<>(),trace=new ArrayList<>();
    private final List<BlockPos> belts=new ArrayList<>();
    private ServerLevel world;
    private ItemEntity item;
    private net.minecraft.world.entity.Mob mob;
    private BlockPos output;
    private boolean forced,ready,done,onCap;
    private int test=-1,age;
    private Direction direction;

    public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{
            world=server.overworld();forced=world.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(2,0));
            if(!forced)world.setChunkForced(2,0,true);
        });
        ServerTickEvents.END_SERVER_TICK.register(server->{
            if(done||world==null||world.getChunkSource().getChunkNow(2,0)==null)return;
            try{
                if(!ready){
                    for(int x=36;x<=44;x++)for(int z=4;z<=12;z++)for(int y=289;y<=295;y++){
                        var pos=new BlockPos(x,y,z);
                        if(!world.getBlockState(pos).isAir()||world.getBlockEntity(pos)!=null)
                            throw new AssertionError("occupied fixture: "+pos);
                    }
                    ready=true;placement();unrelatedItems();begin();
                }
                var moving=item!=null?item:mob;
                if(!moving.isRemoved()){
                    if(trace.size()<24)trace.add(age+":"+moving.position()+" velocity="+moving.getDeltaMovement());
                    if(moving.getY()>=cap.getY()+.99 && moving.getY()<=cap.getY()+1.3
                            && BlockPos.containing(moving.getX(),cap.getY(),moving.getZ()).equals(cap))onCap=true;
                }
                boolean mobExited=mob!=null && onCap && (mob.getX()-cap.getX()-.5)*direction.getStepX()
                        +(mob.getZ()-cap.getZ()-.5)*direction.getStepZ()>1.5;
                if(moving.isRemoved()||mobExited){
                    require(onCap,"case "+test+": actually traverses cap top before exiting");
                    if(item!=null){
                        var container=(Container)world.getBlockEntity(output);
                        require(container.countItem(Items.IRON_ORE)==17,"case "+test+": 17 ores arrive once in output "+direction);
                    }else require(mobExited,"case "+test+": native mob travels across upper belt "+direction);
                    if(test==79){finish(null);return;}begin();
                }else if(++age>45)throw new AssertionError("case "+test+" "+direction+" did not reach output; "+trace);
                if((test&1)==0)for(var pos:belts)Conveyors.work(world,pos,world.getBlockState(pos));
                else for(int i=belts.size()-1;i>=0;i--){var pos=belts.get(i);Conveyors.work(world,pos,world.getBlockState(pos));}
            }catch(Throwable failure){failure.printStackTrace();finish(failure);}
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done)finish(new AssertionError("stopped early"));});
    }
    private void placement(){
        BlockPos target=new BlockPos(44,291,12);
        saved.putIfAbsent(target,world.getBlockState(target));
        for(Direction face:Direction.values())for(Direction camera:Direction.values()){
            var stack=new ItemStack(Content.MECHANICAL_CONVEYOR.asItem());
            var context=new net.minecraft.world.item.context.DirectionalPlaceContext(world,target,camera,stack,face);
            var result=((BlockItem)stack.getItem()).place(context);
            require(result.consumesAction()&&stack.isEmpty()
                            && world.getBlockState(target).getValue(BlockStateProperties.FACING)==face,
                    "native placement face="+face+", camera="+camera+": arrow follows face and one item is consumed");
            world.setBlock(target,Blocks.AIR.defaultBlockState(),3);
        }
    }
    private void unrelatedItems(){
        set(cap,Content.MECHANICAL_CONVEYOR.defaultBlockState().setValue(BlockStateProperties.FACING,Direction.EAST));
        set(cap.below(),Content.MECHANICAL_CONVEYOR.defaultBlockState().setValue(BlockStateProperties.FACING,Direction.UP));
        var loose=new ItemEntity(world,cap.getX()-.126,cap.getY()+.5,cap.getZ()+.5,new ItemStack(Items.DIRT));
        loose.setDeltaMovement(Vec3.ZERO);world.addFreshEntity(loose);
        try{
            Conveyors.work(world,cap,world.getBlockState(cap));
            require(loose.getDeltaMovement().equals(Vec3.ZERO),"stationary side item without a fresh riser handoff is not lifted");
            world.setBlock(cap.below(),Blocks.AIR.defaultBlockState(),3);
            loose.setDeltaMovement(0,.5,0);
            Conveyors.work(world,cap,world.getBlockState(cap));
            require(loose.getDeltaMovement().equals(new Vec3(0,.5,0)),"ordinary horizontal belt does not attract unrelated side items");
        }finally{loose.discard();}
    }
    private void begin(){
        cleanCase();test++;age=0;onCap=false;trace.clear();
        direction=Direction.Plane.HORIZONTAL.stream().toList().get(test<64?test/16:(test-64)/4);
        for(int x=38;x<=42;x++)for(int z=6;z<=10;z++)set(new BlockPos(x,289,z),Blocks.STONE.defaultBlockState());
        belt(base,Direction.UP);belt(base.above(),Direction.UP);belt(cap,direction);
        belt(cap.relative(direction),direction);belt(cap.relative(direction,2),direction);
        output=cap.relative(direction,3);set(output,Blocks.BARREL.defaultBlockState());
        int side=(test/2)%8;
        double[][] approaches={{-.626,0},{.626,0},{0,-.626},{0,.626},{-.626,-.626},{-.626,.626},{.626,-.626},{.626,.626}};
        if(test<64){
            item=new ItemEntity(world,base.getX()+.5+approaches[side][0],base.getY()+.05,
                    base.getZ()+.5+approaches[side][1],new ItemStack(Items.IRON_ORE,17));
            item.setDeltaMovement(Vec3.ZERO);world.addFreshEntity(item);
        }else{
            mob=net.minecraft.world.entity.EntityTypes.PIG.create(world,net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            mob.removeAllGoals(goal->true);mob.setPersistenceRequired();
            Direction approach=((test-64)/2%2)==0?direction.getOpposite():direction;
            double offset=.5+mob.getBbWidth()/2+.001;
            mob.setPos(base.getX()+.5+approach.getStepX()*offset,base.getY()+.05,base.getZ()+.5+approach.getStepZ()*offset);
            mob.setDeltaMovement(Vec3.ZERO);world.addFreshEntity(mob);
        }
    }
    private void belt(BlockPos pos,Direction face){set(pos,Content.MECHANICAL_CONVEYOR.defaultBlockState().setValue(BlockStateProperties.FACING,face));belts.add(pos);}
    private void set(BlockPos pos,BlockState state){saved.putIfAbsent(pos,world.getBlockState(pos));world.setBlock(pos,state,3);}
    private void require(boolean valid,String message){if(!valid)throw new AssertionError(message);checks.add(message);}
    private void cleanCase(){
        if(item!=null){item.discard();item=null;}
        if(mob!=null){mob.discard();mob=null;}
        if(output!=null&&world.getBlockEntity(output) instanceof Container container)container.clearContent();
        for(var entry:saved.entrySet())world.setBlock(entry.getKey(),entry.getValue(),3);
        saved.clear();belts.clear();
    }
    private void finish(Throwable failure){
        if(done)return;done=true;
        if(world!=null){cleanCase();if(!forced)world.setChunkForced(2,0,false);}
        try{Files.writeString(Path.of(System.getProperty("gv2.conveyorCapReport")),new Gson().toJson(Map.of(
                "status",failure==null?"PASS":"FAIL","checks",checks,"cases_completed",failure==null?80:Math.max(0,test),
                "error",failure==null?"":failure.toString())));}catch(Exception error){throw new RuntimeException(error);}
    }
}
