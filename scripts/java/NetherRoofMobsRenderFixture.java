package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ManualAttachment;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Real renderer comparison against native Ghast and Enderman on the same frame. */
public final class NetherRoofMobsRenderFixture implements ModInitializer {
    private final Path work = Path.of(System.getProperty("gv2.bloomWork"));
    private final boolean tower=Boolean.getBoolean("gv2.hellTowerRender");
    private Boolean mobGriefing;
    private int oldFood;private float oldSaturation;
    private final ArrayList<WorldAttacks.Effect> attacks=new ArrayList<>();
    private final ArrayList<Entity> mobs = new ArrayList<>();
    private final Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
    private ServerPlayer player;
    private net.minecraft.server.level.ServerLevel oldLevel;
    private Vec3 oldPosition;
    private GameType oldMode;
    private float oldYaw,oldPitch;
    private ItemStack oldItem, oldSecondItem;
    private ElementHolder hole;
    private WorldBeam beam;
    private int age, stage=-1,stageAge;
    private boolean ready, cleaned, oldFlying, oldGravity;
    private net.minecraft.server.level.ServerLevel sceneLevel;
    public void onInitialize() {
        eu.pb4.polymer.resourcepack.api.PolymerResourcePackUtils.addModAssets("gv2_bloom_server");
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            try {
                if (++age > 1800) return;
                if (player == null) player=server.getPlayerList().getPlayerByName("GV2BloomCheck");
                if (player == null) return;
                if(Files.exists(work.resolve("render-client-done"))){cleanup();Files.writeString(work.resolve("render-cleaned"),"restored");return;}
                if (!ready) {
                    if (!Files.exists(work.resolve("roof-mobs-client-ready"))) return;
                    sceneLevel=server.overworld(); oldLevel=player.level(); oldPosition=player.position(); oldMode=player.gameMode.getGameModeForPlayer();
                    oldFlying=player.getAbilities().flying;oldGravity=player.isNoGravity();oldYaw=player.getYRot();oldPitch=player.getXRot();oldItem=player.getInventory().getItem(0).copy();player.getInventory().setItem(0,ItemStack.EMPTY);player.inventoryMenu.broadcastChanges();
                    player.setGameMode(GameType.CREATIVE); player.getAbilities().flying=true;player.onUpdateAbilities();
                    player.teleportTo(server.overworld(), .5, 200, .5, Set.of(), 0, 0, false);
                    if(tower){oldFood=player.getFoodData().getFoodLevel();oldSaturation=player.getFoodData().getSaturationLevel();oldSecondItem=player.getInventory().getItem(1).copy();mobGriefing=sceneLevel.getGameRules().get(net.minecraft.world.level.gamerules.GameRules.MOB_GRIEFING);sceneLevel.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.MOB_GRIEFING,false,server);}
                    ready=true;
                    Files.writeString(work.resolve("scene-ready.txt"),"0");
                }
                Path request=work.resolve("request.txt");if(!Files.exists(request))return;
                int wanted=Integer.parseInt(Files.readString(request).trim());
                if(wanted!=stage){ setup(wanted);stage=wanted;stageAge=0; }
                if(beam!=null)beam.update(new Vec3(-5,201.6,12),new Vec3(5,201.6,12));
                if(++stageAge==(tower&&stage==3?50:tower&&stage==2?6:12))Files.writeString(work.resolve("stage-active.json"),"{\"stage\":"+stage+"}");
            } catch(Throwable failure){failure.printStackTrace();try{Files.writeString(work.resolve("server-result.json"),new GsonBuilder().create().toJson(Map.of("error",failure.toString())));}catch(Exception ignored){}}
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> cleanup());
    }
    private void setup(int stage) {
        for(var attack:attacks)attack.close();attacks.clear();for(Entity mob:mobs)mob.discard();mobs.clear();if(hole!=null){hole.destroy();hole=null;}if(beam!=null){beam.close();beam=null;}
        var server=player.level().getServer();
        if(tower){setupTower(stage);return;}
        switch(stage){
            case 0 -> {camera(.5,201,-15,0,0);summon("minecraft:ghast",-4,200,7);summon("gv2:darkst",5,200,7);}
            case 1 -> {camera(.5,200,-6,0,0);summon("minecraft:enderman",-1,200,3);summon("gv2:inverman",2,200,3);}
            case 2 -> {camera(6,200,3,90,0);summon("gv2:inverman",0,200,3);}
            case 3 -> {camera(.5,200,-6,0,0);summon("gv2:bedrock_zombified_piglin",.5,200,3);}
            case 4,5 -> {
                camera(.5,200,-15,0,0);
                beam=new WorldBeam(player,true);beam.style(.34f,0xFF231E);beam.update(new Vec3(-5,201.6,12),new Vec3(5,201.6,12));
                for(int x=-12;x<=12;x++)for(int y=195;y<=207;y++){
                    BlockPos pos=new BlockPos(x,y,18);var previous=player.level().getBlockState(pos);
                    blocks.putIfAbsent(pos,previous.is(Blocks.QUARTZ_BLOCK)||previous.is(Blocks.REDSTONE_BLOCK)?Blocks.AIR.defaultBlockState():previous);
                    player.level().setBlock(pos,(Math.floorMod(x+y,2)==0?Blocks.QUARTZ_BLOCK:Blocks.REDSTONE_BLOCK).defaultBlockState(),2);
                }
                if(stage==4){
                    hole=new ElementHolder();var stack=new ItemStack(Items.PAPER);stack.set(DataComponents.ITEM_MODEL,Govnoshevanie2.id("darkst_black_hole"));
                    var display=new ItemDisplayElement(stack);display.setItemDisplayContext(ItemDisplayContext.NONE);display.setGlowing(true);display.setGlowColorOverride(0xB14A00);
                    display.setDisplaySize(0,0);display.setScale(new Vector3f(DarkstBlackHoles.SHADOW_SCALE));display.setViewRange(64);
                    display.setLeftRotation(new Quaternionf().rotateZ((float)Math.toRadians(-20)).rotateX((float)Math.toRadians(18)));
                    hole.addElement(display);new ManualAttachment(hole,player.level(),()->new Vec3(.5,201.6,6));hole.startWatching(player);hole.tick();
                }
            }
            case 6 -> {camera(14,204,-10,38,5);summon("minecraft:ghast",-4,200,7);summon("gv2:darkst",5,200,7);for(Entity mob:mobs)if(mob instanceof Ghast ghast)ghast.setCharging(true);}
            case 7 -> {player.setGameMode(GameType.SURVIVAL);player.setNoGravity(true);camera(.5,200,-6,0,0);player.getInventory().setItem(0,new ItemStack(Content.SQUIRTULARITY));player.inventoryMenu.broadcastChanges();}
            default -> throw new IllegalArgumentException("stage");
        }
    }
    private void setupTower(int stage){
        camera(.5,204,-36,0,5);
        if(stage==7){player.setGameMode(GameType.SURVIVAL);player.setNoGravity(true);player.getInventory().setItem(0,new ItemStack(Content.BEDROCK_CHOCOLATE));player.getInventory().setItem(1,new ItemStack(Content.ETERNAL_SOURCE));player.inventoryMenu.broadcastChanges();return;}
        if(stage==6){player.setGameMode(GameType.SURVIVAL);player.setNoGravity(true);player.getFoodData().setFoodLevel(10);player.getFoodData().setSaturation(0);player.getInventory().setItem(0,new ItemStack(Content.BEDROCK_CHOCOLATE));player.inventoryMenu.broadcastChanges();return;}
        summon("gv2:hell_tower",.5,200,7);
        var owner=(net.minecraft.world.entity.monster.Blaze)mobs.getLast();
        if(stage==0)summon("minecraft:blaze",9,200,7);
        if(stage==1)camera(.5,202,-16,0,0);
        if(stage>=2&&stage<=5){
            summon("minecraft:cow",.5,199,28);
            var target=(LivingEntity)mobs.getLast();
            target.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(1000);target.setHealth(1000);
            for(int x=-12;x<=12;x++)for(int z=10;z<=40;z++){
                var pos=new BlockPos(x,198,z);blocks.putIfAbsent(pos,sceneLevel.getBlockState(pos));sceneLevel.setBlock(pos,Blocks.QUARTZ_BLOCK.defaultBlockState(),2);
            }
            camera(24,213,-16,25,12);
            if(stage==2||stage==3){var ring=HellTower.state(owner).rings[0];ring.plan(target);}
            else {HellTowerFireball.fire(owner,target);if(stage==5)camera(12,205,5,20,10);}
            for(var effect:WorldAttacks.active(sceneLevel))if(effect instanceof HellTower.Flight||effect instanceof HellTowerFireball)attacks.add(effect);
        }
    }
    private void camera(double x,double y,double z,float yaw,float pitch){player.teleportTo(player.level(),x,y,z,Set.of(),yaw,pitch,false);}
    private void summon(String type,double x,double y,double z){
        var level=player.level();var before=level.getEntities(null,new AABB(x-1,y-1,z-1,x+1,y+8,z+1));
        level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack(),"execute in minecraft:overworld run summon "+type+" "+x+" "+y+" "+z+" {NoAI:1b,NoGravity:1b,PersistenceRequired:1b,Rotation:[180f,0f]}");
        for(Entity entity:level.getEntities(null,new AABB(x-1,y-1,z-1,x+1,y+8,z+1)))if(entity instanceof LivingEntity living&&!before.contains(entity)){living.setYRot(180);living.setYHeadRot(180);living.yBodyRot=180;mobs.add(entity);}
    }
    private void cleanup(){
        if(cleaned)return;cleaned=true;
        for(var attack:attacks)attack.close();
        if(mobGriefing!=null&&sceneLevel!=null)sceneLevel.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.MOB_GRIEFING,mobGriefing,sceneLevel.getServer());
        if(sceneLevel!=null)for(var entry:blocks.entrySet())sceneLevel.setBlock(entry.getKey(),entry.getValue(),2);
        for(Entity mob:mobs)mob.discard();if(hole!=null)hole.destroy();if(beam!=null)beam.close();
        if(player!=null&&!player.isRemoved()&&oldPosition!=null){
            if(oldSecondItem!=null){player.getInventory().setItem(1,oldSecondItem);player.getFoodData().setFoodLevel(oldFood);player.getFoodData().setSaturation(oldSaturation);}
            player.getInventory().setItem(0,oldItem);player.teleportTo(oldLevel,oldPosition.x,oldPosition.y,oldPosition.z,Set.of(),oldYaw,oldPitch,false);player.setGameMode(oldMode);player.setNoGravity(oldGravity);player.getAbilities().flying=oldFlying;player.onUpdateAbilities();
        }
    }
}
