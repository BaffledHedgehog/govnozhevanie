package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import java.nio.file.*;
import java.util.*;

/** Native piston generation through a remote edge, with a heart on only one side. */
public final class LaserMagnetProbe implements ModInitializer {
    private static final BlockPos A=new BlockPos(1288,250,1512), B=A.east(8192);
    private static final BlockPos CONNECTOR=A.west(), HEART=A.west(2), NEAR=HEART.west(), FAR=B.south();
    private static final BlockPos PISTON=B.offset(-1,0,2), INPUT=PISTON.below(), START=PISTON.east(), END=PISTON.east(2);
    private final Map<BlockPos,BlockState> originals=new LinkedHashMap<>();
    private final Map<Long,Boolean> forces=new LinkedHashMap<>();
    private final List<String> checks=new ArrayList<>();
    private MinecraftServer server;private ServerLevel level;private CopperNetworks.Network network;
    private boolean done;private int phase,age,total;private long pulseTick;
    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(s->{server=s;level=Boolean.getBoolean("gv2.magnetNether")?s.getLevel(Level.NETHER):s.overworld();network=CopperNetworks.get(level);
            for(var pos:positions()){
                var chunk=ChunkPos.containing(pos);forces.putIfAbsent(chunk.pack(),level.getForceLoadedChunks().contains(chunk.pack()));
                level.setChunkForced(chunk.x(),chunk.z(),true);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(s->{if(done || level==null)return;
            try{if(++total>500)throw new AssertionError("timeout phase="+phase+" "+diagnostic());tick();}
            catch(Throwable error){finish(error);}
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s->{if(!done)finish(new AssertionError("stopped early"));});
    }
    private List<BlockPos> positions(){return List.of(A,B,CONNECTOR,HEART,NEAR,FAR,FAR.east(),B.east(),PISTON,INPUT,START,END,PISTON.east(3));}
    private boolean stable(){var local=network.members.get(NEAR.asLong());return local!=null && local==network.members.get(FAR.asLong()) && !local.dirty && local.hearts==1;}
    private void tick(){
        age++;
        switch(phase){
            case 0 -> {
                for(var pos:positions())if(level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4)==null)return;
                for(var pos:positions()){
                    require(level.getBlockState(pos).isAir() && level.getBlockEntity(pos)==null,"fixture starts in empty sky");
                    originals.put(pos,level.getBlockState(pos));
                }
                var copper=Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState();
                set(A,Content.LASER_EXCHANGER.defaultBlockState());set(B,Content.LASER_EXCHANGER.defaultBlockState());
                set(CONNECTOR,copper);set(NEAR,copper);set(FAR,copper);set(FAR.east(),copper);
                set(PISTON,Blocks.STICKY_PISTON.defaultBlockState().setValue(BlockStateProperties.FACING,Direction.EAST));
                set(START,Blocks.LODESTONE.defaultBlockState());
                LaserExchangers.connect(level,A,B);set(HEART,Content.MECHANISM_HEART.defaultBlockState());
                next();
            }
            case 1 -> {
                if(!stable())return;
                if(!network.installedTickets.contains(ChunkPos.containing(A).pack()) || !network.installedTickets.contains(ChunkPos.containing(B).pack()))return;
                for(var entry:forces.entrySet()){var pos=ChunkPos.unpack(entry.getKey());level.setChunkForced(pos.x(),pos.z(),entry.getValue());}
                require(true,"both regions stay loaded by circuit tickets, without test forceloads or nearby players");
                require(!level.getBlockState(B.east()).is(Content.MECHANISM_HEART),"remote generator has no local heart");
                require(network.members.get(NEAR.asLong())==network.members.get(FAR.asLong()),"8192-block link makes one component with one heart");
                network.pulse(START);network.tick();
                require(CopperNetworks.voltage(level,NEAR)==25 && CopperNetworks.voltage(level,FAR)==25,"remote magnetic pulse supplies 25 at both ends");
                pulseTick=level.getGameTime();next();
            }
            case 2 -> {
                if(level.getGameTime()-pulseTick<6)return;
                require(CopperNetworks.voltage(level,NEAR)==0 && CopperNetworks.voltage(level,FAR)==0,"remote pulse expires without stored or duplicated energy");
                set(INPUT,Blocks.REDSTONE_BLOCK.defaultBlockState());next();
            }
            case 3 -> {
                if(!level.getBlockState(END).is(Blocks.LODESTONE))return;
                require(level.getBlockState(PISTON).getValue(BlockStateProperties.EXTENDED),"native sticky piston pushes remote lodestone");
                require(CopperNetworks.voltage(level,NEAR)==25 && CopperNetworks.voltage(level,FAR)==25,"real remote piston extension generates through heartless branch");
                require(network.members.get(NEAR.asLong()).pulses.size()==1,"one movement generates once despite two connected copper contacts");
                pulseTick=level.getGameTime();next();
            }
            case 4 -> {
                if(level.getGameTime()-pulseTick<6)return;
                set(INPUT,Blocks.AIR.defaultBlockState());next();
            }
            case 5 -> {
                if(!level.getBlockState(START).is(Blocks.LODESTONE) || level.getBlockState(PISTON).getValue(BlockStateProperties.EXTENDED))return;
                require(CopperNetworks.voltage(level,NEAR)==25 && CopperNetworks.voltage(level,FAR)==25,"real remote sticky retraction generates through heartless branch");
                require(network.members.get(NEAR.asLong()).pulses.size()==1,"sticky retraction has no duplicate pulse");
                pulseTick=level.getGameTime();next();
            }
            case 6 -> {
                if(level.getGameTime()-pulseTick<6)return;
                set(HEART,Blocks.AIR.defaultBlockState());next();
            }
            case 7 -> {
                if(network.rebuild!=null || !network.seeds.isEmpty() || age<5)return;
                require(!network.members.containsKey(NEAR.asLong()) && !network.members.containsKey(FAR.asLong()),"removing the only heart disables both linked regions");
                int count=network.data.pulses.size();network.pulse(START);
                require(network.data.pulses.size()==count,"heartless linked graph cannot generate energy");
                set(HEART,Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState());
                set(B.east(),Content.MECHANISM_HEART.defaultBlockState());next();
            }
            case 8 -> {
                if(!stable())return;
                network.pulse(START);network.tick();
                require(CopperNetworks.voltage(level,NEAR)==25 && CopperNetworks.voltage(level,FAR)==25,"moving the sole heart to the generator end preserves bidirectional generation");
                pulseTick=level.getGameTime();next();
            }
            case 9 -> {
                if(level.getGameTime()-pulseTick<6)return;
                set(B.east(),Blocks.AIR.defaultBlockState());set(HEART,Content.MECHANISM_HEART.defaultBlockState());next();
            }
            case 10 -> {
                if(!stable())return;
                set(CONNECTOR,Blocks.COPPER_BLOCK.weathering().oxidized().defaultBlockState());next();
            }
            case 11 -> {
                if(network.rebuild!=null || !network.seeds.isEmpty() || age<5)return;
                require(!network.members.containsKey(FAR.asLong()),"fully oxidized connector disconnects the remote generator from its sole heart");
                require(LaserExchangers.peer(level,A.asLong())==B.asLong(),"oxidation breaks copper conduction without deleting the laser pair");
                int count=network.data.pulses.size();network.pulse(START);network.tick();
                require(network.data.pulses.size()==count && CopperNetworks.voltage(level,FAR)==0,"magnetite cannot energize a branch isolated by oxidized copper");
                set(CONNECTOR,Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState());next();
            }
            case 12 -> {
                if(!stable())return;
                require(!level.getBlockState(B.east()).is(Content.MECHANISM_HEART),"repair needs no second heart");
                set(INPUT,Blocks.REDSTONE_BLOCK.defaultBlockState());next();
            }
            case 13 -> {
                if(!level.getBlockState(END).is(Blocks.LODESTONE))return;
                require(CopperNetworks.voltage(level,NEAR)==25 && CopperNetworks.voltage(level,FAR)==25,"cleaned and waxed connector restores native remote piston generation");
                finish(null);
            }
        }
    }
    private void set(BlockPos pos,BlockState state){level.setBlock(pos,state,3);}
    private void next(){phase++;age=0;}
    private void require(boolean value,String label){if(!value)throw new AssertionError(label+" "+diagnostic());if(!checks.contains(label))checks.add(label);}
    private String diagnostic(){var a=network.members.get(NEAR.asLong());var b=network.members.get(FAR.asLong());return "same="+(a!=null&&a==b)+", local="+(a==null?"null":a.hearts+"/"+a.dirty+"/"+CopperNetworks.voltage(level,NEAR))+", remote="+(b==null?"null":b.hearts+"/"+b.dirty+"/"+CopperNetworks.voltage(level,FAR));}
    private void finish(Throwable failure){
        if(done)return;done=true;if(failure!=null)failure.printStackTrace();
        if(level!=null){
            LaserExchangers.removed(level,A);
            for(var entry:originals.entrySet())level.setBlock(entry.getKey(),entry.getValue(),3);
            for(var entry:forces.entrySet()){var pos=ChunkPos.unpack(entry.getKey());level.setChunkForced(pos.x(),pos.z(),entry.getValue());}
        }
        try{var report=Map.of("status",failure==null?"PASS":"FAIL","checks",checks,"phase",phase,"dimension",level.dimension().identifier().toString(),"error",failure==null?"":failure.toString());
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(report));
        }catch(Exception error){throw new RuntimeException(error);}
    }
}
