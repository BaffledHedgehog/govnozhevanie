package dev.govnoshevanie2;

import com.google.gson.Gson;
import dev.govnoshevanie2.probe.NexusRuntimeProbeAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.*;
import net.minecraft.server.level.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.portal.TeleportTransition;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Real density-generated terrain; no picture-block placement or client world substitution. */
public final class NexusTerrainVisualFixture implements ModInitializer {
    private static final Path WORK=Path.of(System.getProperty("gv2.nexusWork"));
    private final List<String> checks=new ArrayList<>();private final List<ChunkPos> tickets=new ArrayList<>();
    private int stage,age,joins,oldJoins,loaded;private boolean finished;private NexusWorlds.World world;
    private ServerPlayer player;private NexusTerrainRules.Spec spec;private CompletableFuture<?> future;private List<ChunkPos> chunks;private int settle;
    public void onInitialize(){
        ServerPlayConnectionEvents.JOIN.register((handler,sender,server)->{if(handler.player.getGameProfile().name().equals("GV2NexusClient"))joins++;});
        ServerTickEvents.END_SERVER_TICK.register(server->{if(finished)return;
            try{
                if(++age>9000)throw new AssertionError("terrain visual timeout "+stage+" chunks="+loaded);
                player=server.getPlayerList().getPlayers().stream().filter(p->p.getGameProfile().name().equals("GV2NexusClient")).findFirst().orElse(null);
                if(player==null)return;
                switch(stage){
                    case 0->{
                        long seed=0;for(;seed<3000000;seed++){
                            var candidate=NexusTerrainRules.create(seed,-64,128);
                            if(candidate.family()==NexusTerrainRules.Family.BAD_APPLE_ISLANDS&&candidate.topology()==NexusTerrainRules.Topology.MASS&&candidate.scale()<45&&NexusBadAppleField.frame(seed,0,0)==10){spec=candidate;break;}
                        }
                        if(spec==null)throw new AssertionError("gallery seed search exhausted");
                        var gen=NexusProfile.create(400000,seed,400000,0);
                        var p=new NexusProfile(gen.id(),seed,400000,0,-64,128,0,NexusProfile.Geometry.ISLANDS,NexusProfile.Terrain.PROCEDURAL,2,80,20,gen.strongholdSalt(),1,96,5,6000,1,true);
                        var compiled=NexusCompiler.compile(server,p,null);world=new NexusWorlds.World(p,compiled.definitions(),new NexusWorlds.Endpoint(Level.OVERWORLD,server.overworld().getRespawnData().pos()));
                        var manager=(NexusRuntimeProbeAccess)(Object)NexusRuntimeProbeAccess.nexus$servers().get(server);manager.nexus$worlds().put(p.id(),world);manager.nexus$open(world);
                        oldJoins=joins;NexusWorlds.configuration(server,player.getUUID());player.connection.switchToConfig();stage=1;phase("wait",0,0,0,0,0);
                    }
                    case 1->{if(joins<=oldJoins)return;
                        player.setGameMode(GameType.SPECTATOR);server.getPlayerList().setViewDistance(14);
                        player.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.NIGHT_VISION,12000,0,false,false));
                        var c=new BlockPos((int)(spec.scale()*4),210,(int)(spec.scale()*3));
                        player.teleport(new TeleportTransition(world.level,net.minecraft.world.phys.Vec3.atCenterOf(c),net.minecraft.world.phys.Vec3.ZERO,180,90,TeleportTransition.PLACE_PORTAL_TICKET));
                        player.connection.send(world.level.clockManager().createFullSyncPacket());
                        chunks=new ArrayList<>();for(int z=-1;z<=(int)Math.ceil(spec.scale()*6/16)+1;z++)for(int x=-1;x<=(int)Math.ceil(spec.scale()*8/16)+1;x++)chunks.add(new ChunkPos(x,z));
                        stage=2;loadNext();
                    }
                    case 2->{if(!future.isDone())return;future.join();if(loaded<chunks.size()){loadNext();return;}
                        checks.add("native FULL chunks generated the Bad Apple silhouette from final_density; seed="+spec.seed()+", frame=10, tile="+(int)(spec.scale()*8)+"x"+(int)(spec.scale()*6)+", chunks="+chunks.size());
                        phase("terrain_top_preview",spec.scale()*4,210,spec.scale()*3,180,90);stage=3;
                    }
                    case 3->{if(command("terrain_top_preview_done")){
                        double x=spec.scale()*4,y=72,z=spec.scale()*6+10;
                        player.teleportTo(x,y,z);phase("terrain_side_preview",x,y,z,180,24);stage=4;
                    }}
                    case 4->{if(command("terrain_side_preview_done")){
                        checks.add("real client captured both overhead coastline and exposed volumetric terrain sides");finish("");
                    }}
                }
            }catch(Throwable failure){failure.printStackTrace();finish(failure.toString());}
        });
    }
    private void loadNext(){
        var loads=new ArrayList<CompletableFuture<?>>();int end=Math.min(chunks.size(),loaded+4);
        for(;loaded<end;loaded++){var c=chunks.get(loaded);tickets.add(c);world.level.getChunkSource().updateChunkForced(c,true);loads.add(world.level.getChunkSource().getChunkFuture(c.x(),c.z(),net.minecraft.world.level.chunk.status.ChunkStatus.FULL,true));}
        future=CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new));
    }
    private void phase(String phase,double x,double y,double z,float yaw,float pitch)throws Exception{
        Files.writeString(WORK.resolve("phase.json"),new Gson().toJson(Map.of("phase",phase,"x",x,"y",y,"z",z,"yaw",yaw,"pitch",pitch)));
    }
    private boolean command(String expected)throws Exception{var p=WORK.resolve("command.txt");if(Files.exists(p)&&Files.readString(p).equals(expected)){Files.delete(p);return true;}return false;}
    private void finish(String error){
        finished=true;if(world!=null&&world.level!=null)for(var c:tickets)world.level.getChunkSource().updateChunkForced(c,false);
        try{Files.writeString(WORK.resolve("server-result.json"),new Gson().toJson(Map.of("passed",error.isEmpty(),"checks",checks,"error",error)));}catch(Exception e){throw new RuntimeException(e);}
    }
}
