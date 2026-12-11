import com.google.gson.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.*;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.world.level.Level;
import java.nio.file.*;
import java.util.*;

/** Uses native key state inside Minecraft on the private desktop; no OS input. */
public final class NetherRoofTravelClient implements ClientModInitializer {
    final Path work=Path.of(System.getProperty("gv2.bloomWork"));
    int ticks,age;boolean auth,done,boosted;
    public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(mc->{try{
        if(done)return;if(++ticks>3000)throw new AssertionError("roof client timeout");
        if(mc.getCurrentServer()!=null)mc.getCurrentServer().setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if(mc.player==null||mc.level==null||mc.gui.screen()!=null||mc.gui.overlay()!=null)return;
        if(!auth){mc.player.connection.sendCommand("register gv2-isolated-render gv2-isolated-render");mc.player.connection.sendCommand("login gv2-isolated-render");auth=true;return;}
        if(++age<50)return;
        Files.writeString(work.resolve("roof-access-ready"),"ready");
        var file=work.resolve("roof-access-state.json");if(!Files.exists(file))return;
        var state=JsonParser.parseString(Files.readString(file)).getAsJsonObject();String phase=state.get("phase").getAsString();
        mc.options.keyJump.setDown(phase.equals("climb") && mc.level.dimension().equals(Level.NETHER) && mc.player.getY()<128.8);
        if(!boosted && phase.equals("climb") && mc.level.dimension().equals(Level.NETHER)){boosted=true;mc.player.setDeltaMovement(0,6,0);}
        if(phase.equals("error"))throw new AssertionError(state.get("error").getAsString());
        if(phase.equals("done")){done=true;mc.options.keyJump.setDown(false);state.addProperty("error",(String)null);Files.writeString(work.resolve("client-result.json"),new GsonBuilder().setPrettyPrinting().create().toJson(state));mc.stop();}
    }catch(Throwable failure){done=true;mc.options.keyJump.setDown(false);try{Files.writeString(work.resolve("client-result.json"),new Gson().toJson(Map.of("error",failure.toString(),"ticks",ticks)));}catch(Exception e){e.printStackTrace();}mc.stop();}});}
}
