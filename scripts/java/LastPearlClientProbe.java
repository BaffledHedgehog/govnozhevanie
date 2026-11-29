package dev.govnoshevanie2;

import com.google.gson.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.*;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import java.nio.file.*;
import java.util.*;

/** Real native Q/use key processing; the use-first case also exercises the normal game-mode packet path. */
public final class LastPearlClientProbe implements ClientModInitializer {
    private final List<Object> results=new ArrayList<>();
    private int ticks,settled,stage,phase,age;private boolean done;private Path work;
    public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(this::tick);}
    private void tick(Minecraft mc){
        if(done)return;if(++ticks>1200){finish(mc,"TIMEOUT");return;}
        var server=mc.getCurrentServer();if(server!=null)server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if(mc.player==null||mc.level==null||mc.gui.screen()!=null||mc.gui.overlay()!=null){settled=0;return;}
        if(++settled<30)return;work=mc.gameDirectory.toPath().getParent();age++;
        try{
            if(phase==0){Files.writeString(work.resolve("request-"+stage),"prepare");phase=1;age=0;}
            else if(phase==1&&Files.exists(work.resolve("ready-"+stage))&&age>10&&mc.player.getMainHandItem().is(Items.ENDER_PEARL)){
                mc.player.setYRot(0);mc.player.setXRot(-80);
                if(stage==3){mc.gameMode.useItem(mc.player,InteractionHand.MAIN_HAND);mc.gameMode.dropItem(mc.player,false);}
                else if(stage==6){mc.gameMode.dropItem(mc.player,true);mc.options.keyUse.setDown(true);}
                else{
                    KeyMapping.click(mc.options.keyDrop.getDefaultKey());
                    if(stage==5)KeyMapping.click(mc.options.keyDrop.getDefaultKey());
                    if(stage==4)KeyMapping.click(mc.options.keyUse.getDefaultKey());
                    else if(stage!=2&&stage!=5)mc.options.keyUse.setDown(true);
                }
                phase=2;age=0;
            }else if(phase==2&&age>=14){mc.options.keyUse.setDown(false);Files.writeString(work.resolve("done-"+stage),"capture");phase=3;}
            else if(phase==3&&Files.exists(work.resolve("result-"+stage+".json"))){
                var result=JsonParser.parseString(Files.readString(work.resolve("result-"+stage+".json"))).getAsJsonObject();results.add(result);
                if(!result.get("status").getAsString().equals("PASS")){finish(mc,"FAIL");return;}
                if(++stage==7){finish(mc,"PASS");return;}phase=0;age=0;
            }
        }catch(Throwable t){results.add(t.toString());finish(mc,"FAIL");}
    }
    private void finish(Minecraft mc,String status){done=true;mc.options.keyUse.setDown(false);try{
        Files.writeString(mc.gameDirectory.toPath().resolve("last-pearl-client.json"),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",status,"cases",results,"stage",stage,"phase",phase,"ticks",ticks)));
    }catch(Exception e){e.printStackTrace();}System.out.println("GV2_LAST_PEARL_CLIENT "+status);mc.stop();}
}
