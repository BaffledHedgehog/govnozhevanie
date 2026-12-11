package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

/** Native circuit: all three belt types share one unit and stop without it. */
public final class ConveyorRoutingPowerProbe implements ModInitializer {
    final BlockPos heart=new BlockPos(40,280,8),normal=heart.east(3),crossing=heart.east(2).north(),router=heart.east(2).south();
    final Map<BlockPos,BlockState> saved=new LinkedHashMap<>();
    final List<ItemEntity> items=new ArrayList<>();final List<String> checks=new ArrayList<>();
    ServerLevel level;CopperNetworks.Network network;boolean forced,ready,done;int stage,ticks;Container output;
    public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{level=server.overworld();forced=level.getForceLoadedChunks().contains(ChunkPos.pack(2,0));if(!forced)level.setChunkForced(2,0,true);});
        ServerTickEvents.END_SERVER_TICK.register(server->{
            if(done||level==null||!level.areEntitiesLoaded(ChunkPos.pack(2,0))||!level.areEntitiesActuallyLoadedAndTicking(new ChunkPos(2,0)))return;
            try{
                if(++ticks>100)throw new AssertionError("power fixture timeout, stage="+stage);
                if(!ready){
                    ready=true;network=CopperNetworks.get(level);
                    put(heart,Content.MECHANISM_HEART.defaultBlockState());
                    put(heart.east(),Blocks.COPPER_GRATE.weathering().unaffected().defaultBlockState());
                    put(heart.east(2),Blocks.COPPER_BLOCK.weathering().unaffected().defaultBlockState());
                    put(normal,Content.MECHANICAL_CONVEYOR.defaultBlockState().setValue(BlockStateProperties.FACING,Direction.EAST));
                    put(crossing,Content.CONVEYOR_CROSSING.defaultBlockState());put(router,Content.CONVEYOR_ROUTER.defaultBlockState());
                    put(router.east(),Blocks.BARREL.defaultBlockState());output=(Container)level.getBlockEntity(router.east());
                    return;
                }
                var circuit=network.members.get(heart.asLong());if(circuit==null||circuit.dirty)return;
                if(stage==0){
                    check(circuit.cores.containsAll(List.of(normal.asLong(),crossing.asLong(),router.asLong())),"all three conveyor types register as active circuit terminals");
                    for(int i=0;i<3;i++){var item=new ItemEntity(level,normal.getX()+.5,normal.getY()+1.01,normal.getZ()+.5,new ItemStack(Items.IRON_ORE,17));
                        item.getItem().set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("power-"+i));item.setNoGravity(true);level.addFreshEntity(item);items.add(item);}
                    Conveyors.work(level,normal,level.getBlockState(normal));stage=1;return;
                }
                if(stage==1){
                    BlockPos[] positions={normal,crossing,router};
                    for(int i=0;i<3;i++){var p=positions[i];items.get(i).teleportTo(p.getX()+.5,p.getY()+1.01,p.getZ()+.5);items.get(i).setDeltaMovement(Vec3.ZERO);}
                    circuit.pulses.clear();circuit.pulses.add(new CopperData.Pulse(heart.asLong(),level.getGameTime()+5,1));
                    network.active.add(circuit);network.tick();
                    check(items.get(0).getDeltaMovement().x>.9,"ordinary conveyor works at one voltage");
                    check(items.get(1).getDeltaMovement().x>.9,"crossing works at one voltage");
                    check(items.get(2).isRemoved()&&output.countItem(Items.IRON_ORE)==17,"router feeds its output at one voltage");
                    for(var pos:positions)check(CopperNetworks.voltage(level,pos)==1,"conveyor does not spend the shared point at "+pos);
                    circuit.pulses.clear();
                    for(int i=0;i<2;i++){var p=positions[i];items.get(i).teleportTo(p.getX()+.5,p.getY()+1.01,p.getZ()+.5);items.get(i).setDeltaMovement(Vec3.ZERO);}
                    stage=2;return;
                }
                network.tick();
                check(items.get(0).getDeltaMovement().horizontalDistanceSqr()<1.0E-9&&items.get(1).getDeltaMovement().horizontalDistanceSqr()<1.0E-9,"unpowered conveyors apply no movement");
                check(items.stream().filter(e->!e.isRemoved()).mapToInt(e->e.getItem().getCount()).sum()+output.countItem(Items.IRON_ORE)==51,"circuit transfer conserves all 51 items");
                finish(null);
            }catch(Throwable failure){failure.printStackTrace();finish(failure);}
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done)finish(new AssertionError("power fixture stopped early"));});
    }
    void put(BlockPos pos,BlockState state){if(!level.getBlockState(pos).isAir()||level.getBlockEntity(pos)!=null)throw new AssertionError("occupied power fixture: "+pos);saved.put(pos,level.getBlockState(pos));level.setBlock(pos,state,3);}
    void check(boolean valid,String message){if(!valid)throw new AssertionError(message);checks.add(message);}
    void finish(Throwable failure){
        if(done)return;done=true;
        items.forEach(ItemEntity::discard);if(output!=null)output.clearContent();
        if(network!=null){var circuit=network.members.get(heart.asLong());if(circuit!=null)circuit.pulses.clear();network.data.pulses.removeIf(p->p.anchor()==heart.asLong());}
        if(level!=null){saved.forEach((p,s)->level.setBlock(p,s,3));if(!forced)level.setChunkForced(2,0,false);}
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",failure==null?"PASS":"FAIL","checks",checks,"error",failure==null?"":failure.toString()))+"\n");}catch(Exception error){throw new RuntimeException(error);}
    }
}
