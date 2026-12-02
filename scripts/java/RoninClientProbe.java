import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.Display;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;

/** Actual vanilla renderer captures and protocol smoke test; all control stays in the test mod. */
public final class RoninClientProbe implements ClientModInitializer {
    private final Path work = Path.of(System.getProperty("gv2.roninWork"));
    private final HashSet<String> scenes = new HashSet<>();
    private final HashSet<Integer> swords = new HashSet<>(), warnings = new HashSet<>();
    private int age, stage, sceneAge, maxParts;
    private String scene = "";
    private boolean done;
    private boolean scopeStarted, hitSent;
    public void onInitializeClient() { ClientTickEvents.END_CLIENT_TICK.register(this::tick); }
    private void tick(Minecraft client) {
        if (done) return;
        if (++age > 3500) { stop(client,"timeout"); return; }
        ServerData server = client.getCurrentServer();
        if (server != null) server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if (client.player == null || client.level == null || client.gui.screen() != null || client.gui.overlay() != null) return;
        if (stage == 0) { client.player.connection.sendCommand("register gv2-isolated-render gv2-isolated-render"); stage=1; sceneAge=0; }
        else if (stage == 1 && ++sceneAge >= 25) { client.player.connection.sendCommand("login gv2-isolated-render"); stage=2; sceneAge=0; }
        else if (stage == 2 && ++sceneAge >= 25) { client.player.connection.sendChat("gv2_ronin_ready"); stage=3; sceneAge=0; }
        if (stage < 3) return;
        try {
            if(Files.exists(work.resolve("camera.txt"))){
                var angles=Files.readString(work.resolve("camera.txt")).split(",");
                client.player.setYRot(Float.parseFloat(angles[0]));client.player.setXRot(Float.parseFloat(angles[1]));
            }
            if (Files.exists(work.resolve("scene.txt"))) {
                String next = Files.readString(work.resolve("scene.txt")).trim();
                if (!next.equals(scene)) { scene=next; sceneAge=0; }
                if (++sceneAge == 12 && scenes.add(scene)) {
                    Screenshot.grab(client.gameDirectory,"ronin-"+scene+".png",client.gameRenderer.mainRenderTarget(),1,
                            (Component result) -> System.out.println("RONIN_SCREENSHOT "+result.getString()));
                }
                if(scene.equals("close-scope")&&!scopeStarted&&sceneAge>=3){
                    scopeStarted=true;client.options.keyUse.setDown(true);
                    client.gameMode.useItem(client.player,net.minecraft.world.InteractionHand.MAIN_HAND);
                }
                if(scene.equals("pick-hit")&&!hitSent&&sceneAge>=5){
                    hitSent=true;client.options.keyUse.setDown(false);client.gameMode.releaseUsingItem(client.player);
                    for(var entity:client.level.entitiesForRendering())if(entity.getType()==net.minecraft.world.entity.EntityTypes.INTERACTION){
                        if(entity.distanceToSqr(client.player)<16){client.gameMode.attack(client.player,entity);break;}
                    }
                }
            }
            int parts = 0;
            for (var entity : client.level.entitiesForRendering()) {
                if (!(entity instanceof Display.ItemDisplay display)) continue;
                var render=display.itemRenderState();if(render==null||render.itemStack()==null)continue;
                var model=render.itemStack().get(DataComponents.ITEM_MODEL);
                if (model == null || !model.getNamespace().equals("govnoshevanie2")) continue;
                String name=model.getPath();
                if(name.startsWith("ronin_enderman_")&&!name.contains("echo"))parts++;
                if(name.equals("ronin_warning_line"))warnings.add(entity.getId());
                if(name.equals("ronin_katana"))swords.add(entity.getId());
            }
            maxParts=Math.max(maxParts,parts);
            if (Files.exists(work.resolve("done.txt"))) stop(client,null);
        } catch(Exception failure) { stop(client,failure.toString()); }
    }
    private void stop(Minecraft client,String error) {
        done=true;
        try { Files.writeString(work.resolve("client-result.json"),"{\"error\":"+(error==null?"null":"\""+error+"\"")+",\"max_limb_displays\":"+maxParts+",\"unique_warning_lines\":"+warnings.size()+",\"unique_katanas\":"+swords.size()+",\"scenes\":\""+scenes+"\"}"); }
        catch(Exception failure){failure.printStackTrace();}
        client.stop();
    }
}
