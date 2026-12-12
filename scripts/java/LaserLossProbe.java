package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Native copper flow probe for laser distance loss and consumer priority. */
public final class LaserLossProbe implements ModInitializer {
    private static final BlockPos A=new BlockPos(1288,250,1512), B=A.east(20_000);
    private static final BlockPos CONNECTOR=A.west(), HEART=A.west(2), NEAR=HEART.west();
    private static final BlockPos ROD=NEAR.west(), ROD_TWO=NEAR.north(), LOCAL_LAMP=NEAR.south(), FAR=B.south(), REMOTE_LAMP=FAR.south();
    private final Map<BlockPos,BlockState> originals=new LinkedHashMap<>();
    private final Map<Long,Boolean> forces=new LinkedHashMap<>();
    private final List<String> checks=new ArrayList<>();
    private MinecraftServer server; private ServerLevel level; private CopperNetworks.Network network;
    private boolean done; private int phase,age,total;

    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(s->{
            server=s; level=s.overworld(); network=CopperNetworks.get(level);
            for(var pos:positions()){
                var chunk=ChunkPos.containing(pos);
                forces.putIfAbsent(chunk.pack(),level.getForceLoadedChunks().contains(chunk.pack()));
                level.setChunkForced(chunk.x(),chunk.z(),true);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(s->{
            if(done||level==null)return;
            try{if(++total>500)throw new AssertionError("timeout phase="+phase+" "+diagnostic());tick();}
            catch(Throwable error){finish(error);}
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s->{if(!done)finish(new AssertionError("stopped early"));});
    }

    private List<BlockPos> positions(){return List.of(A,B,CONNECTOR,HEART,NEAR,ROD,ROD_TWO,LOCAL_LAMP,FAR,REMOTE_LAMP);}

    private boolean stable(){
        var first=network.members.get(NEAR.asLong());
        return first!=null&&first==network.members.get(FAR.asLong())&&!first.dirty
                &&network.rebuild==null&&network.seeds.isEmpty()&&first.hearts==1;
    }

    private void tick(){
        age++;
        switch(phase){
            case 0 -> {
                for(var pos:positions())if(level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4)==null)return;
                for(var pos:positions()){
                    require(level.getBlockState(pos).isAir()&&level.getBlockEntity(pos)==null,"fixture positions are empty");
                    originals.put(pos,level.getBlockState(pos));
                }
                set(A,Content.LASER_EXCHANGER.defaultBlockState());
                set(B,Content.LASER_EXCHANGER.defaultBlockState());
                set(CONNECTOR,Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState());
                set(HEART,Content.MECHANISM_HEART.defaultBlockState());
                set(NEAR,Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState());
                set(ROD,Blocks.LIGHTNING_ROD.waxed().unaffected().defaultBlockState().setValue(BlockStateProperties.FACING,net.minecraft.core.Direction.WEST).setValue(BlockStateProperties.POWERED,true));
                set(ROD_TWO,Blocks.LIGHTNING_ROD.waxed().unaffected().defaultBlockState().setValue(BlockStateProperties.FACING,net.minecraft.core.Direction.NORTH).setValue(BlockStateProperties.POWERED,true));
                set(FAR,Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState());
                set(REMOTE_LAMP,Content.ELECTRIC_LAMP.defaultBlockState());
                LaserExchangers.connect(level,A,B);
                next();
            }
            case 1 -> {
                if(!stable())return;
                var component=network.members.get(NEAR.asLong());
                require(component.power!=null&&component.power.bridgeCount()==1,"native graph compresses copper but retains its laser edge");
                require(component.rods==2,"two powered lightning rods supply the linked component");
                set(REMOTE_LAMP,Blocks.AIR.defaultBlockState());
                set(LOCAL_LAMP,Content.ELECTRIC_LAMP.defaultBlockState());
                next();
            }
            case 2 -> {
                if(!stable())return;
                require(ElectricLamps.state(level).lamps.get(LOCAL_LAMP.asLong())==level.getGameTime(),"same-side lamp receives its full ordinary payment");
                require(CopperNetworks.voltage(level,NEAR)>=1979,"same-side use does not pay remote distance loss");
                set(LOCAL_LAMP,Blocks.AIR.defaultBlockState());
                set(REMOTE_LAMP,Content.ELECTRIC_LAMP.defaultBlockState());
                next();
            }
            case 3 -> {
                if(!stable())return;
                var component=network.members.get(NEAR.asLong());
                require(ElectricLamps.state(level).lamps.get(REMOTE_LAMP.asLong())==level.getGameTime(),"cross-link lamp receives its ordinary payment before loss");
                require(component.power.snapshotBridgeUsage()[0],"committed remote consumer flow crosses the exchanger pair");
                require(CopperNetworks.voltage(level,NEAR)==1,"unaffordable distance fee spends only surplus and preserves voltage");
                require(LaserExchangers.peer(level,A.asLong())==B.asLong(),"laser pair remains linked after low-budget loss");
                set(ROD,Blocks.LIGHTNING_ROD.waxed().unaffected().defaultBlockState().setValue(BlockStateProperties.FACING,net.minecraft.core.Direction.WEST).setValue(BlockStateProperties.POWERED,false));
                set(ROD_TWO,Blocks.LIGHTNING_ROD.waxed().unaffected().defaultBlockState().setValue(BlockStateProperties.FACING,net.minecraft.core.Direction.NORTH).setValue(BlockStateProperties.POWERED,false));
                next();
            }
            case 4 -> {
                if(!stable())return;
                require(CopperNetworks.voltage(level,NEAR)==0,"unpowered source leaves the circuit at zero energy");
                require(LaserExchangers.peer(level,A.asLong())==B.asLong(),"zero energy does not remove laser pairing");
                set(ROD,Blocks.LIGHTNING_ROD.waxed().unaffected().defaultBlockState().setValue(BlockStateProperties.FACING,net.minecraft.core.Direction.WEST).setValue(BlockStateProperties.POWERED,true));
                set(ROD_TWO,Blocks.LIGHTNING_ROD.waxed().unaffected().defaultBlockState().setValue(BlockStateProperties.FACING,net.minecraft.core.Direction.NORTH).setValue(BlockStateProperties.POWERED,true));
                next();
            }
            case 5 -> {
                if(!stable())return;
                require(LaserExchangers.peer(level,A.asLong())==B.asLong(),"recharge preserves the existing laser pair");
                require(ElectricLamps.state(level).lamps.get(REMOTE_LAMP.asLong())==level.getGameTime(),"remote consumer resumes after source recharge");
                require(CopperNetworks.voltage(level,NEAR)==1,"distance loss remains last priority after recharge");
                finish(null);
            }
        }
    }

    private void set(BlockPos pos,BlockState state){level.setBlock(pos,state,3);}
    private void next(){phase++;age=0;}
    private void require(boolean value,String label){if(!value)throw new AssertionError(label+" "+diagnostic());if(!checks.contains(label))checks.add(label);}
    private String diagnostic(){
        var local=network==null?null:network.members.get(NEAR.asLong());
        var remote=network==null?null:network.members.get(FAR.asLong());
        return "same="+(local!=null&&local==remote)+", local="+(local==null?"null":local.hearts+"/"+local.dirty+"/"+CopperNetworks.voltage(level,NEAR))
                +", remote="+(remote==null?"null":remote.hearts+"/"+remote.dirty+"/"+CopperNetworks.voltage(level,FAR));
    }
    private void finish(Throwable failure){
        if(done)return;done=true;if(failure!=null)failure.printStackTrace();
        if(level!=null){
            LaserExchangers.removed(level,A);
            for(var entry:originals.entrySet())level.setBlock(entry.getKey(),entry.getValue(),3);
            for(var entry:forces.entrySet()){var pos=ChunkPos.unpack(entry.getKey());level.setChunkForced(pos.x(),pos.z(),entry.getValue());}
        }
        try{
            var report=Map.of("status",failure==null?"PASS":"FAIL","checks",checks,"phase",phase,"error",failure==null?"":failure.toString());
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(report));
        }catch(Exception error){throw new RuntimeException(error);}
    }
}
