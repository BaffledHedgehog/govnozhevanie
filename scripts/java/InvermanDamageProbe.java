package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import java.nio.file.*;
import java.util.*;

/** Native Enderman comparison: preparation must not alter base or difficulty-scaled melee damage. */
public final class InvermanDamageProbe implements ModInitializer {
    private int age;private boolean done,forced;private ServerLevel level;
    private final List<String> checks=new ArrayList<>();
    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{level=server.overworld();forced=level.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(0,0));level.setChunkForced(0,0,true);level.getChunk(0,0);});
        ServerTickEvents.END_SERVER_TICK.register(server->{if(done||++age<50)return;done=true;String error="";
            try{run();}catch(Throwable failure){failure.printStackTrace();error=failure.toString();}
            finally{if(!forced)level.setChunkForced(0,0,false);
                try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error)));}catch(Exception failure){throw new RuntimeException(failure);}
            }
        });
    }
    private void run(){
        var server=level.getServer();var originalDifficulty=level.getDifficulty();
        var plain=EntityTypes.ENDERMAN.create(level,EntitySpawnReason.COMMAND);
        var marked=EntityTypes.ENDERMAN.create(level,EntitySpawnReason.COMMAND);
        require(plain!=null&&marked!=null,"native Enderman fixture entities created");
        plain.setPos(.5,250,.5);marked.setPos(.5,250,.5);
        double before=marked.getAttributeValue(Attributes.ATTACK_DAMAGE);
        require(before==7&&plain.getAttributeValue(Attributes.ATTACK_DAMAGE)==7,"native Enderman base attack is7 before variant preparation");
        Inverman.markNatural(marked);Inverman.prepareTracking(marked);
        require(level.addFreshEntity(marked),"marked Enderman enters native tracking lifecycle");
        try{
            for(var slot:EquipmentSlot.values()){plain.setItemSlot(slot,ItemStack.EMPTY);marked.setItemSlot(slot,ItemStack.EMPTY);}
            require(Inverman.isInverman(marked)&&marked.getMaxHealth()==80,"prepared Inverman has its intended80 health");
            require(marked.getAttributeValue(Attributes.ATTACK_DAMAGE)==before,"prepareTracking preserves native Enderman attack attribute");
            for(var difficulty:Difficulty.values()){
                server.setDifficulty(difficulty,true);Inverman.prepareTracking(marked);
                double ordinary=hit(plain),inverted=hit(marked);
                double expected=switch(difficulty){case PEACEFUL->0;case EASY->4.5;case NORMAL->7;case HARD->10.5;};
                require(Math.abs(ordinary-expected)<.001,"native Enderman unarmored player damage "+difficulty+" = "+ordinary+" expected "+expected);
                require(Math.abs(ordinary-inverted)<.001,"Inverman matches native Enderman actual damage "+difficulty+" = "+inverted);
            }
        }finally{server.setDifficulty(originalDifficulty,true);marked.discard();plain.discard();}
    }
    private double hit(Enderman attacker){
        var profile=new GameProfile(UUID.randomUUID(),"GV2InverDamage");var identityActor=ProbeActors.create(level,profile);
        var victim=new VulnerableProbePlayer(level,profile);new ProbePackets(victim);victim.initInventoryMenu();victim.setGameMode(GameType.SURVIVAL);victim.setPos(.5,250,2);
        victim.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);victim.setHealth(100);
        try{attacker.doHurtTarget(level,victim);return 100-victim.getHealth();}
        finally{victim.removeAllEffects();victim.discard();identityActor.discard();}
    }
    private void require(boolean value,String detail){if(!value)throw new AssertionError(detail);checks.add(detail);}
}
