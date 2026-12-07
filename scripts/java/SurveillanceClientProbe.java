package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.*;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.screens.dialog.DialogScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.*;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

/** Uses actual dialog widgets, native camera/render state and protocol; never OS input. */
public final class SurveillanceClientProbe implements ClientModInitializer {
    private final Path work=Path.of(System.getProperty("gv2.surveillanceWork"));
    private final Map<String,Object> checks=new LinkedHashMap<>();
    private int phase,age,stable;private boolean finished;private float look;
    private record InlineTarget(AbstractWidget widget,double x,double y,String tooltip,ClickEvent.Custom action){}
    @Override public void onInitializeClient() {ClientTickEvents.END_CLIENT_TICK.register(this::tick);}
    private void tick(Minecraft c) {
        if(finished)return;
        try {
            if(Files.exists(work.resolve("surveillance-server-result.json"))){
                var serverResult=JsonParser.parseString(Files.readString(work.resolve("surveillance-server-result.json"))).getAsJsonObject();
                if(serverResult.get("status").getAsString().equals("FAIL"))throw new AssertionError(serverResult.get("error").getAsString());
            }
            if(++age>2400)throw new AssertionError("surveillance client timeout phase="+phase);
            if(c.player==null||c.level==null||c.gameMode==null||c.gui.overlay()!=null)return;
            if(phase==0) {
                if(!Files.exists(work.resolve("near-ready.json"))||c.gui.screen()!=null)return;
                var model=c.player.getMainHandItem().get(DataComponents.ITEM_MODEL);
                if(model==null||!model.getPath().equals("surveillance_camera"))return;
                if(++stable<30)return;c.options.setCameraType(CameraType.FIRST_PERSON);c.gameMode.useItem(c.player,InteractionHand.MAIN_HAND);next();
            } else if(phase==1 || phase==6) {
                if(!(c.gui.screen() instanceof DialogScreen<?>))return;
                var export=inline(c,"export");require(export!=null,"native_dialog_offers_access_card_icon");
                require(export.tooltip().equals("text.govnoshevanie2.camera.export.tooltip"),"export_icon_has_localized_tooltip");
                var watch=inline(c,"watch");require(watch!=null,"native_dialog_offers_watch_icon");
                require(watch.tooltip().equals("text.govnoshevanie2.camera.watch.tooltip"),"watch_icon_has_localized_tooltip");
                if(++stable==1){capture(c,phase==1?"surveillance-dialog-near.png":"surveillance-dialog-unloaded.png");return;}
                if(stable<3)return;
                require(clickInline(c,watch),"native_dialog_watch_icon_clicks");next();
            } else if(phase==2 || phase==7) {
                if(!c.player.isPassenger()||c.gui.screen()!=null)return;
                if(++stable<25)return;
                require(c.getCameraEntity()==c.player,"native_self_camera_retains_freelook");
                var scene=JsonParser.parseString(Files.readString(work.resolve(phase==2?"near-ready.json":"far-ready.json"))).getAsJsonObject();
                var target=new Vec3(scene.get("x").getAsDouble(),scene.get("y").getAsDouble(),scene.get("z").getAsDouble());
                require(c.player.position().distanceToSqr(target)<9,phase==2?"near_camera_at_target":"unloaded_target_loaded_and_camera_at_target");
                boolean targetVisible=false;
                for(var entity:c.level.entitiesForRendering())
                    if(entity.getUUID().toString().equals(scene.get("uuid").getAsString()))targetVisible=true;
                require(!targetVisible,"tracked_body_does_not_obstruct_first_person_view");
                if(phase==2) {
                    boolean mirror=false;
                    for(var entity:c.level.entitiesForRendering())if(entity instanceof Mannequin&&entity.position().distanceToSqr(new Vec3(8.5,250,8.5))<1)mirror=true;
                    require(mirror,"own_real_body_has_private_native_mirror");
                }
                look=phase==2?90:c.player.getYRot()+90;c.player.setYRot(look);c.player.setXRot(10);next();
            } else if(phase==3 || phase==8) {
                if(++stable<15)return;
                require(Math.abs(net.minecraft.util.Mth.wrapDegrees(c.player.getYRot()-look))<1,"free_look_retains_mouse_rotation");
                capture(c,phase==3?"surveillance-own-body.png":"surveillance-unloaded-target.png");
                c.player.connection.send(new ServerboundPlayerInputPacket(new Input(false,false,false,false,false,true,false)));next();
            } else if(phase==4 || phase==9) {
                if(c.player.isPassenger()||c.gui.screen()!=null)return;
                if(c.player.position().distanceToSqr(new Vec3(8.5,250,8.5))>.01)return;
                require(c.getCameraEntity()==c.player,phase==4?"near_shift_restores_body_camera":"far_shift_restores_body_camera");
                Files.writeString(work.resolve(phase==4?"near-returned.flag":"far-returned.flag"),"native shift acknowledged");
                next();
            } else if(phase==5) {
                if(!Files.exists(work.resolve("far-ready.json")))return;
                if(++stable<10)return;c.gameMode.useItem(c.player,InteractionHand.MAIN_HAND);next();
            } else if(phase==10 || phase==15) {
                if(!Files.exists(work.resolve(phase==10?"nether-ready.json":"end-ready.json")))return;
                if(++stable<15)return;c.gameMode.useItem(c.player,InteractionHand.MAIN_HAND);next();
            } else if(phase==11 || phase==16) {
                if(!(c.gui.screen() instanceof DialogScreen<?>))return;
                var watch=inline(c,"watch");if(watch!=null&&clickInline(c,watch))next();
            } else if(phase==12 || phase==17) {
                if(!c.player.isPassenger()||c.gui.screen()!=null)return;
                if(++stable<30)return;
                var scene=JsonParser.parseString(Files.readString(work.resolve(phase==12?"nether-ready.json":"end-ready.json"))).getAsJsonObject();
                require(c.level.dimension().identifier().toString().equals(scene.get("dimension").getAsString()),phase==12?"native_client_loads_nether_scene":"native_client_loads_end_scene");
                require(c.player.position().distanceToSqr(new Vec3(8.5,160,8.5))<9,"foreign_camera_at_target");
                require(c.getCameraEntity()==c.player,"foreign_scene_retains_native_freelook");
                look=c.player.getYRot()+90;c.player.setYRot(look);c.player.setXRot(10);next();
            } else if(phase==13 || phase==18) {
                if(++stable<15)return;
                require(Math.abs(net.minecraft.util.Mth.wrapDegrees(c.player.getYRot()-look))<1,"foreign_freelook_retains_rotation");
                capture(c,phase==13?"surveillance-nether.png":"surveillance-end.png");
                if(phase==13)c.player.connection.send(new ServerboundPlayerInputPacket(new Input(false,false,false,false,false,true,false)));
                else Files.writeString(work.resolve("end-watched.flag"),"remote scene verified, kill target");
                next();
            } else if(phase==14 || phase==19) {
                if(c.player.isPassenger()||!c.level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD))return;
                if(c.player.position().distanceToSqr(new Vec3(8.5,250,8.5))>.01)return;
                require(c.getCameraEntity()==c.player,phase==14?"foreign_shift_returns_origin_scene":"foreign_target_death_returns_origin_scene");
                if(phase==14)Files.writeString(work.resolve("nether-returned.flag"),"native shift acknowledged");
                next();
            } else if(phase==20) {
                if(!Files.exists(work.resolve("server-done.flag")))return;
                Files.writeString(work.resolve("client-verified.flag"),"render and protocol assertions passed");next();
            } else if(phase==21 && Files.exists(work.resolve("surveillance-server-result.json"))) {
                var result=JsonParser.parseString(Files.readString(work.resolve("surveillance-server-result.json"))).getAsJsonObject();
                require(result.get("status").getAsString().equals("PASS"),"server_confirms_real_body_unload_reload_and_lease_release");finish(c,null);
            }
        } catch(Throwable failure) {failure.printStackTrace();finish(c,failure.toString());}
    }
    private void next(){phase++;stable=0;}
    private static List<AbstractWidget> widgets(ContainerEventHandler root) {var result=new ArrayList<AbstractWidget>();for(var child:root.children()){if(child instanceof AbstractWidget widget)result.add(widget);if(child instanceof ContainerEventHandler nested)result.addAll(widgets(nested));}return result;}
    private InlineTarget inline(Minecraft c,String action){
        for(var widget:widgets(c.gui.screen())){
            var message=widget.getMessage();int[] offset={0};InlineTarget[] found={null};
            message.visit((style,text)->{
                var part=Component.literal(text).withStyle(style);int width=c.font.width(part);
                if(style.getClickEvent() instanceof ClickEvent.Custom click && click.payload().orElse(null) instanceof net.minecraft.nbt.CompoundTag tag
                        && tag.getStringOr("action","").equals(action)){
                    String tooltip=style.getHoverEvent() instanceof HoverEvent.ShowText show && show.value().getContents() instanceof TranslatableContents translatable?translatable.getKey():"";
                    found[0]=new InlineTarget(widget,widget.getX()+offset[0]+width/2.0,widget.getY()+widget.getHeight()/2.0,tooltip,click);
                }
                offset[0]+=width;return Optional.empty();
            },Style.EMPTY);
            if(found[0]!=null)return found[0];
        }
        return null;
    }
    private boolean clickInline(Minecraft c,InlineTarget target){
        if(!(target.widget() instanceof net.minecraft.client.gui.components.AbstractStringWidget text))return false;
        // Use the client's own shaped text hit-testing, including centering, padding and wrapping.
        for(int y=target.widget().getY();y<target.widget().getBottom();y++)
            for(int x=target.widget().getX();x<target.widget().getRight();x++){
                var finder=new net.minecraft.client.gui.ActiveTextCollector.ClickableStyleFinder(c.font,x,y);
                text.visitLines(finder);var style=finder.result();
                if(style!=null&&target.action().equals(style.getClickEvent())){
                    return c.gui.screen().mouseClicked(new net.minecraft.client.input.MouseButtonEvent(x,y,
                            new net.minecraft.client.input.MouseButtonInfo(1,0)),false);
                }
            }
        return false;
    }
    private void require(boolean valid,String label) {if(!valid)throw new AssertionError(label);checks.put(label,true);}
    private void capture(Minecraft client,String name){Screenshot.grab(client.gameDirectory,name,client.gameRenderer.mainRenderTarget(),1,ignored->{});}
    private void finish(Minecraft client,String error){
        if(finished)return;finished=true;checks.put("status",error==null?"PASS":"FAIL");checks.put("phase",phase);checks.put("error",error==null?"":error);
        try{Files.writeString(client.gameDirectory.toPath().resolve("surveillance-client-result.json"),new GsonBuilder().setPrettyPrinting().create().toJson(checks));}catch(Exception failure){failure.printStackTrace();}client.stop();
    }
}
