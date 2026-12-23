package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ComparatorBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Native weak/strong queries and live dust must obey the same copper contact faces. */
public final class CopperDirectionProbe implements ModInitializer {
    private static final BlockPos SOURCE=new BlockPos(280,300,280);
    private record Case(BlockState state,Direction heartSide){}
    private final Map<BlockPos,BlockState> originals=new LinkedHashMap<>();
    private final List<Case> cases=new ArrayList<>();
    private final List<String> checks=new ArrayList<>();
    private ServerLevel level;private CopperNetworks.Network network;
    private boolean setup,done,forced,pulsed,analog;private int index,faceIndex,age,total;
    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{level=server.overworld();network=CopperNetworks.get(level);});
        ServerTickEvents.END_SERVER_TICK.register(server->{if(done||level==null)return;try{
            if(++total>3000)throw new AssertionError("timeout case="+index+" face="+faceIndex+" analog="+analog);
            tick();
        }catch(Throwable failure){finish(failure);}});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done)finish(new AssertionError("stopped early"));});
    }
    private void tick(){
        if(!setup){
            var chunk=ChunkPos.containing(SOURCE);forced=!level.getForceLoadedChunks().contains(chunk.pack());
            level.setChunkForced(chunk.x(),chunk.z(),true);level.getChunk(chunk.x(),chunk.z());
            for(int x=-3;x<=3;x++)for(int y=-2;y<=2;y++)for(int z=-3;z<=3;z++){
                var pos=SOURCE.offset(x,y,z);if(level.getBlockEntity(pos)!=null)throw new AssertionError("fixture would overwrite block entity at "+pos);
                originals.put(pos,level.getBlockState(pos));
            }
            for(var block:Blocks.COPPER_CHAIN.asList())for(var axis:Direction.Axis.values())
                for(var side:Direction.values())if(side.getAxis()==axis)
                    cases.add(new Case(block.defaultBlockState().setValue(BlockStateProperties.AXIS,axis),side));
            for(var type:new SlabType[]{SlabType.BOTTOM,SlabType.TOP}){
                var state=Blocks.CUT_COPPER_SLAB.asList().getFirst().defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE,type);
                cases.add(new Case(state,type==SlabType.TOP?Direction.UP:Direction.DOWN));
                cases.add(new Case(state,Direction.WEST));
            }
            for(var half:Half.values()){
                var state=Blocks.COPPER_TRAPDOOR.asList().getFirst().defaultBlockState().setValue(BlockStateProperties.HALF,half);
                cases.add(new Case(state,half==Half.TOP?Direction.UP:Direction.DOWN));
            }
            for(var facing:Direction.Plane.HORIZONTAL){
                var state=Blocks.CUT_COPPER_STAIRS.asList().getFirst().defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,facing);
                cases.add(new Case(state,Direction.DOWN));
            }
            setup=true;start();return;
        }
        if(network.rebuild!=null||!network.seeds.isEmpty())return;
        var component=network.members.get(SOURCE.asLong());
        boolean conducting=analog||CopperContacts.isConductor(cases.get(index).state);
        if(conducting&&(component==null||component.dirty||component.hearts!=1))return;
        if(!pulsed){
            if(component!=null){component.pulses.clear();component.pulses.add(new CopperData.Pulse(SOURCE.asLong(),level.getGameTime()+100,500));network.active.add(component);}
            pulsed=true;age=0;return;
        }
        age++;
        if(!analog&&(age==2||age==3)){
            // Exercise updatePort on an already built and charged graph as well as
            // the initial rebuild's endpoint registration.
            level.setBlock(SOURCE.relative(Direction.values()[faceIndex]),
                    age==2?Blocks.AIR.defaultBlockState():receiverState(Direction.values()[faceIndex]),3);
        }
        if(age<(analog?10:6))return;
        if(analog){
            var comparator=SOURCE.east();
            require(!CopperContacts.supportsFace(level.getBlockState(SOURCE),Direction.EAST),"vertical chain has no east-facing physical contact");
            require(((ComparatorBlockEntity)level.getBlockEntity(comparator)).getOutputSignal()==7,"comparator samples voltage through an unsupported chain face");
            require(component.comparatorOutputs.containsKey(comparator.asLong()),"analog sampler keeps its voltage notification subscription");
            finish(null);return;
        }
        var test=cases.get(index);var sourceState=level.getBlockState(SOURCE);
        {
            var face=Direction.values()[faceIndex];
            var receiver=SOURCE.relative(face);var towardSource=face.getOpposite();
            boolean supported=CopperContacts.supportsFace(sourceState,face);
            int expected=conducting&&supported?15:0;
            String label="case="+index+" "+sourceState+" face="+face+" expected="+expected;
            require(level.getSignal(SOURCE,towardSource)==expected,"native weak signal "+label);
            require(level.getDirectSignal(SOURCE,towardSource)==expected,"native strong signal "+label);
            require(sourceState.getSignal(level,SOURCE,towardSource)==expected,"direct block-state weak query "+label);
            require(sourceState.getDirectSignal(level,SOURCE,towardSource)==expected,"direct block-state strong query "+label);
            require(level.getControlInputSignal(SOURCE,towardSource,false)==expected,"native control input "+label);
            if(component!=null)require(component.endpoints.containsKey(receiver.asLong())==supported,"receiver endpoint notification geometry "+label);
            if(face.getAxis()!=Direction.Axis.Y){
                require(level.getBlockState(receiver).getValue(BlockStateProperties.POWER)==expected,"live native dust "+label);
            }else require(level.getBlockState(receiver).getValue(BlockStateProperties.LIT)==(expected>0),"live native lamp "+label);
            if(sourceState.hasProperty(BlockStateProperties.AXIS))
                require(supported==(face.getAxis()==sourceState.getValue(BlockStateProperties.AXIS)),"chain face mask exposes exactly its two axis ends "+label);
        }
        var oldFace=Direction.values()[faceIndex];
        level.setBlock(SOURCE.relative(oldFace),oldFace==Direction.DOWN?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState(),3);
        faceIndex++;
        if(faceIndex<Direction.values().length&&Direction.values()[faceIndex]==test.heartSide)faceIndex++;
        if(faceIndex<Direction.values().length){
            level.setBlock(SOURCE.relative(Direction.values()[faceIndex]),receiverState(Direction.values()[faceIndex]),3);
            age=0;return;
        }
        if(++index<cases.size())start();else{
            analog=true;start();
        }
    }
    private void start(){
        var previous=network.members.get(SOURCE.asLong());if(previous!=null){previous.pulses.clear();network.active.add(previous);}
        for(var pos:originals.keySet())level.setBlock(pos,pos.getY()==SOURCE.getY()-1?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState(),3);
        var test=analog?new Case(Blocks.COPPER_CHAIN.asList().getFirst().defaultBlockState().setValue(BlockStateProperties.AXIS,Direction.Axis.Y),Direction.DOWN):cases.get(index);
        level.setBlock(SOURCE.relative(test.heartSide),Content.MECHANISM_HEART.defaultBlockState(),3);
        level.setBlock(SOURCE,test.state,3);
        if(analog)level.setBlock(SOURCE.east(),Blocks.COMPARATOR.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.WEST),3);
        else{
            faceIndex=0;if(Direction.values()[faceIndex]==test.heartSide)faceIndex++;
            level.setBlock(SOURCE.relative(Direction.values()[faceIndex]),receiverState(Direction.values()[faceIndex]),3);
        }
        pulsed=false;age=0;
    }
    private BlockState receiverState(Direction side){
        return (side.getAxis()==Direction.Axis.Y?Blocks.REDSTONE_LAMP:Blocks.REDSTONE_WIRE).defaultBlockState();
    }
    private void require(boolean valid,String message){if(!valid)throw new AssertionError(message);checks.add(message);}
    private void finish(Throwable failure){
        if(done)return;done=true;if(failure!=null)failure.printStackTrace();
        if(level!=null){
            var component=network.members.get(SOURCE.asLong());if(component!=null){component.pulses.clear();network.active.add(component);}
            for(var entry:originals.entrySet())level.setBlock(entry.getKey(),entry.getValue(),3);
            if(forced){var chunk=ChunkPos.containing(SOURCE);level.setChunkForced(chunk.x(),chunk.z(),false);}
        }
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",failure==null?"PASS":"FAIL","checks",checks,"cases",index,"error",failure==null?"":failure.toString())));}
        catch(Exception error){throw new RuntimeException(error);}
    }
}
