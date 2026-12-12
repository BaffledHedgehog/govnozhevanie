package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemDisplayContext;
import java.nio.file.*;
import java.util.*;

public final class RailwayItemClient implements ClientModInitializer {
    private final Path work=Path.of(System.getProperty("gv2.bloomWork"));
    private final List<String> checks=new ArrayList<>();
    private int age,authAge,stage,ticks;
    private boolean auth,ready,done;
    private volatile boolean captured;
    private final String model=Boolean.getBoolean("gv2.squirtularityItem")?"squirtularity":"railway_charger";
    public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(this::tick);}
    private void tick(Minecraft mc){try{
        if(done){if(Files.exists(work.resolve("render-cleaned")))mc.stop();return;}
        if(++age>1800)throw new AssertionError("item render timeout");
        if(mc.getCurrentServer()!=null)mc.getCurrentServer().setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if(mc.player==null||mc.level==null||mc.gui.overlay()!=null)return;
        if(!auth){if(mc.gui.screen()!=null)return;mc.player.connection.sendCommand("register gv2-isolated-render gv2-isolated-render");mc.player.connection.sendCommand("login gv2-isolated-render");auth=true;return;}
        if(++authAge<50)return;
        if(!ready){Files.writeString(work.resolve("railway-item-ready"),"ready");ready=true;}
        var stack=mc.player.getInventory().getItem(9);
        if(!("govnoshevanie2:"+model).equals(String.valueOf(stack.get(DataComponents.ITEM_MODEL))))return;
        if(stage==0){
            var resources=model.equals("squirtularity")?List.of("items/squirtularity.json","models/item/squirtularity.json","textures/item/squirtularity_carrier.png"):List.of("items/railway_charger.json","models/item/railway_charger.json","models/block/railway_charger.json","textures/block/railway_charger.png");
            for(var path:resources){
                require(mc.getResourceManager().getResource(Identifier.fromNamespaceAndPath("govnoshevanie2",path)).isPresent(),"client loaded "+path);
            }
            for(var context:List.of(ItemDisplayContext.GUI,ItemDisplayContext.FIRST_PERSON_RIGHT_HAND,ItemDisplayContext.GROUND)){
                var render=new ItemStackRenderState();mc.getItemModelResolver().updateForLiving(render,stack,context,mc.player);
                require(!render.isEmpty(),"nonempty item render in "+context);
                if(model.equals("squirtularity")&&context==ItemDisplayContext.GUI)require(render.isOversizedInGui(),"native oversized_in_gui property is active on client");
            }
            mc.gui.setScreen(new InventoryScreen(mc.player));stage=1;ticks=0;return;
        }
        if(stage==1&&++ticks==20){Screenshot.grab(mc.gameDirectory,model+"-item-inventory.png",mc.gameRenderer.mainRenderTarget(),1,c->captured=true);return;}
        if(stage==1&&captured){mc.gui.setScreen(null);stage=2;ticks=0;return;}
        if(stage==2&&++ticks==20){Screenshot.grab(mc.gameDirectory,model+"-item-held.png",mc.gameRenderer.mainRenderTarget(),1,c->finish(null));stage=3;}
    }catch(Throwable failure){finish(failure.toString());}}
    private void require(boolean valid,String message){if(!valid)throw new AssertionError(message);checks.add(message);}
    private void finish(String error){if(done)return;done=true;try{
        var result=new LinkedHashMap<String,Object>();result.put("checks",checks);result.put("error",error);
        Files.writeString(work.resolve("client-result.json"),new GsonBuilder().setPrettyPrinting().create().toJson(result));Files.writeString(work.resolve("render-client-done"),"done");
    }catch(Exception failure){failure.printStackTrace();}}
}
