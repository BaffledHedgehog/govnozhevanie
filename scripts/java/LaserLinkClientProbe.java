package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.Display;
import net.minecraft.world.level.Level;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Observes actual client item-display packets and captures the rendered GPU framebuffer. */
public final class LaserLinkClientProbe implements ClientModInitializer {
    private Path work;
    private int ticks,authAge,phase,stableTicks,exitCountdown;
    private boolean done,sawNether;
    private Set<UUID> previous=Set.of();
    private Set<UUID> firstIds=Set.of();
    private Set<Integer> previousEntityIds=Set.of();
    private Set<Integer> firstEntityIds=Set.of();
    private int firstCount,secondCount,nearSourceCount,midpointCount;
    private boolean nearDisplayInViewerSection,midpointDisplayInViewerSection;

    @Override public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(this::tick);}

    private void tick(Minecraft client){
        if(done){if(--exitCountdown<=0)client.stop();return;}
        if(++ticks>1800){finish(client,"timeout waiting for the real laser link displays");return;}
        if(client.player==null||client.level==null||client.gui.screen()!=null||client.gui.overlay()!=null)return;
        if(work==null)work=Path.of(System.getProperty("gv2.laserWork"));
        var server=client.getCurrentServer();
        if(server!=null)server.setResourcePackStatus(net.minecraft.client.multiplayer.ServerData.ServerPackStatus.ENABLED);
        if(phase==0){client.player.connection.sendCommand("register gv2-isolated-render gv2-isolated-render");phase=1;authAge=0;return;}
        if(phase==1&&++authAge>=25){client.player.connection.sendCommand("login gv2-isolated-render");phase=2;authAge=0;return;}
        if(phase==2&&++authAge>=25){
            if(Boolean.getBoolean("gv2.remotePalette")){
                try{Files.writeString(work.resolve("palette-client-auth-ready"),"ready");}catch(Exception e){finish(client,e.toString());}
            }else client.player.connection.sendChat("gv2_laser_link_ready");
            phase=3;authAge=0;return;
        }
        if(Boolean.getBoolean("gv2.remotePalette")){
            if(client.player.position().distanceToSqr(new net.minecraft.world.phys.Vec3(-493.5,100,1763.5))>16)return;
            if(++stableTicks<100)return;
            try{
                int states=0,chunks=0;
                for(int x=-32;x<=-30;x++)for(int z=109;z<=111;z++){
                    if(!client.level.hasChunk(x,z))return;
                    var chunk=client.level.getChunk(x,z);chunks++;
                    for(var section:chunk.getSections())for(int y=0;y<16;y++)for(int dz=0;dz<16;dz++)for(int dx=0;dx<16;dx++){
                        var block=section.getBlockState(dx,y,dz);
                        if(block==null||net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY.getId(block)<0)
                            throw new AssertionError("invalid state in remote base chunk");
                        states++;
                    }
                }
                Files.writeString(work.resolve("palette-client-result.json"),new GsonBuilder().setPrettyPrinting().create().toJson(
                        Map.of("status","PASS","chunks",chunks,"states",states,"vanillaRegistrySize",net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY.size(),"position",client.player.position().toString())));
                finish(client,null);
            }catch(Throwable failure){finish(client,failure.toString());}
            return;
        }
        client.player.setYRot(-90);client.player.setXRot(0);
        if(phase==3){
            if(!Files.exists(work.resolve("laser-fixture-ready")))return;
            if(client.player.position().distanceToSqr(new net.minecraft.world.phys.Vec3(0.5,181.5,8.5))>4)return;
            observe(client,true);return;
        }
        if(phase==6){
            if(!Files.exists(work.resolve("laser-midpoint-ready")))return;
            if(client.player.position().distanceToSqr(new net.minecraft.world.phys.Vec3(258.5,181.5,8.5))>4)return;
            observe(client,false);return;
        }
        if(phase==4){
            if(client.level.dimension().equals(Level.NETHER)&&!sawNether){
                sawNether=true;
                try{Files.writeString(work.resolve("laser-nether-seen"),"ok");}
                catch(Exception e){finish(client,e.toString());}
            }
            if(!sawNether||!Files.exists(work.resolve("laser-returned-overworld"))
                    ||!client.level.dimension().equals(Level.OVERWORLD))return;
            phase=5;stableTicks=0;previous=Set.of();
        }
        if(phase==5)observe(client,false);
    }

    private void observe(Minecraft client,boolean first){
        try{
            Set<UUID> ids=new LinkedHashSet<>();
            Set<Integer> entityIds=new LinkedHashSet<>();
            for(var entity:client.level.entitiesForRendering()){
                if(!(entity instanceof Display.ItemDisplay display))continue;
                var render=display.itemRenderState();
                if(render==null||render.itemStack()==null)continue;
                var model=render.itemStack().get(DataComponents.ITEM_MODEL);
                if(model!=null&&model.getNamespace().equals("govnoshevanie2")
                        &&model.getPath().equals("laser_link_red")){
                    ids.add(display.getUUID());entityIds.add(display.getId());
                }
            }
            if(ids.isEmpty()){stableTicks=0;previous=Set.of();previousEntityIds=Set.of();return;}
            if(!ids.equals(previous)||!entityIds.equals(previousEntityIds))stableTicks=0;else stableTicks++;
            previous=Set.copyOf(ids);previousEntityIds=Set.copyOf(entityIds);
            if(stableTicks<20)return;
            if(first){
                firstIds=Set.copyOf(ids);firstEntityIds=Set.copyOf(entityIds);firstCount=ids.size();
                nearSourceCount=ids.size();
                nearDisplayInViewerSection=hasDisplayInViewerSection(client);
                if(!nearDisplayInViewerSection)
                    throw new AssertionError("near-source beam display is outside the viewer's loaded entity section");
                Screenshot.grab(client.gameDirectory,"laser-link-near-source.png",
                        client.gameRenderer.mainRenderTarget(),1,result->{});
                Files.writeString(work.resolve("laser-first-captured"),"ok");phase=6;stableTicks=0;
            }else if(phase==6){
                midpointCount=ids.size();
                midpointDisplayInViewerSection=hasDisplayInViewerSection(client);
                if(!midpointDisplayInViewerSection)
                    throw new AssertionError("midpoint beam display is outside the viewer's loaded entity section");
                Screenshot.grab(client.gameDirectory,"laser-link-midpoint.png",
                        client.gameRenderer.mainRenderTarget(),1,result->{});
                Files.writeString(work.resolve("laser-midpoint-captured"),"ok");
                phase=4;stableTicks=0;
            }else{
                if(!java.util.Collections.disjoint(firstIds,ids))
                    throw new AssertionError("post-reset beam reused old display UUIDs: "+ids);
                if(!java.util.Collections.disjoint(firstEntityIds,entityIds))
                    throw new AssertionError("post-reset beam reused old entity IDs: "+entityIds);
                secondCount=ids.size();
                Screenshot.grab(client.gameDirectory,"laser-link-after-world-reset.png",
                        client.gameRenderer.mainRenderTarget(),1,result->{});
                Files.writeString(work.resolve("laser-second-captured"),"ok");
                finish(client,null);
            }
        }catch(Throwable failure){finish(client,failure.toString());}
    }

    private boolean hasDisplayInViewerSection(Minecraft client){
        var pos=client.player.blockPosition();
        int sectionX=Math.floorDiv(pos.getX(),16),sectionY=Math.floorDiv(pos.getY(),16),sectionZ=Math.floorDiv(pos.getZ(),16);
        for(var entity:client.level.entitiesForRendering()){
            if(!(entity instanceof Display.ItemDisplay display))continue;
            var render=display.itemRenderState();
            if(render==null||render.itemStack()==null)continue;
            var model=render.itemStack().get(DataComponents.ITEM_MODEL);
            if(model!=null&&model.getNamespace().equals("govnoshevanie2")
                    &&model.getPath().equals("laser_link_red")
                    &&Math.floorDiv(display.blockPosition().getX(),16)==sectionX
                    &&Math.floorDiv(display.blockPosition().getY(),16)==sectionY
                    &&Math.floorDiv(display.blockPosition().getZ(),16)==sectionZ)return true;
        }
        return false;
    }

    private void finish(Minecraft client,String error){
        if(done)return;done=true;
        try{
            var report=new LinkedHashMap<String,Object>();
            report.put("status",error==null?"PASS":"FAIL");report.put("error",error);
            report.put("sawNether",sawNether);report.put("firstDisplayCount",firstCount);
            report.put("secondDisplayCount",secondCount);
            report.put("nearSourceDisplayCount",nearSourceCount);
            report.put("nearSourceDisplayInViewerEntitySection",nearDisplayInViewerSection);
            report.put("midpointDisplayCount",midpointCount);
            report.put("midpointDisplayInViewerEntitySection",midpointDisplayInViewerSection);
            report.put("firstDisplayUuids",firstIds);report.put("secondDisplayUuids",previous);
            report.put("firstEntityIds",firstEntityIds);report.put("secondEntityIds",previousEntityIds);
            report.put("screenshots",new String[]{"laser-link-near-source.png","laser-link-midpoint.png",
                    "laser-link-after-world-reset.png"});
            report.put("screenshotDirectory",client.gameDirectory.toString());
            Files.writeString(work.resolve("client-result.json"),new GsonBuilder().setPrettyPrinting().create().toJson(report));
            if(error!=null)Files.writeString(work.resolve("laser-client-failed"),error);
        }catch(Exception ignored){}
        exitCountdown=40;
    }
}
