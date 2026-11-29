package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.*;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Display;
import java.nio.file.*;
import java.util.*;

/** Captures real bloom, occlusion and ordinary-color controls without a production client mod. */
public final class BeamBloomClientProbe implements ClientModInitializer {
    private final Map<String,Object> checks=new LinkedHashMap<>();
    private int ticks,phase,age,settled;private boolean done;private Path work;
    private int burstSeen=-1;
    private boolean authenticated;
    private final Map<Integer,List<List<Integer>>> waveSamples=new TreeMap<>();
    private final Set<Integer> castColors=new TreeSet<>();private int castCount,castPeakAt=-1;private boolean castShot;
    private static final Identifier NATIVE=Identifier.withDefaultNamespace("end_of_frame"),OFF=Identifier.fromNamespaceAndPath("gv2_beam_probe","off");
    public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(this::tick);}
    private void tick(Minecraft mc){if(done)return;if(++ticks>1800){finish(mc,"TIMEOUT");return;}
        var server=mc.getCurrentServer();if(server!=null)server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if(mc.player==null||mc.level==null||mc.gui.screen()!=null||mc.gui.overlay()!=null){settled=0;return;}
        if(!authenticated){
            mc.player.connection.sendCommand("register gv2-isolated-render gv2-isolated-render");
            mc.player.connection.sendCommand("login gv2-isolated-render");
            authenticated=true;
        }
        if(++settled<30)return;work=mc.gameDirectory.toPath().getParent();mc.player.setYRot(0);mc.player.setXRot(phase>=17?0:-10);age++;
        try{
            if(phase==0&&Files.exists(work.resolve("beam-ready"))){GameRenderer.END_OF_FRAME_POST_EFFECT=OFF;next();}
            else if(phase==1&&age>20){shot(mc,"beam-idle-off.png");GameRenderer.END_OF_FRAME_POST_EFFECT=NATIVE;next();}
            else if(phase==2&&age>20){shot(mc,"beam-idle-on.png");Files.writeString(work.resolve("beam-activate"),"activate");next();}
            else if(phase==3&&Files.exists(work.resolve("beam-active"))&&age>20){GameRenderer.END_OF_FRAME_POST_EFFECT=OFF;next();}
            else if(phase==4&&age>20){
                int red=0,cyan=0;boolean glowing=false;
                for(var entity:mc.level.entitiesForRendering())if(entity instanceof Display.ItemDisplay d&&d.itemRenderState()!=null){
                    var model=d.itemRenderState().itemStack().get(DataComponents.ITEM_MODEL);if(model==null)continue;
                    if(model.getPath().equals("laser_link_red")){red++;glowing|=d.isCurrentlyGlowing();}
                    if(model.getPath().equals("miner_laser")){cyan++;glowing|=d.isCurrentlyGlowing();}
                }
                checks.put("red_exchange_displays",red);checks.put("cyan_miner_displays",cyan);checks.put("no_glowing_flag",!glowing);
                if(red==0||cyan==0)throw new AssertionError("missing native beam display");
                shot(mc,"beam-no-bloom.png");GameRenderer.END_OF_FRAME_POST_EFFECT=NATIVE;next();
            }
            else if(phase==5&&age>20){shot(mc,"beam-bloom.png");Files.writeString(work.resolve("beam-cover"),"cover");next();}
            else if(phase==6&&Files.exists(work.resolve("beam-covered"))&&age>20){shot(mc,"beam-hidden.png");Files.writeString(work.resolve("beam-clear"),"clear");next();}
            else if(phase==7&&Files.exists(work.resolve("beam-cleared"))&&age>20){shot(mc,"beam-after.png");Files.writeString(work.resolve("wave-prepare"),"ready");next();}
            else if(phase==8&&Files.exists(work.resolve("wave-ready"))&&age>30){
                mc.player.setYRot(0);mc.player.setXRot(0);mc.player.getInventory().setSelectedSlot(0);
                mc.gameMode.useItem(mc.player,net.minecraft.world.InteractionHand.MAIN_HAND);next();
            }
            else if(phase==9){
                mc.player.setYRot(0);mc.player.setXRot(0);
                for(var entity:mc.level.entitiesForRendering())if(entity instanceof Display.ItemDisplay d&&d.itemRenderState()!=null&&d.renderState()!=null){
                    var model=d.itemRenderState().itemStack().get(DataComponents.ITEM_MODEL);
                    if(model!=null&&model.getPath().equals("resonator_marker")){
                        int z=(int)Math.floor(d.getZ());
                        waveSamples.computeIfAbsent(z,k->new ArrayList<>()).add(List.of(age,d.getTeamColor()&255));
                    }
                }
                if(age==35)shot(mc,"resonator-visible.png");
                if(age==90)shot(mc,"resonator-fading.png");
                if(age==125){checks.put("wave_samples",waveSamples);checks.put("resonator_damage",mc.player.getMainHandItem().getDamageValue());shot(mc,"resonator-after.png");Files.writeString(work.resolve("circle-prepare"),"ready");next();}
            }
            else if(phase==10){mc.player.setYRot(0);mc.player.setXRot(15);if(Files.exists(work.resolve("circle-ready")))next();}
            else if(phase==11){
                mc.player.setYRot(0);mc.player.setXRot(15);
                if(Files.exists(work.resolve("circle-burst"))&&burstSeen<0)burstSeen=age;
                if(burstSeen>=0&&age>=burstSeen+2){checks.put("native_particles_after_burst",mc.particleEngine.countParticles());shot(mc,"crimson-particle-fountain.png");Files.writeString(work.resolve("cast-prepare"),"ready");next();}
            }
            else if(phase==12){
                mc.player.setYRot(0);mc.player.setXRot(-10);mc.player.setOldRot();
                for(var entity:mc.level.entitiesForRendering())if(entity instanceof Display.ItemDisplay d&&d.itemRenderState()!=null){
                    var stack=d.itemRenderState().itemStack();var model=stack.get(DataComponents.ITEM_MODEL);
                    if(model!=null&&model.getPath().equals("crimson_cast_star")){
                        castCount++;var custom=stack.get(DataComponents.CUSTOM_MODEL_DATA);
                        if(custom!=null&&!custom.colors().isEmpty()){int green=custom.colors().getFirst()>>8&255;castColors.add(green);
                            if(castPeakAt<0&&green>=200&&age>=8){castPeakAt=age;checks.put("cast_star_position",d.position().toString());checks.put("cast_view_pitch",mc.player.getXRot());checks.put("cast_transform",d.renderState().transformation().get(1).getMatrix().toString());}}
                    }
                }
                if(!castShot&&castPeakAt>=0&&age>=castPeakAt+2){shot(mc,"crimson-casting-star.png");castShot=true;}
                if(age>30&&Files.exists(work.resolve("cast-finished"))){checks.put("cast_star_frames",castCount);checks.put("cast_star_pulse_values",castColors);Files.writeString(work.resolve("ocean-prepare"),"ready");next();}
            }
            else if(phase==13&&Files.exists(work.resolve("ocean-ready"))&&age>30){
                mc.player.setYRot(0);mc.player.setXRot(0);mc.player.setOldRot();
                checks.put("ocean_player_in_water",mc.player.isInWater());
                checks.put("ocean_warm_biome",mc.level.getBiome(mc.player.blockPosition()).is(net.minecraft.world.level.biome.Biomes.WARM_OCEAN));
                GameRenderer.END_OF_FRAME_POST_EFFECT=OFF;next();
            }
            else if(phase==14&&age>20){shot(mc,"ocean-off.png");GameRenderer.END_OF_FRAME_POST_EFFECT=NATIVE;next();}
            else if(phase==15&&age>20){shot(mc,"ocean-on.png");GameRenderer.END_OF_FRAME_POST_EFFECT=Identifier.fromNamespaceAndPath("gv2_beam_probe","mask");next();}
            else if(phase==16&&age>15){shot(mc,"ocean-mask.png");Files.writeString(work.resolve("horizon-noon-prepare"),"ready");next();}
            else if(phase==17&&Files.exists(work.resolve("horizon-noon-ready"))&&age>20){
                checks.put("horizon_noon_position",mc.player.position().toString());checks.put("horizon_noon_day_time",mc.level.getOverworldClockTime());
                GameRenderer.END_OF_FRAME_POST_EFFECT=OFF;next();
            }
            else if(phase==18&&age>20){shot(mc,"horizon-noon-off.png");GameRenderer.END_OF_FRAME_POST_EFFECT=NATIVE;next();}
            else if(phase==19&&age>20){shot(mc,"horizon-noon-on.png");GameRenderer.END_OF_FRAME_POST_EFFECT=Identifier.fromNamespaceAndPath("gv2_beam_probe","mask");next();}
            else if(phase==20&&age>15){shot(mc,"horizon-noon-mask.png");Files.writeString(work.resolve("horizon-sunset-prepare"),"ready");next();}
            else if(phase==21&&Files.exists(work.resolve("horizon-sunset-ready"))&&age>20){
                checks.put("horizon_sunset_position",mc.player.position().toString());checks.put("horizon_sunset_day_time",mc.level.getOverworldClockTime());
                GameRenderer.END_OF_FRAME_POST_EFFECT=OFF;next();
            }
            else if(phase==22&&age>20){shot(mc,"horizon-sunset-off.png");GameRenderer.END_OF_FRAME_POST_EFFECT=NATIVE;next();}
            else if(phase==23&&age>20){shot(mc,"horizon-sunset-on.png");GameRenderer.END_OF_FRAME_POST_EFFECT=Identifier.fromNamespaceAndPath("gv2_beam_probe","mask");next();}
            else if(phase==24&&age>15){shot(mc,"horizon-sunset-mask.png");finish(mc,"CAPTURED");}
        }catch(Throwable e){checks.put("error",e.toString());finish(mc,"FAIL");}
    }
    private void next(){phase++;age=0;}
    private void shot(Minecraft mc,String name){Screenshot.grab(mc.gameDirectory,name,mc.gameRenderer.mainRenderTarget(),1,c->{});}
    private void finish(Minecraft mc,String status){done=true;GameRenderer.END_OF_FRAME_POST_EFFECT=NATIVE;checks.put("status",status);checks.put("phase",phase);checks.put("ticks",ticks);
        try{Files.writeString(mc.gameDirectory.toPath().resolve("beam-bloom-client.json"),new GsonBuilder().setPrettyPrinting().create().toJson(checks));}catch(Exception e){e.printStackTrace();}mc.stop();}
}
