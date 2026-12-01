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
    private int ticks,settled,stage,phase,age;private boolean done,authenticated,useSent;private Path work;
    public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(this::tick);}
    private void tick(Minecraft mc){
        if(done)return;if(++ticks>3000){finish(mc,"TIMEOUT");return;}
        var server=mc.getCurrentServer();if(server!=null)server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if(mc.player==null||mc.level==null||mc.gui.screen()!=null||mc.gui.overlay()!=null){settled=0;return;}
        if(!authenticated){mc.player.connection.sendCommand("register gv2-isolated-render gv2-isolated-render");mc.player.connection.sendCommand("login gv2-isolated-render");authenticated=true;}if(++settled<400)return;work=mc.gameDirectory.toPath().getParent();age++;
        try{
            if(phase==0){Files.writeString(work.resolve("request-"+stage),"prepare");phase=1;age=0;}
            else if(phase==1&&Files.exists(work.resolve("ready-"+stage))&&age>40&&mc.player.getMainHandItem().is(Items.ENDER_PEARL)){
                var held=mc.player.getMainHandItem();
                boolean expectsRemainder=stage!=1;
                var remainder=held.get(net.minecraft.core.component.DataComponents.USE_REMAINDER);
                if((remainder!=null)!=expectsRemainder||(remainder!=null
                        &&remainder.convertInto().get(net.minecraft.core.component.DataComponents.USE_REMAINDER)!=null)){
                    results.add(Map.of("stage",stage,"client_remainder",remainder!=null,"expected",expectsRemainder,
                            "recursive_remainder",remainder!=null&&remainder.convertInto().get(
                                    net.minecraft.core.component.DataComponents.USE_REMAINDER)!=null));
                    finish(mc,"FAIL");return;
                }
                mc.player.setYRot(0);mc.player.setXRot(-80);
                useSent=false;System.out.println("PEARL_INPUT stage="+stage+" held="+mc.player.getMainHandItem()+" mode="+mc.gameMode.getPlayerMode());
                if(stage==7){mc.gameMode.useItem(mc.player,InteractionHand.MAIN_HAND);useSent=true;}
                else if(stage==3){mc.gameMode.useItem(mc.player,InteractionHand.MAIN_HAND);useSent=true;mc.gameMode.dropItem(mc.player,false);}
                else {
                    mc.gameMode.dropItem(mc.player,stage==6);
                    if(stage==5)mc.gameMode.dropItem(mc.player,false);
                    // A native client cannot send use from an empty predicted hand.
                    // Poll the held-use action as vanilla does until the server restores it.
                    if(stage==4&&!mc.player.getMainHandItem().isEmpty()){
                        mc.gameMode.useItem(mc.player,InteractionHand.MAIN_HAND);useSent=true;
                    }
                }
                phase=2;age=0;
            }else if(phase==2){if(!useSent&&(stage==0||stage==1||stage==6)&&!mc.player.getMainHandItem().isEmpty()){System.out.println("PEARL_USE age="+age+" held="+mc.player.getMainHandItem());mc.gameMode.useItem(mc.player,InteractionHand.MAIN_HAND);useSent=true;}if(age>=80){Files.writeString(work.resolve("done-"+stage),"capture");phase=3;}}
            else if(phase==3&&Files.exists(work.resolve("result-"+stage+".json"))){
                var result=JsonParser.parseString(Files.readString(work.resolve("result-"+stage+".json"))).getAsJsonObject();results.add(result);
                int expectedHeld=stage==1?1:0;
                int clientHeld=mc.player.getMainHandItem().isEmpty()?0:mc.player.getMainHandItem().getCount();
                result.addProperty("client_held_after_settle",clientHeld);
                if(clientHeld!=expectedHeld){finish(mc,"FAIL_CLIENT_INVENTORY");return;}
                if(!result.get("status").getAsString().equals("PASS")){finish(mc,"FAIL");return;}
                if(++stage==8){finish(mc,"PASS");return;}phase=0;age=0;
            }
        }catch(Throwable t){results.add(t.toString());finish(mc,"FAIL");}
    }
    private void finish(Minecraft mc,String status){done=true;mc.options.keyUse.setDown(false);try{
        Files.writeString(mc.gameDirectory.toPath().resolve("last-pearl-client.json"),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",status,"cases",results,"stage",stage,"phase",phase,"ticks",ticks)));
    }catch(Exception e){e.printStackTrace();}System.out.println("GV2_LAST_PEARL_CLIENT "+status);mc.stop();}
}
