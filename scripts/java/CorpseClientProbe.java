package dev.govnoshevanie2;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;

import java.nio.file.Files;
import java.util.*;

/** Native renderer and interaction packet test; the isolated client closes itself. */
public final class CorpseClientProbe implements ClientModInitializer {
    private int ticks,joined=-1;private Mannequin corpse;private boolean seen,interacted,shot;
    @Override public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(client->{
        if(client.player==null || client.level==null){if(++ticks>1800)finish(client,false,"join timeout",0);return;}
        if(joined<0)joined=ticks;int age=++ticks-joined;
        client.player.setYRot(180);client.player.setXRot(18);
        if(corpse==null)for(var e:client.level.entitiesForRendering())if(e instanceof Mannequin m && e.distanceToSqr(client.player)<100){corpse=m;seen=true;break;}
        if(age>=200 && !shot && seen){shot=true;Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(),image->{try{image.writeToFile(client.gameDirectory.toPath().resolve("corpse-render.png"));}catch(Exception e){e.printStackTrace();}finally{image.close();}});}
        if(age>=220 && seen && !interacted){interacted=true;client.gameMode.interact(client.player,corpse,new net.minecraft.world.phys.EntityHitResult(corpse),InteractionHand.MAIN_HAND);client.gameMode.interact(client.player,corpse,new net.minecraft.world.phys.EntityHitResult(corpse),InteractionHand.OFF_HAND);}
        if(age>=260){int count=0;for(var e:client.level.entitiesForRendering())if(e instanceof ItemEntity item && item.getItem().is(Items.DIAMOND))count+=item.getItem().getCount();
            for(int slot=0;slot<client.player.getInventory().getContainerSize();slot++){var s=client.player.getInventory().getItem(slot);if(s.is(Items.DIAMOND))count+=s.getCount();}
            finish(client,seen&&interacted&&corpse.isRemoved()&&count==8,"completed",count);
        }
    });}
    private void finish(Minecraft client,boolean ok,String reason,int count){
        try{Files.writeString(client.gameDirectory.toPath().resolve("corpse-client.json"),new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",ok?"PASS":"FAIL","reason",reason,"mannequin_seen",seen,"two_interactions_sent",interacted,"diamond_total",count,"screenshot",shot)));}catch(Exception e){e.printStackTrace();}client.stop();
    }
}
