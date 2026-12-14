package dev.govnoshevanie2;

import com.google.gson.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.resources.Identifier;
import java.nio.file.*;
import java.util.*;

public final class RecipeCatalogClient implements ClientModInitializer {
    private final Path work=Path.of(System.getProperty("gv2.bloomWork"));
    private final List<String> checks=new ArrayList<>();
    private int age,authAge,stage,ticks;
    private boolean auth,ready,done;
    private AdvancementsScreen screen;
    private volatile boolean captured;
    private Identifier id(String path){return Identifier.fromNamespaceAndPath("govnoshevanie2","recipe_catalog/"+path);}
    public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(this::tick);}
    private void tick(Minecraft mc){try{
        if(done){if(Files.exists(work.resolve("render-cleaned")))mc.stop();return;}
        if(++age>1800)throw new AssertionError("catalogue client timeout");
        if(mc.getCurrentServer()!=null)mc.getCurrentServer().setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if(mc.player==null||mc.level==null||mc.gui.overlay()!=null)return;
        if(!auth){if(mc.gui.screen()!=null)return;mc.player.connection.sendCommand("register gv2-isolated-render gv2-isolated-render");mc.player.connection.sendCommand("login gv2-isolated-render");auth=true;return;}
        if(++authAge<50)return;
        if(!ready){Files.writeString(work.resolve("catalog-client-ready"),"ready");ready=true;}
        if(!Files.exists(work.resolve("catalog-state.json")))return;
        var state=JsonParser.parseString(Files.readString(work.resolve("catalog-state.json"))).getAsJsonObject();
        var advancements=mc.player.connection.getAdvancements();
        var nodes=advancements.tree().nodes().stream().filter(n->n.holder().id().getNamespace().equals("govnoshevanie2")&&n.holder().id().getPath().startsWith("recipe_catalog/")&&n.advancement().display().isPresent()).toList();
        if(nodes.size()!=state.get("count").getAsInt()+1)return;
        if(stage==0){
            var root=advancements.get(id("root"));require(root!=null,"client received independent catalogue root");
            var old=advancements.progress().get(advancements.get(id("mechanism_heart")));
            if(old==null||!old.isDone())return;
            screen=new AdvancementsScreen(advancements);mc.gui.setScreen(screen);advancements.setSelectedTab(root,true);
            stage=1;ticks=0;return;
        }
        if(stage==1&&++ticks>=20){
            int deepLocked=0;
            for(var node:nodes){
                require(screen.getAdvancementWidget(node)!=null,"visible client widget "+node.holder().id());
                var display=node.advancement().display().orElseThrow();String text=display.title().getString()+" "+display.description().getString();
                require(!text.contains("item.minecraft.")&&!text.contains("block.minecraft.")&&!text.contains(".govnoshevanie2."),"translated tooltip "+node.holder().id());
                int depth=0;for(var parent=node.parent();parent!=null;parent=parent.parent())depth++;
                var progress=advancements.progress().get(node.holder());if(depth>2&&(progress==null||!progress.isDone()))deepLocked++;
            }
            require(deepLocked>0,"unknown recipes beyond vanilla two-level limit are visible without completion");
            var locked=advancements.progress().get(advancements.get(id("microprocessor_factory")));
            require(locked==null||!locked.isDone(),"unknown factory recipe remains locked on client");
            Screenshot.grab(mc.gameDirectory,"recipe-catalog-root.png",mc.gameRenderer.mainRenderTarget(),1,c->captured=true);
            stage=2;return;
        }
        if(stage==2&&captured){Files.writeString(work.resolve("catalog-learn"),"learn");stage=3;ticks=0;return;}
        if(stage==3&&state.get("phase").getAsInt()==1){
            var learned=advancements.progress().get(advancements.get(id("silicon_smelter")));
            if(learned==null||!learned.isDone())return;
            require(true,"newly learned recipe completion reaches client");
            screen.mouseScrolled(mc.getWindow().getGuiScaledWidth()/2.0,mc.getWindow().getGuiScaledHeight()/2.0,-20,-20);
            stage=4;ticks=0;return;
        }
        if(stage==4&&++ticks==20){Screenshot.grab(mc.gameDirectory,"recipe-catalog-scrolled.png",mc.gameRenderer.mainRenderTarget(),1,c->finish(null));stage=5;}
    }catch(Throwable failure){finish(failure.toString());}}
    private void require(boolean valid,String message){if(!valid)throw new AssertionError(message);checks.add(message);}
    private void finish(String error){if(done)return;done=true;try{
        var report=new LinkedHashMap<String,Object>();report.put("checks",checks);report.put("error",error);
        Files.writeString(work.resolve("client-result.json"),new GsonBuilder().setPrettyPrinting().create().toJson(report));Files.writeString(work.resolve("render-client-done"),"done");
    }catch(Exception failure){failure.printStackTrace();}}
}
