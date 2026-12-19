import com.google.gson.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Display;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.*;
import java.nio.file.*;
import java.util.*;

/** Native client interaction and framebuffer capture on a private Windows desktop. */
public final class NexusClientProbe implements ClientModInitializer {
    private static final Path WORK=Path.of(System.getProperty("gv2.nexusWork"));
    private static final boolean PORTAL_DIAGNOSTIC=Boolean.getBoolean("gv2.portalDiagnostic");
    private static final Identifier INSERTED_KEY_MODEL=Identifier.fromNamespaceAndPath("govnoshevanie2","nexus_key_inserted");
    private final java.util.Set<Integer> portalAnchors=new java.util.HashSet<>();
    private final List<String> captures=new ArrayList<>();private final List<String> checks=new ArrayList<>();
    private final List<Map<String,Object>> portalSamples=new ArrayList<>();
    private final List<Map<String,Object>> portalPerformance=new ArrayList<>();
    private boolean diagnosticDone;
    private int age,settle,lastClick=-1,aimIndex=-1,aimTicks,portalShot,originalFov=-1;private String phase="";private boolean eyeSent,capturePending,finished;
    public void onInitializeClient(){ClientTickEvents.END_CLIENT_TICK.register(client->{
        if(diagnosticDone){if(Files.exists(WORK.resolve("server-result.json"))){finished=true;client.stop();}return;}
        if(finished)return;
        try{
            // Seventy portal captures alone wait 2710 ticks; allow registry reloads,
            // startup, native gateway cooldowns and both return transitions too.
            if(++age>9600)throw new AssertionError("client timeout phase="+phase+" screen="+client.gui.screen());
            if(Files.exists(WORK.resolve("abort.txt")))throw new AssertionError(Files.readString(WORK.resolve("abort.txt")));
            if(client.gui.screen() instanceof net.minecraft.client.gui.screens.DisconnectedScreen)throw new AssertionError("vanilla client disconnected; inspect its log");
            // A new dimension can still be behind the native terrain-loading screen after
            // player/level objects exist. Real mouse input cannot use the Eye during that screen.
            if(client.gui.screen()!=null)return;
            if(client.player==null||client.level==null||client.gui.overlay()!=null)return;
            var file=WORK.resolve("phase.json");if(!Files.exists(file))return;
            JsonObject j;
            try{j=JsonParser.parseString(Files.readString(file)).getAsJsonObject();}
            catch(NoSuchFileException|AccessDeniedException replacedBetweenTicks){return;}
            String next=j.get("phase").getAsString();
            if(!next.equals(phase)){phase=next;settle=0;capturePending=false;portalShot=0;}
            if(PORTAL_DIAGNOSTIC&&phase.equals("portal_diagnostic")){
                if(capturePending)return;
                if(originalFov<0)originalFov=client.options.fov().get();
                int fov=portalShot==1?35:70;client.options.fov().set(fov);
                float diagnosticYaw=portalShot==3?Math.min(4,settle/8)*90:0;
                client.player.setYRot(diagnosticYaw);client.player.setXRot(83);
                ++settle;
                if(settle>10)requirePortalAnchor(client);
                if(settle<(portalShot==0?40:portalShot==2?60:portalShot==3?48:25))return;
                capturePending=true;
                String name="nexus-"+System.getProperty("gv2.nexusRenderer","vanilla")+"-portal-diagnostic-"+portalShot+"-fov-"+fov+".png";
                Screenshot.grab(client.gameDirectory,name,client.gameRenderer.mainRenderTarget(),1,ignored->client.execute(()->{
                    try{
                        captures.add(name);settle=0;portalShot++;capturePending=false;
                        if(portalShot==4){
                            client.options.fov().set(originalFov);checks.add("test-only shader quadrants and raw camera/UV inputs captured from actual framebuffer");
                            Files.writeString(WORK.resolve("command.txt"),"portal_diagnostic_done");
                            diagnosticDone=true;Files.writeString(WORK.resolve("client-result.json"),new Gson().toJson(Map.of("passed",true,"checks",checks,"captures",captures,"portal_samples",portalSamples)));
                        }
                    }catch(Throwable failure){fail(client,failure);}
                }));return;
            }
            if(phase.equals("portal_preview")){
                if(capturePending)return;
                int[] fovs={35,70,110};
                float angle=portalShot<12?(portalShot%4)*90:portalShot<17?(portalShot-11)*15:portalShot<22?(portalShot-16)*1.5f:(portalShot-22)*90;
                if(portalShot==31||portalShot==32)angle=0;
                else if(portalShot==33)angle=44.999f;
                else if(portalShot==34)angle=45.001f;
                int fov=portalShot<12?fovs[portalShot/4]:70;
                if(originalFov<0)originalFov=client.options.fov().get();
                client.options.fov().set(fov);
                client.player.setYRot(angle);client.player.setXRot(83);
                if(settle>15&&age%10==0)portalPerformance.add(Map.of("fps",client.getFps(),"frame_ns",client.getFrameTimeNs(),
                        "yaw",angle,"fov",fov,"nexus",j.get("nexus").getAsBoolean(),"game_time",client.level.getGameTime()));
                if(++settle<(portalShot==31||portalShot==32?100:35))return;capturePending=true;
                requireInsertedKeys(client,j,12,"active Nexus portal");
                requirePortalAnchor(client);
                String angleName=angle==(int)angle?Integer.toString((int)angle):Float.toString(angle);
                String name="nexus-"+System.getProperty("gv2.nexusRenderer","vanilla")+"-portal-"+(j.get("nexus").getAsBoolean()?"nexus":"source")+"-yaw-"+angleName+"-fov-"+fov+(portalShot==31||portalShot==32?"-time-"+(portalShot-31):"")+".png";
                Screenshot.grab(client.gameDirectory,name,client.gameRenderer.mainRenderTarget(),1,ignored->client.execute(()->{
                    try{captures.add(name);settle=0;portalShot++;
                        if(portalShot==35){require(portalAnchors.size()>=8,"viewer winding anchor did not track repeated camera turns");client.options.fov().set(originalFov);checks.add("active Mandelbrot portal captured at cardinal yaws, three FOVs, continuous turns, 44.999/45.001-degree anchor crossing and two fixed-camera timed frames");Files.writeString(WORK.resolve("command.txt"),"portal_preview_done");}
                        else capturePending=false;
                    }catch(Throwable failure){fail(client,failure);}
                }));return;
            }
            if(phase.equals("insert")){
                int index=j.get("next").getAsInt();if(index<0||index==lastClick)return;
                var c=new BlockPos(j.get("x").getAsInt(),j.get("y").getAsInt(),j.get("z").getAsInt());var at=frame(c,index);
                var hit=Vec3.atCenterOf(at).add(0,5/16.0,0);
                if(aimIndex!=index){aimIndex=index;aimTicks=0;}
                var delta=hit.subtract(client.player.getEyePosition());
                client.player.setYRot((float)(Math.toDegrees(Math.atan2(delta.z,delta.x))-90));
                client.player.setXRot((float)-Math.toDegrees(Math.atan2(delta.y,Math.sqrt(delta.x*delta.x+delta.z*delta.z))));
                if(++aimTicks<3)return;
                client.gameMode.useItemOn(client.player,InteractionHand.MAIN_HAND,new BlockHitResult(hit,Direction.UP,at,false));
                lastClick=index;return;
            }
            if(phase.equals("eye")){
                var room=new Vec3(j.get("x").getAsDouble()+.5,j.get("y").getAsDouble(),j.get("z").getAsDouble()+.5);
                if(age%20==0)Files.writeString(WORK.resolve("eye-client-state.json"),new Gson().toJson(Map.of(
                    "position",client.player.position().toString(),"expected",room.toString(),"distance",client.player.position().distanceTo(room),
                    "eye_sent",eyeSent,"offhand",client.player.getOffhandItem().toString(),"dimension",client.level.dimension().identifier().toString())));
                if(client.player.position().distanceTo(room)>1.5||++settle<10)return;
                if(!eyeSent){eyeSent=true;client.player.setXRot(-25);client.gameMode.useItem(client.player,InteractionHand.OFF_HAND);checks.add("ordinary Eye of Ender used through real client gameplay API");}return;
            }
            if(phase.endsWith("preview")||phase.equals("returned")){
                if(capturePending)return;
                if(++settle<30)return;
                if(phase.equals("source_preview")&&settle==30){
                    var title=net.minecraft.network.chat.Component.translatable("advancements.govnoshevanie2.recipe_catalog.brain_block.title");
                    var description=net.minecraft.network.chat.Component.translatable("advancements.govnoshevanie2.recipe_catalog.unlock.obtain",title);
                    if(!title.getString().equals("Блок мозгов игрока")||description.getString().contains("%s"))throw new AssertionError("brain advancement translation retains a placeholder");
                    checks.add("brain advancement title and description resolve without a player-name placeholder");
                }
                if(phase.equals("portal_oblique_preview")){client.options.fov().set(35);client.player.setYRot(90);client.player.setXRot(50.4f);}
                else if(phase.equals("portal_grazing_preview")){client.options.fov().set(35);client.player.setYRot(90);client.player.setXRot(22.1f);}
                else if(phase.equals("portal_distance_preview")){client.player.setYRot(0);client.player.setXRot(90);}
                else if(phase.equals("gateway_preview")){client.player.setYRot(-90);client.player.setXRot(10);}else{client.player.setYRot(180);client.player.setXRot(25);}
                if(settle<40)return;
                if(phase.equals("nexus1_preview"))requireInsertedKeys(client,j,j.get("inserted_keys").getAsInt(),"natural Nexus stronghold portal");
                String name="nexus-"+System.getProperty("gv2.nexusRenderer","vanilla")+"-"+phase+(phase.startsWith("portal_")?(j.get("nexus").getAsBoolean()?"-nexus":"-source"):"")+".png";String completedPhase=phase;
                capturePending=true;
                Screenshot.grab(client.gameDirectory,name,client.gameRenderer.mainRenderTarget(),1,ignored->client.execute(()->{
                    try{
                        captures.add(name);checks.add(completedPhase+" rendered in "+client.level.dimension().identifier());
                        if(completedPhase.equals("portal_grazing_preview"))client.options.fov().set(originalFov);
                        if(completedPhase.equals("nexus1_preview")){
                            boolean book=false;for(int slot=0;slot<client.player.getInventory().getContainerSize();slot++)if(client.player.getInventory().getItem(slot).is(net.minecraft.world.item.Items.ENCHANTED_BOOK))book=true;
                            if(!book)throw new AssertionError("generated enchanted book did not arrive at the vanilla client");
                            checks.add("inventory decoded a generated Nexus enchantment after reconfiguration");
                        }
                        Files.writeString(WORK.resolve("command.txt"),completedPhase+"_done");
                        if(completedPhase.equals("returned")){
                            if(!client.level.dimension().identifier().toString().equals("minecraft:overworld"))throw new AssertionError("client is not back in Overworld");
                            var expected=j.getAsJsonArray("palette_expected");int n=0;
                            for(int y=0;y<4;y++)for(int z=0;z<4;z++)for(int x=0;x<4;x++){
                                String actual=client.level.getNoiseBiome(x,(j.get("palette_y").getAsInt()>>2)+y,z).unwrapKey().orElseThrow().identifier().toString();
                                if(!actual.equals(expected.get(n++).getAsString()))throw new AssertionError("old global biome packet corrupted after registry growth: "+actual);
                            }
                            checks.add("all 64 old-section biomes decoded correctly after registry growth and two runtime worlds");
                            for(int y=0;y<4;y++)for(int z=0;z<4;z++)for(int x=0;x<4;x++){
                                String actual=client.level.getNoiseBiome(x,((j.get("palette_y").getAsInt()+16)>>2)+y,z).unwrapKey().orElseThrow().identifier().toString();
                                if(!actual.equals(expected.get(0).getAsString()))throw new AssertionError("old global palette compacted to one biome was not repacked");
                            }
                            checks.add("an old global palette reduced to a single biome also survives registry-width growth");
                            finished=true;Files.writeString(WORK.resolve("client-result.json"),new Gson().toJson(Map.of("passed",true,"checks",checks,"captures",captures,"portal_performance",portalPerformance)));client.stop();
                        }
                    }catch(Throwable failure){fail(client,failure);}
                }));
            }
        }catch(Throwable failure){fail(client,failure);}
    });}
    private static BlockPos frame(BlockPos center,int index){int i=0;for(var direction:Direction.Plane.HORIZONTAL)for(int side=-1;side<=1;side++)if(i++==index)return center.relative(direction,2).relative(direction.getClockWise(),side);throw new IllegalArgumentException();}
    private void requireInsertedKeys(Minecraft client,JsonObject phaseData,int expected,String description){
        double x=phaseData.get("x").getAsDouble(),y=phaseData.get("y").getAsDouble(),z=phaseData.get("z").getAsDouble();
        int visible=0;
        for(var entity:client.level.entitiesForRendering())if(entity instanceof Display.ItemDisplay display&&display.itemRenderState()!=null){
            ItemStack stack=display.itemRenderState().itemStack();
            if(INSERTED_KEY_MODEL.equals(stack.get(DataComponents.ITEM_MODEL))
                    &&Math.abs(display.getX()-x)<=3.8&&Math.abs(display.getY()-y)<=1.5&&Math.abs(display.getZ()-z)<=3.8)visible++;
        }
        if(visible!=expected)throw new AssertionError(description+" has "+visible+" client-rendered inserted-key displays; expected "+expected);
        checks.add(description+" client-rendered inserted-key displays="+visible);
    }
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
    private void requirePortalAnchor(Minecraft client){
        for(var entity:client.level.entitiesForRendering())if(entity instanceof Display.ItemDisplay display&&display.itemRenderState()!=null){
            var stack=display.itemRenderState().itemStack();
            if(!Identifier.fromNamespaceAndPath("govnoshevanie2","nexus_portal_surface").equals(stack.get(DataComponents.ITEM_MODEL)))continue;
            var data=stack.get(DataComponents.CUSTOM_MODEL_DATA);
            require(data!=null&&!data.colors().isEmpty(),"portal plane lacks viewer winding tint");
            int color=data.colors().getFirst();require((color>>16)>=32&&(color>>16)<64,"invalid portal winding tint");portalAnchors.add(color);
            if(PORTAL_DIAGNOSTIC){
                int anchor=((((color>>16)-32)<<16|(color>>8&255)<<8|(color&255))>>1)-524288;
                portalSamples.add(Map.of("client_tick",age,"game_time",client.level.getGameTime(),"monotonic_ns",System.nanoTime(),
                    "yaw",client.player.getYRot(),"pitch",client.player.getXRot(),"fov",client.options.fov().get(),"color",color,"anchor_quarter",anchor,"capture",portalShot));
            }
            return;
        }
        throw new AssertionError("portal material display missing on actual client");
    }
    private void fail(Minecraft client,Throwable failure){
        finished=true;failure.printStackTrace();try{Files.writeString(WORK.resolve("fail.txt"),failure.toString());Files.writeString(WORK.resolve("client-result.json"),new Gson().toJson(Map.of("passed",false,"error",failure.toString(),"phase",phase,"checks",checks,"captures",captures,"portal_performance",portalPerformance)));}catch(Exception ignored){}client.stop();
    }
}
