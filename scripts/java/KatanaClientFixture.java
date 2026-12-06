package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

/** Small reversible ground/wall and airborne dash scenes for a real client. */
public final class KatanaClientFixture implements ModInitializer {
    private final Path work=Path.of(System.getProperty("gv2.katanaWork")).toAbsolutePath();
    private final Map<BlockPos,BlockState> blocks=new LinkedHashMap<>();
    private final Map<Long,Boolean> forced=new LinkedHashMap<>();
    private final List<ItemStack> inventory=new ArrayList<>();
    private final List<Map<String,Object>> rounds=new ArrayList<>();
    private MinecraftServer server; private ServerLevel level; private ServerPlayer player;
    private Vec3 oldPos,oldMotion; private float oldYaw,oldPitch,oldHealth; private GameType oldMode;
    private boolean oldGravity,oldInvulnerable,ready,prepared,done;
    private int age,stage,roundAge=-1; private Cow cow; private ArmorStand stand; private ItemEntity item;
    private float protectedHealth,afterImmuneHealth; private boolean damagedAfter;
    @Override public void onInitialize(){
        ServerPlayConnectionEvents.JOIN.register((handler,sender,s)->{
            if(handler.player.getGameProfile().name().equals("GV2KatanaTest2")){
                handler.player.setGameMode(GameType.CREATIVE);handler.player.setNoGravity(true);
                handler.player.setHealth(handler.player.getMaxHealth());handler.player.resetFallDistance();
            }
        });
        ServerLifecycleEvents.SERVER_STARTED.register(s->{server=s;level=s.overworld();write("server-ready.json",Map.of());});
        ServerMessageEvents.CHAT_MESSAGE.register((message,sender,b)->{
            if(sender.getGameProfile().name().equals("GV2KatanaTest2")&&message.signedContent().equals("gv2_katana_ready"))ready=true;
        });
        ServerTickEvents.END_SERVER_TICK.register(s->{if(done||s!=server)return;try{
            if(++age>3600)throw new IllegalStateException("katana fixture timeout");
            if(!ready)return;
            if(player==null)player=s.getPlayerList().getPlayerByName("GV2KatanaTest2");
            if(player==null)return;
            if(!prepared){setup();prepared=true;arm();return;}
            if(roundAge<0){
                if(fileStage("armed.json",stage)){player.setNoGravity(false);roundAge=0;write("go.json",Map.of("stage",stage));}
                else if(stage==1 && age%10==0 && Math.abs(player.getY()-260)>.01)
                    player.teleportTo(level,82.5,260,81.5,Set.of(),-90,0,false);
                return;
            }
            roundAge++;
            if(stage==1 && roundAge==32){player.getAbilities().invulnerable=true;player.onUpdateAbilities();}
            if(stage==0 && roundAge==10){protectedHealth=player.getHealth();player.hurtServer(level,level.damageSources().generic(),4);afterImmuneHealth=player.getHealth();}
            if(stage==0 && roundAge==37){float before=player.getHealth();player.hurtServer(level,level.damageSources().generic(),4);damagedAfter=player.getHealth()<before;}
            if(fileStage("observed.json",stage)){
                var r=new LinkedHashMap<String,Object>();r.put("stage",stage);r.put("x",player.getX());r.put("y",player.getY());r.put("frictionRestored",!player.shouldDiscardFriction());
                if(stage==0){r.put("cowDamage",200-cow.getHealth());r.put("standUnhurt",stand.isAlive()&&stand.getHealth()==20);r.put("itemUnhurt",item.isAlive()&&item.getItem().getCount()==1);r.put("immuneAt10",protectedHealth==afterImmuneHealth);r.put("vulnerableAt37",damagedAfter);}
                rounds.add(r);write("captured-"+stage+".json",Map.of());
                if(stage==1){finish(null);return;}stage=1;roundAge=-1;arm();
            }
        }catch(Throwable failure){failure.printStackTrace();finish(failure.toString());}});
        ServerLifecycleEvents.SERVER_STOPPING.register(s->{if(!done)finish("stopped early");});
    }
    private void setup(){
        oldPos=player.position();oldMotion=player.getDeltaMovement();oldYaw=player.getYRot();oldPitch=player.getXRot();oldHealth=player.getHealth();oldMode=player.gameMode.getGameModeForPlayer();oldGravity=player.isNoGravity();oldInvulnerable=player.getAbilities().invulnerable;
        for(int i=0;i<player.getInventory().getContainerSize();i++)inventory.add(player.getInventory().getItem(i).copy());
        for(int cx=5;cx<=11;cx++){long key=new ChunkPos(cx,5).pack();forced.put(key,level.getForceLoadedChunks().contains(key));level.setChunkForced(cx,5,true);level.getChunk(cx,5);}
        for(int x=80;x<=178;x++)for(int z=80;z<=82;z++){
            for(int y=199;y<=204;y++)if(!level.getBlockState(new BlockPos(x,y,z)).isAir())throw new IllegalStateException("fixture requires air at "+new BlockPos(x,y,z));
            put(new BlockPos(x,199,z),Blocks.STONE.defaultBlockState());
        }
        for(int y=200;y<=203;y++)for(int z=80;z<=82;z++)put(new BlockPos(112,y,z),Blocks.STONE.defaultBlockState());
        cow=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);cow.setPos(90.5,200,81.5);cow.setNoAi(true);cow.setNoGravity(true);cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200);cow.setHealth(200);level.addFreshEntity(cow);
        stand=EntityTypes.ARMOR_STAND.create(level,EntitySpawnReason.COMMAND);stand.setPos(96.5,200,81.5);stand.setNoGravity(true);level.addFreshEntity(stand);
        item=new ItemEntity(level,99.5,200.3,81.5,new ItemStack(Items.DIAMOND));item.setPickUpDelay(32767);item.setNoGravity(true);item.setDeltaMovement(Vec3.ZERO);level.addFreshEntity(item);
    }
    private void arm(){
        player.setGameMode(GameType.SURVIVAL);player.getAbilities().invulnerable=false;player.onUpdateAbilities();player.setNoGravity(false);player.setHealth(player.getMaxHealth());player.setInvulnerableTime(0);
        for(int i=0;i<player.getInventory().getContainerSize();i++)player.getInventory().setItem(i,ItemStack.EMPTY);
        player.setItemInHand(stage==0?InteractionHand.MAIN_HAND:InteractionHand.OFF_HAND,new ItemStack(Content.RONIN_KATANA));
        player.getCooldowns().removeCooldown(Govnoshevanie2.id("ronin_katana"));
        player.teleportTo(level,82.5,stage==0?200:260,81.5,Set.of(),-90,0,false);player.setDeltaMovement(Vec3.ZERO);
        if(stage==1)player.setNoGravity(true); // stabilize setup; restore ordinary gravity immediately before casting.
        player.inventoryMenu.broadcastFullState();
        write("arm.json",Map.of("stage",stage,"y",stage==0?200:260));
    }
    private void put(BlockPos pos,BlockState state){blocks.putIfAbsent(pos,level.getBlockState(pos));level.setBlock(pos,state,3);}
    private boolean fileStage(String file,int n){try{return JsonParser.parseString(Files.readString(work.resolve(file))).getAsJsonObject().get("stage").getAsInt()==n;}catch(Exception ignored){return false;}}
    private void write(String name,Object value){try{Files.createDirectories(work);Files.writeString(work.resolve(name),new GsonBuilder().setPrettyPrinting().create().toJson(value));}catch(Exception e){throw new RuntimeException(e);}}
    private void finish(String error){
        if(done)return;done=true;
        if(cow!=null)cow.discard();if(stand!=null)stand.discard();if(item!=null)item.discard();
        if(player!=null&&oldPos!=null){player.teleportTo(level,oldPos.x,oldPos.y,oldPos.z,Set.of(),oldYaw,oldPitch,false);player.setDeltaMovement(oldMotion);player.setNoGravity(oldGravity);player.setGameMode(oldMode);player.getAbilities().invulnerable=oldInvulnerable;player.onUpdateAbilities();player.setHealth(Math.min(oldHealth,player.getMaxHealth()));for(int i=0;i<inventory.size();i++)player.getInventory().setItem(i,inventory.get(i));player.inventoryMenu.broadcastFullState();}
        for(var e:blocks.entrySet())level.setBlock(e.getKey(),e.getValue(),3);
        for(var e:forced.entrySet())if(!e.getValue())level.setChunkForced(ChunkPos.getX(e.getKey()),ChunkPos.getZ(e.getKey()),false);
        boolean pass=error==null&&rounds.size()==2;
        if(pass){var ground=rounds.get(0);pass=((Number)ground.get("cowDamage")).doubleValue()>0&&(boolean)ground.get("standUnhurt")&&(boolean)ground.get("itemUnhurt")&&(boolean)ground.get("immuneAt10")&&(boolean)ground.get("vulnerableAt37")&&(boolean)ground.get("frictionRestored")&&(double)ground.get("x")<112&&(boolean)rounds.get(1).get("frictionRestored");}
        write("server-result.json",Map.of("status",pass?"PASS":"FAIL","rounds",rounds,"error",error==null?"":error));
    }
}
