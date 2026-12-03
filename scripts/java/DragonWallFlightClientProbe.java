package dev.govnoshevanie2;

import com.google.gson.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.*;
import java.nio.file.*;

/** Minecraft-local key bindings only; never injects operating-system input. */
public final class DragonWallFlightClientProbe implements ClientModInitializer {
    final Path work=Path.of(System.getProperty("gv2.beamWork"));int stage=-1,phase,ticks,age;boolean done,blocked;
    @Override public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(client->{if(done)return;try{
        if(++age>1400)throw new AssertionError("wall flight client timeout");
        if(client.player==null || client.level==null || client.gui.overlay()!=null || client.gui.screen()!=null)return;
        var path=work.resolve("wall-flight-stage.json");if(!Files.exists(path))return;
        int next=JsonParser.parseString(Files.readString(path)).getAsJsonObject().get("stage").getAsInt();
        if(next!=stage){stage=next;phase=ticks=0;blocked=false;keys(client,false,false,false);}
        if(stage==2){done=true;keys(client,false,false,false);Files.writeString(work.resolve("wall-flight-client.json"),"{\"status\":\"PASS\",\"native_keys_and_wall_collision\":true}");client.stop();return;}
        ticks++;
        if(phase==0){keys(client,true,true,false);if(ticks>=25 && client.player.onGround()){phase=1;ticks=0;}}
        else if(phase==1){keys(client,true,true,true);if(ticks>=4 && !client.player.onGround()){phase=2;ticks=0;}}
        else if(phase==2){keys(client,true,true,false);if(ticks>=2){phase=3;ticks=0;}}
        else if(phase==3){
            keys(client,true,true,true);blocked|=client.player.horizontalCollision && !client.player.isSprinting();
            if(ticks>=15){if(!blocked)throw new AssertionError("client never observed collision-cancelled sprint");Screenshot.grab(client.gameDirectory,"dragon-wall-"+stage+".png",client.gameRenderer.mainRenderTarget(),1,result->{});phase=4;ticks=0;}
        }else if(phase==4){keys(client,true,false,true);if(ticks>=8){Files.writeString(work.resolve("wall-round-done-"+stage),"done");phase=5;}}
        else keys(client,false,false,false);
    }catch(Throwable failure){failure.printStackTrace();done=true;keys(client,false,false,false);try{Files.writeString(work.resolve("wall-flight-client-error"),failure.toString());}catch(Exception ignored){}client.stop();}});}
    static void keys(Minecraft client,boolean forward,boolean sprint,boolean jump){client.options.keyUp.setDown(forward);client.options.keySprint.setDown(sprint);client.options.keyJump.setDown(jump);}
}
