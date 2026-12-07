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
    private boolean katanaScaleChecked, vanillaMathChecked;
    private boolean hurtObserved;private int hurtFrames;
    private net.minecraft.world.phys.Vec3 nativeChaseStart,nativeChaseLast;
    private double nativeChaseTravel,nativeChaseMaxStep;
    private int nativeChaseUpdates;
    private double raisedCircleLift=Double.NaN,raisedRectangleLift=Double.NaN;
    private int configuratorIcons,configuratorRows;
    private boolean configuratorClicked,configuratorGreen,configuratorDoneClicked,configuratorClosed;
    private int runChecks, meleeGripChecks;
    private boolean poseTour;
    private int meshChecks;
    private double worstPenetration;
    private double maxJointGap;
    private double armTorsoDepth;
    private double visibleJointGap;
    private double headBodyGap;
    private double deathHeadGap;private boolean deathRolled;
    private String worstJoint="",worstArmTorso="";
    private String worstIntersection="";
    private final HashSet<String> tourViews=new HashSet<>();
    private final HashSet<Integer> stormSwords=new HashSet<>();
    private final java.util.Map<Integer,org.joml.Vector3f> swordStarts=new java.util.HashMap<>();
    private final java.util.Map<String,Integer> sounds=new java.util.HashMap<>();
    private boolean soundListener, sawStorm, stormShot;
    private int stormFlashFrames, prematureStormFlashes;
    private double maxSwordTravel;
    private double maxSwordInterpolationSpan;
    private boolean interactionsOnly, heartClicked, heartAcknowledged;
    private int heartClicks;
    public void onInitializeClient() { ClientTickEvents.END_CLIENT_TICK.register(this::tick); }
    private void tick(Minecraft client) {
        if (done) return;
        if(!soundListener){
            client.getSoundManager().addListener((instance,weighted,volume)->{
                var id=instance.getIdentifier();
                if(id.getNamespace().equals("govnoshevanie2")&&id.getPath().startsWith("ronin_"))sounds.merge(id.getPath(),1,Integer::sum);
            });soundListener=true;
        }
        if (++age > 3500) { stop(client,"timeout"); return; }
        if(stage>=3&&Files.exists(work.resolve("done.txt"))&&interactionsOnly){
            stop(client,heartClicks==32?null:"incomplete native axe click matrix");return;
        }
        if(scene.equals("armor-configurator")&&client.gui.screen() instanceof net.minecraft.client.gui.screens.dialog.WaitingForResponseScreen){stop(client,"configurator entered the blocking waiting screen");return;}
        if(client.player!=null&&client.player.isDeadOrDying()){client.player.respawn();return;}
        ServerData server = client.getCurrentServer();
        if (server != null) server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
        if (client.player == null || client.level == null || (client.gui.screen() != null && !(client.gui.screen() instanceof net.minecraft.client.gui.screens.dialog.DialogScreen<?>)) || client.gui.overlay() != null) return;
        if (stage == 0) { client.player.connection.sendCommand("register gv2-isolated-render gv2-isolated-render"); stage=1; sceneAge=0; }
        else if (stage == 1 && ++sceneAge >= 25) { client.player.connection.sendCommand("login gv2-isolated-render"); stage=2; sceneAge=0; }
        else if (stage == 2 && ++sceneAge >= 25) { client.player.connection.sendChat("gv2_ronin_ready"); stage=3; sceneAge=0; }
        if (stage < 3) return;
        try {
            if(!vanillaMathChecked){VanillaEndermanMathChecks.verify(client);vanillaMathChecked=true;}
            if(Files.exists(work.resolve("camera.txt"))){
                var angles=Files.readString(work.resolve("camera.txt")).split(",");
                if(angles.length==2)try{
                    float yaw=Float.parseFloat(angles[0]),pitch=Float.parseFloat(angles[1]);
                    client.player.setYRot(yaw);client.player.setXRot(pitch);
                }catch(NumberFormatException ignored){ /* Writer may be replacing this test-only file. */ }
            }
            if (Files.exists(work.resolve("scene.txt"))) {
                String next = Files.readString(work.resolve("scene.txt")).trim();
                if (!next.isEmpty()&&!next.equals(scene)) { scene=next; sceneAge=0;heartClicked=false;heartAcknowledged=false; }
                poseTour|=scene.startsWith("pose-");
                sceneAge++;
                if(scene.startsWith("heart-axe-")){
                    interactionsOnly=true;
                    client.options.keyShift.setDown(scene.endsWith("-sneak"));
                    var pos=new net.minecraft.core.BlockPos(4,160,4);
                    int index=Integer.parseInt(scene.split("-")[2]);
                    var axes=java.util.List.of(net.minecraft.world.item.Items.WOODEN_AXE,net.minecraft.world.item.Items.STONE_AXE,
                            net.minecraft.world.item.Items.COPPER_AXE,net.minecraft.world.item.Items.IRON_AXE,
                            net.minecraft.world.item.Items.GOLDEN_AXE,net.minecraft.world.item.Items.DIAMOND_AXE,
                            net.minecraft.world.item.Items.NETHERITE_AXE,net.minecraft.world.item.Items.NETHERITE_AXE);
                    if(!heartClicked&&sceneAge>=4&&client.player.getMainHandItem().is(axes.get(index/4))&&!client.level.getBlockState(pos).isAir()){
                        client.gameMode.useItemOn(client.player,net.minecraft.world.InteractionHand.MAIN_HAND,
                                new net.minecraft.world.phys.BlockHitResult(new net.minecraft.world.phys.Vec3(4.5,160.5,5),net.minecraft.core.Direction.SOUTH,pos,false));
                        heartClicked=true;heartClicks++;
                    }
                    if(!heartAcknowledged&&heartClicked&&sceneAge>=10){
                        if(client.level.getBlockState(pos).isAir())throw new IllegalStateException("heart disappeared after axe click: "+scene);
                        Files.writeString(work.resolve("heart-click.txt"),scene);heartAcknowledged=true;
                    }
                }
                boolean tourCapture=false;
                if(scene.startsWith("pose-")){
                    int view=Integer.parseInt(scene.substring(scene.lastIndexOf('-')+1));
                    tourViews.add(Integer.toString(view));
                    tourCapture=view%2==0&&((scene.startsWith("pose-draw-")&&(sceneAge==8||sceneAge==16))
                            ||scene.startsWith("pose-idle-")&&sceneAge==12
                            ||scene.startsWith("pose-slash-")&&sceneAge==2||scene.startsWith("pose-chase-")&&sceneAge==10
                            ||scene.startsWith("pose-dash_charge-")&&(sceneAge==3||sceneAge==8));
                    tourCapture|=view==0&&(scene.startsWith("pose-chase-")&&sceneAge==18
                            ||scene.startsWith("pose-slash-")&&sceneAge<=3);
                }
                if ((!interactionsOnly&&!poseTour&&sceneAge==12&&scenes.add(scene))||tourCapture) {
                    scenes.add(scene);
                    Screenshot.grab(client.gameDirectory,"ronin-"+scene+"-"+sceneAge+".png",client.gameRenderer.mainRenderTarget(),1,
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
            int parts = 0,hurtParts=0;
            var limbs=new java.util.HashMap<String,com.mojang.math.Transformation>();
            var geometry=new java.util.HashMap<String,Display.ItemDisplay>();
            var warningHeights=new java.util.HashMap<String,Double>();
            for (var entity : client.level.entitiesForRendering()) {
                if (!(entity instanceof Display.ItemDisplay display)) continue;
                var render=display.itemRenderState();if(render==null||render.itemStack()==null)continue;
                var model=render.itemStack().get(DataComponents.ITEM_MODEL);
                if (model == null || !model.getNamespace().equals("govnoshevanie2")) continue;
                String name=model.getPath();
                if(name.equals("ronin_warning_circle")||name.equals("ronin_warning_border")||name.equals("ronin_warning_band_inner")||name.equals("ronin_warning_band_outer")){
                    var state=display.renderState();
                    if(state!=null)warningHeights.put(name,display.getY()+state.transformation().get(1).translation().y());
                }
                if(name.startsWith("ronin_enderman_")&&!name.contains("echo")&&!name.endsWith("_eyes")){
                    var data=render.itemStack().get(DataComponents.CUSTOM_MODEL_DATA);
                    if(data!=null&&Boolean.TRUE.equals(data.getBoolean(0)))hurtParts++;
                }
                if(scene.equals("storm")){
                    sawStorm=true;
                    if(name.equals("ronin_hilt_marker")){
                        var tint=render.itemStack().get(DataComponents.CUSTOM_MODEL_DATA);
                        if(tint!=null&&!tint.colors().isEmpty()&&((tint.colors().getFirst()>>8)&255)>0){
                            stormFlashFrames++;if(sceneAge<=12)prematureStormFlashes++;
                            if(stormSwords.size()>3&&!stormShot){
                                Screenshot.grab(client.gameDirectory,"ronin-storm-visible.png",client.gameRenderer.mainRenderTarget(),1,result->{});stormShot=true;
                            }
                        }
                    }
                }
                if(display.renderState()!=null)geometry.merge(name,display,(a,b)->a.distanceToSqr(client.player)<=b.distanceToSqr(client.player)?a:b);
                if(name.startsWith("ronin_enderman_")&&!name.contains("echo"))parts++;
                if(name.equals("ronin_warning_line"))warnings.add(entity.getId());
                if(name.equals("ronin_katana")||name.equals("ronin_flying_katana")){
                    swords.add(entity.getId());
                    if(scene.equals("storm"))stormSwords.add(entity.getId());
                    if(display.renderState()!=null){
                        var transform=display.renderState().transformation().get(1);
                        var previous=display.renderState().transformation().get(0);
                        maxSwordInterpolationSpan=Math.max(maxSwordInterpolationSpan,
                                previous.translation().distance(transform.translation()));
                        var at=new org.joml.Vector3f(transform.translation());
                        var start=swordStarts.putIfAbsent(entity.getId(),new org.joml.Vector3f(at));
                        if(start!=null)maxSwordTravel=Math.max(maxSwordTravel,start.distance(at));
                        var scale=transform.scale();
                        if(Math.abs(scale.x()-1)>.001||Math.abs(scale.y()-1)>.001||Math.abs(scale.z()-1)>.001)
                            throw new IllegalStateException("katana has non-native display scale: "+scale);
                        katanaScaleChecked=true;

                    }
                }
                if((scene.equals("close-idle")||scene.startsWith("pose-idle-"))&&display.renderState()!=null&&name.startsWith("ronin_enderman_"))
                    limbs.put(name,display.renderState().transformation().get(1));
            }
            if(scene.startsWith("pose-chase-")&&sceneAge>=12){
                for(String side:java.util.List.of("right","left")){
                    var upper=geometry.get("ronin_enderman_"+side+"_upper_arm");
                    var lower=geometry.get("ronin_enderman_"+side+"_lower_arm");
                    if(upper==null||lower==null)throw new IllegalStateException("missing native run arm");
                    var a=RoninMeshCheck.direction(upper,side+"_upper_arm",work.getParent().getParent());
                    var b=RoninMeshCheck.direction(lower,side+"_lower_arm",work.getParent().getParent());
                    if(a.distance(b)>.02f||Math.abs(a.x)>.15f)
                        throw new IllegalStateException("chase must use ordinary straight vanilla arms: "+side+" "+a+" "+b);
                }
                runChecks++;
            }
            if(scene.startsWith("pose-melee-")&&sceneAge>=10){
                var arm=geometry.get("ronin_enderman_right_lower_arm");
                var sword=geometry.get("ronin_katana");
                if(arm!=null&&sword!=null){
                    var along=RoninMeshCheck.direction(arm,"right_lower_arm",work.getParent().getParent());
                    var forward=RoninMeshCheck.boneDirection(arm,new org.joml.Vector3f(0,0,1));
                    var blade=RoninMeshCheck.boneDirection(sword,new org.joml.Vector3f(0,1,0));
                    if(Math.abs(along.dot(blade))>.025f||forward.dot(blade)<.995f)
                        throw new IllegalStateException("native melee blade must be perpendicular to arm and face forward");
                    meleeGripChecks++;
                }
            }
            if(poseTour&&geometry.containsKey("ronin_katana")&&geometry.size()>=12){
                for(float fraction:new float[]{0,.5f,1}){
                    var result=RoninMeshCheck.check(geometry,work.getParent().getParent(),fraction);meshChecks++;
                    if(result.jointGap()>maxJointGap){maxJointGap=result.jointGap();worstJoint=scene+":"+result.worstJoint()+":"+fraction;}
                    visibleJointGap=Math.max(visibleJointGap,result.visibleJointGap());
                    headBodyGap=Math.max(headBodyGap,RoninMeshCheck.headBodyGap(geometry,work.getParent().getParent(),fraction));
                    if(result.armTorsoDepth()>armTorsoDepth){armTorsoDepth=result.armTorsoDepth();worstArmTorso=scene+":"+fraction;}
                    if(result.deepest()>worstPenetration){
                        worstPenetration=result.deepest();worstIntersection=scene+":"+result.worstPart()+":"+fraction;
                        if(worstPenetration>.025)System.out.println("RONIN_MESH_INTERSECTION "+worstIntersection+" depth="+worstPenetration);
                    }
                }
            }
            if(scene.equals("death") && sceneAge>=6 && geometry.containsKey("ronin_enderman_body") && geometry.containsKey("ronin_enderman_head")){
                var axis=RoninMeshCheck.boneDirection(geometry.get("ronin_enderman_body"),new org.joml.Vector3f(0,1,0));
                deathRolled|=Math.abs(axis.y)<.8;
                deathHeadGap=Math.max(deathHeadGap,RoninMeshCheck.headBodyGap(geometry,work.getParent().getParent(),1));
            }
            maxParts=Math.max(maxParts,parts);
            var nativeBody=geometry.get("ronin_enderman_body");
            if(scene.equals("native-chase")&&nativeBody!=null){
                var at=nativeBody.position();
                if(nativeChaseStart==null)nativeChaseStart=nativeChaseLast=at;
                nativeChaseTravel=Math.max(nativeChaseTravel,at.distanceTo(nativeChaseStart));
                double step=at.distanceTo(nativeChaseLast);if(step>.001)nativeChaseUpdates++;
                nativeChaseMaxStep=Math.max(nativeChaseMaxStep,step);nativeChaseLast=at;
            }
            if(nativeBody!=null&&sceneAge>=5){
                if(scene.equals("raised-circle")&&warningHeights.containsKey("ronin_warning_circle"))
                    raisedCircleLift=warningHeights.get("ronin_warning_circle")-nativeBody.getY();
                if(scene.equals("raised-rectangle")&&warningHeights.containsKey("ronin_warning_border")){
                    raisedRectangleLift=warningHeights.get("ronin_warning_border")-nativeBody.getY();
                    for(String band:java.util.List.of("ronin_warning_band_inner","ronin_warning_band_outer"))
                        if(warningHeights.containsKey(band)&&Math.abs(warningHeights.get(band)-warningHeights.get("ronin_warning_border"))>.001)
                            throw new IllegalStateException("dash bands and border must share the raised plane");
                }
            }
            if(scene.equals("armor-configurator")&&configuratorDoneClicked&&client.gui.screen()==null)configuratorClosed=true;
            if(scene.equals("armor-configurator")&&client.gui.screen() instanceof net.minecraft.client.gui.screens.dialog.DialogScreen<?> dialog){
                int[] icons={0},rows={0};net.minecraft.network.chat.ClickEvent[] transfer={null};
                for(var widget:dialogWidgets(client.gui.screen()))if(widget instanceof net.minecraft.client.gui.components.AbstractStringWidget textWidget){
                    int before=icons[0];
                    textWidget.getMessage().visit((style,text)->{
                        for(char rune:text.toCharArray())if(rune>=0xE220&&rune<=0xE225||rune>=0xE230&&rune<=0xE235){
                            if(!(style.getClickEvent() instanceof net.minecraft.network.chat.ClickEvent.Custom action)||!action.id().toString().equals("govnoshevanie2:armor_configurator"))
                                throw new IllegalStateException("configurator icon lacks a native click action");
                            var glyph=Component.literal(String.valueOf(rune)).withStyle(style);
                            int expected=rune==0xE220||rune==0xE230?21:19;
                            if(client.font.width(glyph)!=expected)throw new IllegalStateException("configurator glyph is missing or resized: "+(int)rune);
                            icons[0]++;if(rune==0xE235)transfer[0]=action;if(rune==0xE225)configuratorGreen=true;
                        }
                        return java.util.Optional.empty();
                    },net.minecraft.network.chat.Style.EMPTY);
                    if(icons[0]>before)rows[0]++;
                }
                configuratorIcons=Math.max(configuratorIcons,icons[0]);configuratorRows=Math.max(configuratorRows,rows[0]);
                if(sceneAge>=20&&!configuratorClicked&&transfer[0]!=null){configuratorClicked=true;dialog.runAction(java.util.Optional.of(transfer[0]));}
                if(sceneAge>=45&&configuratorGreen&&!configuratorDoneClicked){
                    for(var widget:dialogWidgets(client.gui.screen()))if(widget instanceof net.minecraft.client.gui.components.Button button
                            && button.getMessage().getString().equals(Component.translatable("gui.done").getString())){
                        configuratorDoneClicked=client.gui.screen().mouseClicked(new net.minecraft.client.input.MouseButtonEvent(
                                button.getX()+button.getWidth()/2.0,button.getY()+button.getHeight()/2.0,
                                new net.minecraft.client.input.MouseButtonInfo(1,0)),false);break;
                    }
                }
                if(sceneAge==35&&configuratorGreen)Screenshot.grab(client.gameDirectory,"armor-configurator-enabled.png",client.gameRenderer.mainRenderTarget(),1,result->{});
            }
            if(scene.equals("pick-hit")&&hurtParts==10){
                hurtObserved=true;
                if(++hurtFrames==3)Screenshot.grab(client.gameDirectory,"ronin-hurt.png",client.gameRenderer.mainRenderTarget(),1,result->{});
            }
            if (Files.exists(work.resolve("done.txt"))) stop(client,
                    interactionsOnly?(heartClicks==32?null:"incomplete native axe click matrix"):
                    poseTour&&worstPenetration>.025?"deep katana/body intersection "+worstIntersection:
                    poseTour&&visibleJointGap>.01?"visible joint separation "+visibleJointGap:
                    poseTour&&headBodyGap>.01?"head detached from body "+headBodyGap:
                    poseTour&&armTorsoDepth>.02?"forearm crosses torso "+armTorsoDepth+" "+worstArmTorso:
                    poseTour&&(tourViews.size()!=8||meshChecks<1000)?"incomplete eight-angle geometry tour":
                    vanillaMathChecked&&katanaScaleChecked&&(!poseTour||runChecks>=8)?null:"missing authored/native pose checks");
        } catch(Throwable failure) { stop(client,failure.toString()); }
    }
    private void stop(Minecraft client,String error) {
        if(error==null&&scenes.contains("armor-configurator")&&(configuratorIcons!=6||configuratorRows!=5||!configuratorClicked||!configuratorGreen||!configuratorDoneClicked||!configuratorClosed))
            error="one armor dialog must acknowledge transfer-all and close Done without a waiting screen";
        if(error==null&&scenes.contains("native-chase")&&(nativeChaseTravel<8||nativeChaseUpdates<8||nativeChaseMaxStep>2.5))
            error="client did not observe continuous native pursuit: distance="+nativeChaseTravel+" updates="+nativeChaseUpdates+" step="+nativeChaseMaxStep;
        if(error==null&&scenes.contains("raised-circle")&&(Math.abs(raisedCircleLift-.512)>.001||Math.abs(raisedRectangleLift-.514)>.001||Double.isNaN(raisedCircleLift)||Double.isNaN(raisedRectangleLift)))
            error="warnings must be raised by .5: circle="+raisedCircleLift+" rectangle="+raisedRectangleLift;
        if(error==null&&scenes.contains("pick-hit")&&!hurtObserved)error="all ten body parts must show the nonlethal hurt overlay";
        done=true;
        client.options.keyShift.setDown(false);
        if(error==null && scenes.contains("death") && (!deathRolled || deathHeadGap>.01))error="death animation absent or head detaches: "+deathRolled+", gap="+deathHeadGap;
        if(error==null&&sawStorm&&(stormSwords.size()<100||Math.max(maxSwordTravel,maxSwordInterpolationSpan)<9||stormFlashFrames<20||prematureStormFlashes>0
                ||sounds.getOrDefault("ronin_attack",0)!=50||sounds.getOrDefault("ronin_execute_prepare",0)<3
                ||sounds.getOrDefault("ronin_execute",0)<1||sounds.getOrDefault("ronin_dash_attack",0)<3))error="missing storm projectiles, launch flashes or phase sounds";
        try {
            var report=new java.util.LinkedHashMap<String,Object>();
            report.put("death_tilt_visible",deathRolled);report.put("death_head_gap",deathHeadGap);
            report.put("hurt_overlay_seen_on_all_body_parts",hurtObserved);
            report.put("native_chase_distance",nativeChaseTravel);report.put("native_chase_position_updates",nativeChaseUpdates);
            report.put("native_chase_max_step",nativeChaseMaxStep);
            if(!Double.isNaN(raisedCircleLift))report.put("raised_circle_height",raisedCircleLift);
            if(!Double.isNaN(raisedRectangleLift))report.put("raised_rectangle_height",raisedRectangleLift);
            report.put("configurator_rows",configuratorRows);report.put("configurator_clickable_icons",configuratorIcons);
            report.put("configurator_transfer_all_acknowledged",configuratorClicked&&configuratorGreen);
            report.put("configurator_done_closes_without_waiting",configuratorDoneClicked&&configuratorClosed);
            report.put("error",error);report.put("max_limb_displays",maxParts);report.put("unique_warning_lines",warnings.size());
            report.put("unique_katanas",swords.size());report.put("vanilla_math_checked",vanillaMathChecked);
            report.put("native_run_checks",runChecks);report.put("native_melee_grip_checks",meleeGripChecks);report.put("native_katana_scale",katanaScaleChecked);
            report.put("mesh_samples",meshChecks);report.put("view_angles",tourViews.size());report.put("max_joint_gap",maxJointGap);
            report.put("worst_penetration",worstPenetration);report.put("worst_part",worstIntersection);report.put("scenes",scenes);
            report.put("worst_joint",worstJoint);report.put("arm_torso_depth",armTorsoDepth);report.put("worst_arm_torso",worstArmTorso);
            report.put("visible_joint_gap",visibleJointGap);
            report.put("head_body_gap",headBodyGap);
            report.put("storm_katana_entities",stormSwords.size());report.put("maximum_katana_translation",maxSwordTravel);
            report.put("maximum_katana_interpolation_span",maxSwordInterpolationSpan);
            report.put("storm_flash_frames",stormFlashFrames);report.put("premature_storm_flashes",prematureStormFlashes);report.put("sounds",sounds);
            report.put("real_axe_clicks",heartClicks);
            Files.writeString(work.resolve("client-result.json"),new com.google.gson.GsonBuilder().serializeNulls().setPrettyPrinting().create().toJson(report));
        }
        catch(Exception failure){failure.printStackTrace();}
        client.stop();
    }
    private static java.util.List<net.minecraft.client.gui.components.events.GuiEventListener> dialogWidgets(net.minecraft.client.gui.components.events.GuiEventListener parent){
        var result=new java.util.ArrayList<net.minecraft.client.gui.components.events.GuiEventListener>();
        if(parent instanceof net.minecraft.client.gui.components.events.ContainerEventHandler container)
            for(var child:container.children()){result.add(child);result.addAll(dialogWidgets(child));}
        return result;
    }
}
