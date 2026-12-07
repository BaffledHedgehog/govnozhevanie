package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.*;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.Display;
import java.nio.file.*;
import java.util.*;

/** Observes real vanilla displays and captures framebuffer frames; never activates a window or OS input. */
public final class WeakPointClientProbe implements ClientModInitializer {
    int ticks, seen, flashTicks, readyTicks; boolean marked, flashed, captured, done, interpolated, soundListener, fullBright=true; final Map<String,Integer> sounds=new HashMap<>(); double firstZ=Double.NaN, drift; Path game;
    @Override public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(this::tick);}
    void tick(Minecraft client) {
        if(done)return; ticks++;
        if(!soundListener){client.getSoundManager().addListener((instance,weighted,volume)->{
            var id=instance.getIdentifier();if(id.getNamespace().equals("govnoshevanie2")&&id.getPath().startsWith("weak_point_"))sounds.merge(id.getPath(),1,Integer::sum);
        });soundListener=true;}
        var server=client.getCurrentServer();if(server!=null)server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if(game==null)game=client.gameDirectory.toPath();
        if(client.player!=null&&client.gui.overlay()==null&&client.getResourceManager().getResource(net.minecraft.resources.Identifier.fromNamespaceAndPath("govnoshevanie2","models/item/weak_point.json")).isPresent()&&++readyTicks==15)try{Files.writeString(game.getParent().resolve("weak-client-render-ready"),"ready");}catch(Exception e){throw new RuntimeException(e);}
        if(client.gui.overlay()!=null)return;
        if(client.level!=null&&client.player!=null){
            for(var entity:client.level.entitiesForRendering())if(entity instanceof Display.ItemDisplay display){
                var render=display.itemRenderState();if(render==null)continue;var id=render.itemStack().get(DataComponents.ITEM_MODEL);if(id==null)continue;
                if(id.toString().equals("govnoshevanie2:weak_point")&&display.getY()>279&&Math.abs(client.player.getY()-280)<.5&&display.distanceToSqr(client.player)<64){marked=true;seen++; var material=display.renderState(); fullBright&=material!=null&&material.brightnessOverride()==net.minecraft.util.Brightness.FULL_BRIGHT.pack()&&material.shadowRadius().get(1)==0&&material.shadowStrength().get(1)==0; if(Double.isNaN(firstZ))firstZ=display.getZ(); drift=Math.max(drift,Math.abs(display.getZ()-firstZ)); interpolated|=display.isInterpolating();if(!captured&&seen>12){captured=true;capture(client,"weak-point.png");}}
                if(id.toString().equals("govnoshevanie2:weak_point_flash")){flashTicks++;if(flashTicks==2){capture(client,"weak-point-flash.png");flashed=true;}}
            }
        }
        if(flashed&&ticks>150||ticks>1700){done=true;try{Files.writeString(game.resolve("weak-client-result.json"),new Gson().toJson(Map.of("passed",marked&&flashed&&interpolated&&drift>.2&&fullBright&&sounds.keySet().containsAll(List.of("weak_point_mark","weak_point_cast","weak_point_hit")),"full_brightness_no_shadow",fullBright,"sounds",sounds,"moving_mark_interpolated",interpolated,"mark_movement",drift,"mark_seen",marked,"flash_seen",flashed,"flash_observed_ticks",flashTicks)));}catch(Exception e){throw new RuntimeException(e);}client.stop();}
    }
    void capture(Minecraft client,String name){Screenshot.grab(client.gameDirectory,name,client.gameRenderer.mainRenderTarget(),1,ignored->{});}
}
