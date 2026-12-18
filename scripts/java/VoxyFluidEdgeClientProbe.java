package dev.govnoshevanie2;

import com.google.gson.*;
import dev.govnoshevanie2.probe.OrdinarySkyFrameCapture;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import java.nio.file.*;
import java.util.*;

public final class VoxyFluidEdgeClientProbe implements ClientModInitializer {
    private static final Path WORK=Path.of(System.getProperty("gv2.voxyFluidWork"));
    private static final String MODE=System.getProperty("gv2.voxyFluidMode");
    private String phase="";
    private int settle,age,chunkWait;
    private boolean capturing,sent;
    private final Map<String,Object> evidence=new LinkedHashMap<>();
    public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(this::tick);}
    private void tick(Minecraft client){
        if(client.player==null||client.level==null||client.gui.overlay()!=null)return;
        try{
            if(++age>7000)throw new AssertionError("fluid client timed out");
            if(!FabricLoader.getInstance().isModLoaded("voxy")
                    ||FabricLoader.getInstance().isModLoaded("govnoshevanie2-voxy-compat")!=MODE.equals("compat"))
                throw new AssertionError("fluid adapter negative-control mod set is wrong");
            if(Files.exists(WORK.resolve("error.txt")))throw new AssertionError(Files.readString(WORK.resolve("error.txt")));
            if(!Files.exists(WORK.resolve("phase.json")))return;
            var data=JsonParser.parseString(Files.readString(WORK.resolve("phase.json"))).getAsJsonObject();
            if(!MODE.equals(data.get("mode").getAsString()))return;
            String next=data.get("phase").getAsString();
            if(!next.equals(phase)){phase=next;settle=0;chunkWait=0;capturing=false;sent=false;}
            if(phase.equals("complete")){
                Files.writeString(WORK.resolve(MODE+"-client-result.json"),new Gson().toJson(Map.of("passed",true,"evidence",evidence)));
                client.stop();return;
            }
            if(!phase.equals("near")&&!phase.equals("far"))return;
            if(!client.level.dimension().identifier().toString().equals("minecraft:the_nether"))return;
            client.player.setYRot(0);client.player.yRotO=0;client.player.setXRot(0);client.player.xRotO=0;
            client.options.fov().set(30);
            var pos=client.player.position();
            if(Math.abs(pos.z-(phase.equals("near")?236.5:128.5))>1)return;
            if(Math.abs(pos.y-160)>0.01)throw new AssertionError("fluid fixture camera displaced vertically: player="+pos);
            boolean near=phase.equals("near"),all= true;
            int loadedBits=0,chunkIndex=0;
            for(int x=-2;x<=1;x++)for(int z=15;z<=16;z++){
                boolean loaded=client.level.getChunkSource().getChunk(x,z,ChunkStatus.FULL,false)!=null;
                if(loaded)loadedBits|=1<<chunkIndex;
                chunkIndex++;
                if(near!=loaded)all=false;
            }
            if(!all){
                settle=0;
                if(++chunkWait>400)throw new AssertionError("fluid chunk loading timed out phase="+phase
                        +" player="+pos+" chunk="+((int)Math.floor(pos.x)>>4)+","+((int)Math.floor(pos.z)>>4)
                        +" target_order=x[-2,-1,0,1],z[15,16] loaded_bits="+Integer.toBinaryString(loadedBits)
                        +" expected="+(near?"11111111":"0"));
                return;
            }
            chunkWait=0;
            if(sent)return;
            if(!capturing){
                if(++settle<(near?180:140))return;
                var camera=client.gameRenderer.mainCamera();
                if(Math.abs(camera.position().y-161.62)>0.02)throw new AssertionError("fluid camera eye height is wrong: "+camera.position());
                evidence.put(phase,Map.of("native_target_chunks_loaded",near,"x",camera.position().x,"y",camera.position().y,"z",camera.position().z,"fov",camera.getFov(),"yaw",camera.yRot(),"pitch",camera.xRot()));
                OrdinarySkyFrameCapture.begin("fluid-"+MODE+"-"+phase);capturing=true;return;
            }
            if(OrdinarySkyFrameCapture.complete()){
                Files.writeString(WORK.resolve("command.txt"),phase+"_done");sent=true;
            }
        }catch(Throwable failure){
            try{Files.writeString(WORK.resolve("command.txt"),"fail");Files.writeString(WORK.resolve(MODE+"-client-result.json"),new Gson().toJson(Map.of("passed",false,"error",failure.toString())));}catch(Exception ignored){}
            client.stop();
        }
    }
}
