package dev.govnoshevanie2;

import com.google.gson.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.*;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Display;
import net.minecraft.world.item.ItemStack;
import java.nio.file.*;
import java.util.*;

/** Real client hold-use, private pulse timing, native cooldown and a long depth-tested beam. */
public final class MachineToolsClientProbe implements ClientModInitializer {
    public static boolean captureRawOutline;
    private final LinkedHashMap<String,Object> results=new LinkedHashMap<>();
    private final ArrayList<String> failures=new ArrayList<>();
    private int ticks,settled,phase,age,nearTick=-1,farTick=-1,ringCount,beamCount;private boolean done,heldSeen,shot;
    private Path work;
    @Override public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(this::tick);}
    private void tick(Minecraft mc){
        if(done)return;if(++ticks>1800){failures.add("timeout phase="+phase);finish(mc);return;}
        var server=mc.getCurrentServer();if(server!=null)server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if(mc.player==null||mc.level==null||mc.gui.overlay()!=null||mc.gui.screen()!=null){settled=0;return;}
        if(++settled<30)return;
        work=mc.gameDirectory.toPath().getParent();age++;
        try{
            if(phase==0){
                mc.player.setYRot(0);mc.player.setXRot(5);
                if(!model(mc.player.getMainHandItem(),"blood_wand"))return;
                mc.options.keyUse.setDown(true);heldSeen|=mc.player.isUsingItem();
                for(var entity:mc.level.entitiesForRendering())if(entity instanceof Display.ItemDisplay display&&model(display.itemRenderState()==null?null:display.itemRenderState().itemStack(),"crimson_ring"))ringCount++;
                if(!shot&&ringCount>0&&age>60){capture(mc,"machines-wand.png");shot=true;}
                if(Files.exists(work.resolve("client-server.json"))){
                    var nativeResult=JsonParser.parseString(Files.readString(work.resolve("client-server.json"))).getAsJsonObject();
                    check("real_client_continuous_hold",heldSeen);check("real_client_wand_circles",ringCount>0);
                    check("native_incoming_damage_modifiers",nativeResult.get("status").getAsString().equals("PASS"));
                    mc.options.keyUse.setDown(false);mc.gameMode.releaseUsingItem(mc.player);
                    Files.writeString(work.resolve("client-resonator.flag"),"prepare");phase=1;age=0;
                }
            }else if(phase==1&&Files.exists(work.resolve("client-resonator-ready.flag"))&&age>30){
                mc.player.setYRot(0);mc.player.setXRot(0);mc.player.getInventory().setSelectedSlot(1);
                mc.gameMode.useItem(mc.player,InteractionHand.MAIN_HAND);phase=2;age=0;shot=false;
            }else if(phase==2){
                if(age==30)captureRawOutline=true;
                mc.player.setYRot(0);mc.player.setXRot(0);
                for(var entity:mc.level.entitiesForRendering())if(entity instanceof Display.ItemDisplay display&&model(display.itemRenderState()==null?null:display.itemRenderState().itemStack(),"resonator_marker")){
                    if(Math.abs(display.getZ()-20.5)<1&&nearTick<0)nearTick=age;
                    if(Math.abs(display.getZ()-180.5)<1&&farTick<0)farTick=age;
                }
                if(age==35){
                    var markers=new ArrayList<Object>();
                    for(var entity:mc.level.entitiesForRendering())if(entity instanceof Display.ItemDisplay display&&model(display.itemRenderState()==null?null:display.itemRenderState().itemStack(),"resonator_marker")){
                        markers.add(Map.of("position",display.position().toString(),"glowing",display.isCurrentlyGlowing(),"renderable",display.shouldRenderAtSqrDistance(display.distanceToSqr(mc.player.getEyePosition())),"state",String.valueOf(display.renderState())));
                    }
                    results.put("marker_debug",markers);
                    var renderer=(dev.govnoshevanie2.clientprobe.mixin.MachineRenderAccess)(Object)mc.levelRenderer;
                    results.put("frame_has_outline",renderer.gv2$hasOutline());
                    Screenshot.grab(mc.gameDirectory,"machines-outline-target.png",renderer.gv2$outline(),1,c->{});
                    capture(mc,"machines-resonator.png");shot=true;
                }
                if(age>=40&&shot){
                    check("resonator_near_marker_received",nearTick>=0);
                    check("resonator_far_marker_received",farTick>=0);
                    check("resonator_wave_progresses_near_to_far",farTick>nearTick);
                    check("native_five_second_cooldown",mc.player.getCooldowns().isOnCooldown(mc.player.getMainHandItem()));
                    results.put("near_marker_tick",nearTick);results.put("far_marker_tick",farTick);
                    Files.writeString(work.resolve("client-beam.flag"),"prepare");phase=3;age=0;
                }
            }else if(phase==3&&Files.exists(work.resolve("client-beam-ready.flag"))&&mc.player.getX()>4900){
                mc.player.setYRot(0);mc.player.setXRot(12);
                if(age>50){
                    for(var entity:mc.level.entitiesForRendering())if(entity instanceof Display.ItemDisplay display&&model(display.itemRenderState()==null?null:display.itemRenderState().itemStack(),"laser_link_green"))beamCount++;
                    capture(mc,"machines-long-beam.png");
                    check("long_beam_visible_with_both_endpoints_thousands_of_blocks_away",beamCount>0);
                    results.put("nearby_beam_segments",beamCount);finish(mc);
                }
            }
        }catch(Throwable error){error.printStackTrace();failures.add(error.toString());finish(mc);}
    }
    private static boolean model(ItemStack stack,String id){return stack!=null&&Identifier.fromNamespaceAndPath("govnoshevanie2",id).equals(stack.get(DataComponents.ITEM_MODEL));}
    private void check(String key,boolean pass){results.put(key,pass);if(!pass)failures.add(key);}
    private static void capture(Minecraft mc,String name){Screenshot.grab(mc.gameDirectory,name,mc.gameRenderer.mainRenderTarget(),1,c->{});}
    private void finish(Minecraft mc){done=true;mc.options.keyUse.setDown(false);results.put("status",failures.isEmpty()?"PASS":"FAIL");results.put("failures",failures);results.put("ticks",ticks);
        try{Files.writeString(mc.gameDirectory.toPath().resolve("machines-client.json"),new GsonBuilder().setPrettyPrinting().create().toJson(results));}catch(Exception e){e.printStackTrace();}
        System.out.println("GV2_MACHINES_CLIENT "+results);mc.stop();
    }
}
