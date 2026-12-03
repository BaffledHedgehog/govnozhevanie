package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

/** Real key-input regression for collision-cancelled sprint, with both chestplate variants. */
public final class DragonWallFlightFixture implements ModInitializer {
    final Path work=Path.of(System.getProperty("gv2.beamWork"));final long began=System.currentTimeMillis();
    final Map<BlockPos,BlockState> blocks=new LinkedHashMap<>();final List<Map<String,Object>> rounds=new ArrayList<>();
    ServerPlayer player;ServerLevel world;Vec3 oldPos;ItemStack oldChest;GameType oldMode;boolean oldInvulnerable,cleaned,done;float oldYaw,oldPitch;
    net.minecraft.nbt.CompoundTag oldFlight;
    int stage=-1,age,wallBoosts,releasedTicks,lastReleaseCharge=-1;boolean heldFromGround;
    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(startedServer->ServerTickEvents.END_SERVER_TICK.register(server->{if(done)return;try{
            if(++age>1600)throw new AssertionError("wall flight timeout");
            if(player==null){player=server.getPlayerList().getPlayerByName("GV2FxRender");if(player==null)return;setup();beginRound(0);}
            int charge=charge();var input=player.getLastClientInput();
            if(input.jump() && charge==100 && !DragonChestplate.isBoosting(player.getUUID()))heldFromGround=true;
            if(DragonChestplate.isBoosting(player.getUUID()) && input.sprint() && !player.isSprinting() && player.horizontalCollision)wallBoosts++;
            if(!input.sprint() && input.jump() && charge<100 && !player.onGround()){
                if(DragonChestplate.isBoosting(player.getUUID()))throw new AssertionError("released sprint key still consumes charge");
                if(lastReleaseCharge>=0 && lastReleaseCharge!=charge)throw new AssertionError("charge changed after sprint-key release");
                lastReleaseCharge=charge;releasedTicks++;
            }
            var signal=work.resolve("wall-round-done-"+stage);
            if(Files.exists(signal) && Files.getLastModifiedTime(signal).toMillis()>=began){
                if(wallBoosts<5 || releasedTicks<3 || !heldFromGround)throw new AssertionError("missing real wall input coverage: boosts="+wallBoosts+" released="+releasedTicks+" groundHold="+heldFromGround);
                rounds.add(Map.of("chest",stage==0?"dragon":"advanced","wall_boost_ticks_without_native_sprint",wallBoosts,"released_key_ticks_without_consumption",releasedTicks,"held_ground_jump_did_not_activate",heldFromGround));
                if(stage==0)beginRound(1);else{Files.writeString(work.resolve("wall-flight-server.json"),new Gson().toJson(Map.of("status","PASS","rounds",rounds)));done=true;cleanup();publish(2);}
            }
        }catch(Throwable failure){failure.printStackTrace();try{Files.writeString(work.resolve("wall-flight-error"),failure.toString());}catch(Exception ignored){}done=true;cleanup();}}));
        ServerLifecycleEvents.SERVER_STOPPING.register(server->cleanup());
    }
    void setup(){
        world=player.level();oldPos=player.position();oldMode=player.gameMode.getGameModeForPlayer();oldChest=player.getItemBySlot(EquipmentSlot.CHEST).copy();oldYaw=player.getYRot();oldPitch=player.getXRot();oldInvulnerable=player.isPermanentlyInvulnerable();
        var saved=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,world.registryAccess());DragonChestplate.writePlayerData(player,saved);oldFlight=saved.buildResult();
        player.setGameMode(GameType.SURVIVAL);player.setPermanentlyInvulnerable(true);
        for(int x=5;x<=11;x++)for(int z=6;z<=11;z++)set(new BlockPos(x,199,z));
        for(int x=5;x<=11;x++)for(int y=200;y<=240;y++)set(new BlockPos(x,y,9));
    }
    void set(BlockPos pos){if(world.getBlockEntity(pos)!=null)throw new AssertionError("occupied test cell");blocks.putIfAbsent(pos,world.getBlockState(pos));world.setBlock(pos,Blocks.STONE.defaultBlockState(),3);}
    void publish(int value)throws Exception{stage=value;Files.writeString(work.resolve("wall-flight-stage.json"),new Gson().toJson(Map.of("stage",stage)));}
    void beginRound(int round)throws Exception{
        wallBoosts=releasedTicks=0;lastReleaseCharge=-1;heldFromGround=false;
        var empty=new net.minecraft.nbt.CompoundTag();DragonChestplate.readPlayerData(player,net.minecraft.world.level.storage.TagValueInput.create(ProblemReporter.DISCARDING,world.registryAccess(),empty));
        var chest=new ItemStack(round==0?Content.DRAGON_CHESTPLATE:Content.ADVANCED_ARMOR.get(EquipmentSlot.CHEST));
        if(round==1)AdvancedArmor.toggle(chest,AdvancedArmor.Ability.DRAGON);player.setItemSlot(EquipmentSlot.CHEST,chest);
        player.teleportTo(world,8.5,200,8.65,Set.of(),0,-60,false);player.setDeltaMovement(Vec3.ZERO);publish(round);
    }
    int charge(){var data=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,world.registryAccess());DragonChestplate.writePlayerData(player,data);return data.buildResult().getIntOr("gv2DragonFlightCharge",100);}
    void cleanup(){if(cleaned || oldPos==null)return;cleaned=true;
        player.setItemSlot(EquipmentSlot.CHEST,oldChest);player.setPermanentlyInvulnerable(oldInvulnerable);player.setGameMode(oldMode);
        DragonChestplate.readPlayerData(player,net.minecraft.world.level.storage.TagValueInput.create(ProblemReporter.DISCARDING,world.registryAccess(),oldFlight));
        player.teleportTo(world,oldPos.x,oldPos.y,oldPos.z,Set.of(),oldYaw,oldPitch,false);blocks.forEach((pos,state)->world.setBlock(pos,state,3));
    }
}
