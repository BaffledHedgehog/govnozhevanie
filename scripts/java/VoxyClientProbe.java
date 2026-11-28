package dev.govnoshevanie2;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import java.nio.file.Files;

/** Keeps one isolated Voxy/LSS client connected long enough for transfer counters to settle. */
public final class VoxyClientProbe implements ClientModInitializer {
    private int ticks,joined;
    @Override public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(c->{
        ticks++;
        if(c.player!=null&&c.level!=null){
            if(++joined==800){
                net.minecraft.client.Screenshot.grab(c.gameDirectory,"voxy-lss.png",c.gameRenderer.mainRenderTarget(),1,result->{});
                try{Files.writeString(c.gameDirectory.toPath().resolve("voxy-lss-client.json"),"{\"connected_ticks\":"+joined+",\"player\":\""+c.player.getGameProfile().name()+"\"}");}catch(Exception e){e.printStackTrace();}
                c.stop();
            }
        } else if(ticks>2400)c.stop();
    });}
}
