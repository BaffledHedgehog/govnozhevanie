import com.google.gson.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.*;
import java.nio.file.*;
import java.util.*;

/** Framebuffer captures only; no operating-system input or visible desktop. */
public final class NexusTerrainClientProbe implements ClientModInitializer {
    private static final Path WORK=Path.of(System.getProperty("gv2.nexusWork"));
    private final List<String> captures=new ArrayList<>();private int age,settle;private String phase="";private boolean pending,finished;
    public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(client->{if(finished)return;
        try{
            if(++age>9000)throw new AssertionError("terrain client timeout "+phase);
            if(client.gui.screen() instanceof net.minecraft.client.gui.screens.DisconnectedScreen)throw new AssertionError("terrain client disconnected");
            if(client.player==null||client.level==null||client.gui.overlay()!=null||!Files.exists(WORK.resolve("phase.json")))return;
            var j=JsonParser.parseString(Files.readString(WORK.resolve("phase.json"))).getAsJsonObject();var next=j.get("phase").getAsString();
            if(!next.equals(phase)){phase=next;settle=0;pending=false;}
            if(!phase.endsWith("preview")||pending)return;
            client.player.setYRot(j.get("yaw").getAsFloat());client.player.setXRot(j.get("pitch").getAsFloat());if(!client.gui.hud.isHidden())client.gui.hud.toggle();
            if(++settle<100)return;pending=true;String name="nexus-badapple-"+System.getProperty("gv2.nexusRenderer")+"-"+phase+".png",captured=phase;
            if(client.options.getEffectiveRenderDistance()<12||client.level.getChunkSource().getLoadedChunksCount()<50)throw new AssertionError("terrain camera lacks its requested view distance/chunks");
            if(!client.level.dimension().identifier().getPath().startsWith("nexus/")||client.player.position().distanceTo(new net.minecraft.world.phys.Vec3(j.get("x").getAsDouble(),j.get("y").getAsDouble(),j.get("z").getAsDouble()))>2)throw new AssertionError("terrain camera not at requested native position");
            Screenshot.grab(client.gameDirectory,name,client.gameRenderer.mainRenderTarget(),1,ignored->client.execute(()->{
                try{
                    captures.add(name);Files.writeString(WORK.resolve("command.txt"),captured+"_done");
                    if(captured.equals("terrain_side_preview")){
                        finished=true;Files.writeString(WORK.resolve("client-result.json"),new Gson().toJson(Map.of("passed",true,"captures",captures,"checks",List.of("native terrain rendered after runtime registry handshake","actual overhead and side framebuffer captures"))));client.stop();
                    }
                }catch(Throwable error){fail(client,error);}
            }));
        }catch(Throwable error){fail(client,error);}
    });}
    private void fail(Minecraft client,Throwable error){finished=true;error.printStackTrace();try{Files.writeString(WORK.resolve("fail.txt"),error.toString());Files.writeString(WORK.resolve("client-result.json"),new Gson().toJson(Map.of("passed",false,"error",error.toString(),"captures",captures)));}catch(Exception ignored){}client.stop();}
}
