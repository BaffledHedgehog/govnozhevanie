package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

/** Exercises initial section indexing and live target replacement in a loaded chunk. */
public final class ScopeTargetsProbe implements ModInitializer {
    private final BlockPos base=new BlockPos(312,210,312);
    private final Map<BlockPos,BlockState> saved=new LinkedHashMap<>();
    private final List<String> checks=new ArrayList<>();
    private net.minecraft.server.level.ServerLevel level;private int ticks;private boolean forced,done;
    public void onInitialize(){ServerTickEvents.END_SERVER_TICK.register(server->{
        if(done)return;
        try{
            if(level==null){level=server.overworld();forced=!level.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(19,19));if(forced)level.setChunkForced(19,19,true);level.getChunk(19,19);}
            if(++ticks<60)return;
            var states=List.of(Content.ORE.defaultBlockState(),Blocks.SPAWNER.defaultBlockState(),Blocks.TRIAL_SPAWNER.defaultBlockState(),Blocks.DRIED_GHAST.defaultBlockState(),Blocks.STONE.defaultBlockState());
            for(int i=0;i<states.size();i++){
                var at=base.east(i);if(!level.getBlockState(at).isAir())throw new AssertionError("Occupied test cell: "+at);
                saved.put(at,level.getBlockState(at));level.setBlock(at,states.get(i),3);
            }
            var chunk=level.getChunkSource().getChunkNow(19,19);var index=OreIndex.get(chunk);
            for(int i=0;i<=chunk.getSections().length&&!index.ready(chunk);i++)index.advance(chunk,1);
            require(index.ready(chunk),"bounded section index completes");
            for(int i=0;i<4;i++)require(index.positions.contains(base.east(i).asLong()),"initial scope target indexed: "+states.get(i));
            require(!index.positions.contains(base.east(4).asLong()),"ordinary stone stays unmarked");
            var runs=ScopeOres.runs(index.positions,new Vec3(base.getX()+.5,base.getY()+.5,base.getZ()-10),new Vec3(0,0,1));
            require(runs.get(base.asLong())==4,"all four adjacent target types share the existing private outline run");
            level.setBlock(base.east(),Blocks.STONE.defaultBlockState(),3);
            require(!index.positions.contains(base.east().asLong()),"removing a spawner updates an already-built index");
            level.setBlock(base.east(4),Blocks.DRIED_GHAST.defaultBlockState(),3);
            require(index.positions.contains(base.east(4).asLong()),"placing dried ghast updates an already-built index");
            level.setBlock(base.east(4),Blocks.TRIAL_SPAWNER.defaultBlockState(),3);
            require(index.positions.contains(base.east(4).asLong()),"replacing one highlight target with another retains the marker");
            finish(server,null);
        }catch(Throwable failure){finish(server,failure);}
    });}
    private void require(boolean value,String name){if(!value)throw new AssertionError(name);checks.add(name);}
    private void finish(net.minecraft.server.MinecraftServer server,Throwable failure){
        done=true;saved.forEach((p,s)->level.setBlock(p,s,3));if(forced)level.setChunkForced(19,19,false);
        try{Files.writeString(Path.of(System.getProperty("gv2.beamWork"),"scope-targets.json"),new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",failure==null?"PASS":"FAIL","checks",checks,"error",failure==null?"":failure.toString())));}catch(Exception e){e.printStackTrace();}
        if(failure!=null)failure.printStackTrace();server.halt(false);
    }
}
