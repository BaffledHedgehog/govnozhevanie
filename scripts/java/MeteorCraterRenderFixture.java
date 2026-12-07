package dev.govnoshevanie2;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

/** Real production crater in an isolated flat world; incrementally restores the complete footprint. */
public final class MeteorCraterRenderFixture implements ModInitializer {
    private static final int X=256,Z=256,RIM=80;
    private final Path work=Path.of(System.getProperty("gv2.bloomWork"));
    private final Long2IntOpenHashMap old=new Long2IntOpenHashMap();
    private final List<net.minecraft.world.level.ChunkPos> ownedTickets=new ArrayList<>();
    private ServerPlayer player;private ServerLevel level;private int stage,cursor,ground,age,oldView;private String view="";
    private it.unimi.dsi.fastutil.objects.ObjectIterator<it.unimi.dsi.fastutil.longs.Long2IntMap.Entry> restoration;
    private final MeteorCraterPlan plan=MeteorCraterPlan.create(123);
    public void onInitialize(){
        ServerTickEvents.END_SERVER_TICK.register(server->{try{
            if(player==null){player=server.getPlayerList().getPlayerByName("GV2BloomCheck");if(player==null)return;level=player.level();oldView=server.getPlayerList().getViewDistance();server.getPlayerList().setViewDistance(10);player.setGameMode(GameType.SPECTATOR);player.teleportTo(level,X+.5,190,Z+.5,Set.of(),0,90,false);
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"time set noon");
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"weather clear 1000000");
            }
            if(++age>9000)throw new AssertionError("crater render fixture timeout");
            if(stage==0){
                // One flat terrain chunk per tick, never a global world scan.
                int cx=(X-RIM>>4)+cursor%11,cz=(Z-RIM>>4)+cursor/11;
                long key=net.minecraft.world.level.ChunkPos.pack(cx,cz);
                if(!level.getForceLoadedChunks().contains(key)){level.setChunkForced(cx,cz,true);ownedTickets.add(new net.minecraft.world.level.ChunkPos(cx,cz));}
                level.getChunk(cx,cz);
                if(++cursor==121){ground=level.getHeight(Heightmap.Types.WORLD_SURFACE,X,Z);cursor=0;stage=1;}
            }else if(stage==1){
                long deadline=System.nanoTime()+3_000_000;
                int checked=0;
                while(cursor<plan.bottom.length&&checked<2048&&System.nanoTime()<deadline){
                    int i=cursor++,x=X+i%MeteorCraterPlan.DIAMETER-MeteorCraterPlan.RADIUS,z=Z+i/MeteorCraterPlan.DIAMETER-MeteorCraterPlan.RADIUS;
                    for(int y=ground+plan.bottom[i];y<=ground+plan.top[i];y++)remember(new BlockPos(x,y,z));checked++;
                }
                if(cursor==plan.bottom.length){cursor=0;stage=2;}
            }else if(stage==2){
                int changed=0;long deadline=System.nanoTime()+3_000_000;
                while(cursor<(RIM*2+1)*(RIM*2+1)&&changed<768&&System.nanoTime()<deadline){
                    int x=cursor%(RIM*2+1)-RIM,z=cursor/(RIM*2+1)-RIM;cursor++;
                    if(x*x+z*z>RIM*RIM)continue;
                    var pos=new BlockPos(X+x,ground-1,Z+z);remember(pos);level.setBlock(pos,Blocks.GRASS_BLOCK.defaultBlockState(),2|16);changed++;
                }
                if(cursor==(RIM*2+1)*(RIM*2+1)){if(!MeteorExplosions.enqueue(level,new Vec3(X+.5,ground,Z+.5),123))throw new AssertionError("meteor queue busy");stage=3;}
            }else if(stage==3&&!MeteorExplosions.pending(level)){
                Files.writeString(work.resolve("crater-ready.txt"),Integer.toString(ground));stage=4;
            }else if(stage==4){
                Path request=work.resolve("request.txt");if(Files.exists(request)){
                    String requested=Files.readString(request).trim();
                    if(!requested.equals(view)){
                        view=requested;
                        Vec3 position=switch(view){case "top"->new Vec3(X+.5,ground+155,Z+.5);case "side"->new Vec3(X+.5,ground+45,Z-95);default->new Vec3(X+82,ground+95,Z-82);};
                        player.teleportTo(level,position.x,position.y,position.z,Set.of(),0,45,false);Files.writeString(work.resolve("ready.txt"),view);
                    }
                }
                if(Files.exists(work.resolve("crater-captured.txt"))){restoration=old.long2IntEntrySet().iterator();stage=5;}
            }else if(stage==5){
                restoreBatch(4_000_000,1024);
                if(!restoration.hasNext()){finish();Files.writeString(work.resolve("crater-restored.txt"),"restored");stage=6;}
            }
        }catch(Exception error){throw new RuntimeException(error);}});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(level!=null&&stage!=6){if(restoration==null)restoration=old.long2IntEntrySet().iterator();while(restoration.hasNext())restoreBatch(50_000_000,4096);finish();}});
    }
    private void remember(BlockPos pos){if(!old.containsKey(pos.asLong()))old.put(pos.asLong(),Block.BLOCK_STATE_REGISTRY.getId(level.getBlockState(pos)));}
    private void restoreBatch(long duration,int limit){long deadline=System.nanoTime()+duration;int count=0;while(restoration.hasNext()&&count++<limit&&System.nanoTime()<deadline){var entry=restoration.next();level.setBlock(BlockPos.of(entry.getLongKey()),Block.BLOCK_STATE_REGISTRY.byId(entry.getIntValue()),2|16);}}
    private void finish(){for(var chunk:ownedTickets)level.setChunkForced(chunk.x(),chunk.z(),false);level.getServer().getPlayerList().setViewDistance(oldView);old.clear();}
}
