import com.google.gson.GsonBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.*;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

public final class MeteorCraterRenderClient implements ClientModInitializer {
    private final Path work=Path.of(System.getProperty("gv2.bloomWork"));
    private final String[] views={"oblique","top","side"};
    private int ticks,stage,age,ground;private boolean auth,done;
    public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(mc->{try{
        if(done)return;if(++ticks>8800)throw new AssertionError("crater client timeout");
        if(mc.getCurrentServer()!=null)mc.getCurrentServer().setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        mc.options.cloudStatus().set(CloudStatus.OFF);mc.options.fov().set(80);
        if(mc.player==null||mc.level==null||mc.gui.screen()!=null||mc.gui.overlay()!=null)return;
        if(!auth){auth=true;mc.player.connection.sendCommand("register gv2-isolated-render gv2-isolated-render");mc.player.connection.sendCommand("login gv2-isolated-render");}
        if(!mc.gui.hud.isHidden()&&ticks%30==0)KeyMapping.click(mc.options.keyToggleGui.getDefaultKey());
        if(!Files.exists(work.resolve("crater-ready.txt")))return;
        ground=Integer.parseInt(Files.readString(work.resolve("crater-ready.txt")).trim());
        if(stage>=views.length){
            Files.writeString(work.resolve("crater-captured.txt"),"done");
            if(Files.exists(work.resolve("crater-restored.txt")))finish(mc,null);return;
        }
        String view=views[stage];Files.writeString(work.resolve("request.txt"),view);
        if(!Files.exists(work.resolve("ready.txt"))||!Files.readString(work.resolve("ready.txt")).equals(view)){age=0;return;}
        Vec3 delta=new Vec3(256.5,ground-10,256.5).subtract(mc.player.getEyePosition());
        mc.player.setYRot((float)Math.toDegrees(Math.atan2(-delta.x,delta.z)));mc.player.setXRot((float)-Math.toDegrees(Math.atan2(delta.y,delta.horizontalDistance())));mc.player.setOldRot();
        if(++age<65)return;
        Screenshot.grab(mc.gameDirectory,"meteor-crater-"+view+".png",mc.gameRenderer.mainRenderTarget(),1,c->{});stage++;age=0;
    }catch(Throwable failure){finish(mc,failure.toString());}});}
    private void finish(Minecraft mc,String error){done=true;try{var report=new LinkedHashMap<String,Object>();report.put("error",error);report.put("surface_y",ground);report.put("radius",64);report.put("depth",28);report.put("restored",Files.exists(work.resolve("crater-restored.txt")));report.put("ticks",ticks);Files.writeString(work.resolve("client-result.json"),new GsonBuilder().setPrettyPrinting().create().toJson(report));}catch(Exception failure){failure.printStackTrace();}mc.stop();}
}
