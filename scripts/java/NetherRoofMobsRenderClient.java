package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.entity.monster.Enderman;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

public final class NetherRoofMobsRenderClient implements ClientModInitializer {
    private final Path work=Path.of(System.getProperty("gv2.bloomWork"));
    private final ArrayList<Map<String,Object>> captures=new ArrayList<>();
    private final boolean tower=Boolean.getBoolean("gv2.hellTowerRender");
    private int age,authAge,stage=-1,stageAge,captured=-1;
    private boolean auth,ready,done,gui;
    public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(this::tick);}
    private void tick(Minecraft mc){
        if(done){if(Files.exists(work.resolve("render-cleaned")))mc.stop();return;}
        try{
            if(++age>1800)throw new AssertionError("roof mob render timeout");
            if(mc.getCurrentServer()!=null)mc.getCurrentServer().setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
            if(mc.player==null||mc.level==null||mc.gui.overlay()!=null)return;
            if(mc.gui.screen()!=null&&!gui)return;
            if(!auth){mc.player.connection.sendCommand("register gv2-isolated-render gv2-isolated-render");mc.player.connection.sendCommand("login gv2-isolated-render");auth=true;return;}
            if(++authAge<50)return;
            if(!ready){Files.writeString(work.resolve("roof-mobs-client-ready"),"ready");if(!Files.exists(work.resolve("scene-ready.txt")))return;Files.writeString(work.resolve("request.txt"),"0");ready=true;}
            if(!Files.exists(work.resolve("stage-active.json")))return;
            int current=JsonParser.parseString(Files.readString(work.resolve("stage-active.json"))).getAsJsonObject().get("stage").getAsInt();
            if(current!=stage){if(current!=stage+1)return;stage=current;stageAge=0;}
            if(captured==stage)return;
            if(stage==7&&!gui){mc.gui.setScreen(new InventoryScreen(mc.player));gui=true;}
            if(tower&&stage==6){
                mc.options.keyUse.setDown(true);
                if(stageAge==0)mc.gameMode.useItem(mc.player,net.minecraft.world.InteractionHand.MAIN_HAND);
            }
            if(++stageAge<(tower&&stage==6?105:tower&&stage==2?12:tower&&(stage==4||stage==5)?6:25))return;
            if(tower&&stage==6){
                if(!mc.player.isUsingItem()||mc.player.getUseItemRemainingTicks()<100000||mc.player.getMainHandItem().getCount()!=1||mc.player.getFoodData().getFoodLevel()<11)
                    throw new AssertionError("continuous chocolate use failed: using="+mc.player.isUsingItem()+", remaining="+mc.player.getUseItemRemainingTicks()+", hunger="+mc.player.getFoodData().getFoodLevel());
                mc.options.keyUse.setDown(false);mc.gameMode.releaseUsingItem(mc.player);
            }
            int displays=0,ghasts=0,endermen=0,hidden=0,blazes=0,fireballs=0,redLaserSegments=0;
            for(Entity entity:mc.level.entitiesForRendering()){
                if(entity instanceof Display.ItemDisplay display){
                    displays++;
                    var stack=display.itemRenderState()==null?net.minecraft.world.item.ItemStack.EMPTY:display.itemRenderState().itemStack();
                    if(net.minecraft.resources.Identifier.fromNamespaceAndPath("govnoshevanie2","hell_tower_warning_line")
                            .equals(stack.get(net.minecraft.core.component.DataComponents.ITEM_MODEL)))redLaserSegments++;
                }
                if(entity.getType()==net.minecraft.world.entity.EntityTypes.FIREBALL)fireballs++;
                if(entity instanceof net.minecraft.world.entity.monster.Blaze)blazes++;
                if(entity instanceof Ghast)ghasts++;
                if(entity instanceof Enderman)endermen++;
                if((entity instanceof Ghast||entity instanceof Enderman)&&entity.isInvisible())hidden++;
            }
            var values=new LinkedHashMap<String,Object>();values.put("stage",stage);values.put("blazes",blazes);values.put("fireballs",fireballs);values.put("displays",displays);values.put("ghasts",ghasts);values.put("endermen",endermen);values.put("hidden_native_shells",hidden);
            if(tower&&stage==0&&(displays<14||displays>56||blazes!=2))throw new AssertionError("tower/nativeBlaze comparison "+values);
            if(tower&&stage==2){
                values.put("red_laser_segments",redLaserSegments);
                if(redLaserSegments<1)throw new AssertionError("no segmented red ribbon warning on client "+values);
            }
            if(tower&&(stage==4||stage==5)&&fireballs==0)throw new AssertionError("no airborne native fireball during warning capture "+values);
            if(!tower&&stage==0&&(displays<46||ghasts!=2||hidden!=1))throw new AssertionError("native/custom ghast display pairing "+values);
            if(!tower&&(stage==0||stage==6)) {
                Ghast darkst=null;
                for(Entity entity:mc.level.entitiesForRendering())
                    if(entity instanceof Ghast ghast&&ghast.isInvisible())darkst=ghast;
                if(darkst==null||darkst.getCustomName()!=null)throw new AssertionError("Darkst nametag reached the vanilla client");
                int facingParts=0;
                for(Entity entity:mc.level.entitiesForRendering())if(entity instanceof Display.ItemDisplay
                        && entity.position().distanceToSqr(darkst.position())<.1) {
                    if(Math.abs(net.minecraft.util.Mth.wrapDegrees(entity.getYRot()-darkst.getYRot()))>2)
                        throw new AssertionError("Darkst display faces away from native firing yaw");
                    facingParts++;
                }
                if(facingParts<46)throw new AssertionError("Darkst rig missing orientation checks: "+facingParts);
                var rig=new ArrayList<Display.ItemDisplay>();
                for(Entity entity:mc.level.entitiesForRendering())if(entity instanceof Display.ItemDisplay part
                        &&entity.position().distanceToSqr(darkst.position())<.1)rig.add(part);
                rig.sort(java.util.Comparator.comparingInt(Entity::getId));
                var body=rig.getFirst().renderState().transformation().get(1f);
                var front=new org.joml.Vector3f(0,0,-1).rotate(body.leftRotation());
                if(front.z<.99f)throw new AssertionError("Darkst face mesh does not follow firing direction: "+front);
                for(int i=37;i<46;i++) {
                    var position=rig.get(i).renderState().transformation().get(1f).translation();
                    if(position.z()>-1.9f)throw new AssertionError("rear tentacles migrated onto the face: "+position);
                }
                values.put("rear_tentacles_behind_face",9);values.put("mesh_rotation_cancelled_before_offsets",true);
                values.put("forward_facing_parts",facingParts);values.put("darkst_nametag_absent",true);
            }
            if(!tower&&stage==3) {
                int bodies=0;
                for(Entity entity:mc.level.entitiesForRendering())if(entity.getType()==net.minecraft.world.entity.EntityTypes.ZOMBIFIED_PIGLIN) {
                    if(!entity.isInvisible()||!entity.isSilent()||entity.getCustomName()!=null)
                        throw new AssertionError("bedrock piglin body/sound/nametag metadata is wrong");
                    bodies++;
                }
                if(bodies!=1)throw new AssertionError("missing bedrock piglin on vanilla client");
                values.put("invisible_silent_piglin_without_nametag",true);
            }
            if(!tower&&stage==1&&(displays<6||endermen!=1||hidden!=0))throw new AssertionError("native/custom Enderman pairing "+values);
            String[] labels={"ghast-comparison","enderman-comparison","inverman-side","bedrock-piglin","black-hole","background","ghast-charging","squirtularity-gui"};
            String[] towerLabels={"comparison","close","warning","ribbon","fireball","fireball-close","chocolate-use","materials"};
            String file=(tower?"hell-tower-"+towerLabels[stage]:"roof-mobs-"+labels[stage])+".png";
            Screenshot.grab(mc.gameDirectory,file,mc.gameRenderer.mainRenderTarget(),1,ignored->{});
            values.put("frame",file);captures.add(values);captured=stage;
            if(stage==7)finish(mc,null);else Files.writeString(work.resolve("request.txt"),Integer.toString(stage+1));
        }catch(Throwable failure){finish(mc,failure.toString());}
    }
    private void finish(Minecraft mc,String error){
        done=true;mc.options.keyUse.setDown(false);
        try{var report=new LinkedHashMap<String,Object>();report.put("captures",captures);report.put("error",error);Files.writeString(work.resolve("client-result.json"),new GsonBuilder().setPrettyPrinting().create().toJson(report));}catch(Exception failure){failure.printStackTrace();}
        try{Files.writeString(work.resolve("render-client-done"),"done");}catch(Exception failure){mc.stop();}
    }
}
