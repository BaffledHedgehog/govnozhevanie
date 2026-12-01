package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import java.nio.file.*;
import java.util.*;

/** Actual network budget check: several belts share a single available point. */
public final class ConveyorBudgetProbe implements ModInitializer {
    private final BlockPos heart=new BlockPos(280,180,280);
    private final Map<BlockPos,BlockState> old=new LinkedHashMap<>();
    private final List<ItemEntity> items=new ArrayList<>();
    private ServerLevel level; private int ticks; private boolean forced,done;
    private CopperNetworks.Network network;
    public void onInitialize(){ServerTickEvents.END_SERVER_TICK.register(server->{
        if(done)return;
        try{
            if(level==null){level=server.overworld();forced=!level.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(17,17));if(forced)level.setChunkForced(17,17,true);level.getChunk(17,17);}
            if(++ticks<60)return;
            if(ticks==60){
                network=CopperNetworks.get(level);
                place(heart,Content.MECHANISM_HEART.defaultBlockState());
                place(heart.east(),Blocks.COPPER_GRATE.weathering().unaffected().defaultBlockState());
                place(heart.east(2),Blocks.COPPER_BLOCK.weathering().unaffected().defaultBlockState());
                for(var at:List.of(heart.east(3),heart.east(2).north(),heart.east(2).south()))
                    place(at,Content.MECHANICAL_CONVEYOR.defaultBlockState().setValue(BlockStateProperties.FACING,Direction.EAST));
                place(heart.west(),Blocks.LODESTONE.defaultBlockState());return;
            }
            var c=network.members.get(heart.asLong());if(c==null||c.dirty)return;
            if(c.cores.size()!=3)throw new AssertionError("Expected three attached belts: "+c.cores.size());
            network.pulse(heart.west());
            c.pulses.clear();c.pulses.add(new CopperData.Pulse(heart.asLong(),level.getGameTime()+5,1));
            for(var at:List.of(heart.east(3),heart.east(2).north(),heart.east(2).south())){
                var item=new ItemEntity(level,at.getX()+.5,at.getY()+1.01,at.getZ()+.5,new ItemStack(Items.DIAMOND));item.setNoGravity(true);items.add(item);level.addFreshEntity(item);
            }
            network.tick();
            for(var item:items)if(item.getDeltaMovement().x<.9)throw new AssertionError("Belt was not powered by the shared single point: "+item.getDeltaMovement());
            for(long at:c.cores)if(CopperNetworks.voltage(level,BlockPos.of(at))!=1)throw new AssertionError("A belt consumed charge");
            finish(server,null);
        }catch(Throwable failure){finish(server,failure);}
    });}
    private void place(BlockPos at,BlockState state){if(!level.getBlockState(at).isAir())throw new AssertionError("Occupied test cell: "+at);old.put(at,level.getBlockState(at));level.setBlock(at,state,3);}
    private void finish(net.minecraft.server.MinecraftServer server,Throwable failure){
        done=true;items.forEach(ItemEntity::discard);
        if(network!=null){network.data.pulses.removeIf(p->p.anchor()==heart.asLong());var c=network.members.get(heart.asLong());if(c!=null)c.pulses.clear();}
        old.forEach((at,state)->level.setBlock(at,state,3));
        if(forced)level.setChunkForced(17,17,false);
        try{Files.writeString(Path.of(System.getProperty("gv2.beamWork"),"conveyor-budget.json"),new com.google.gson.Gson().toJson(Map.of("status",failure==null?"PASS":"FAIL","error",failure==null?"":failure.toString(),"workingBelts",items.size())));}catch(Exception e){e.printStackTrace();}
        if(failure!=null)failure.printStackTrace();server.halt(false);
    }
}
