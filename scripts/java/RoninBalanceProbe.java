package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import eu.pb4.polymer.core.api.entity.PolymerEntity;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

/** Native unarmored damage, old-NBT health migration and retracking idempotence. */
public final class RoninBalanceProbe implements ModInitializer {
    private ServerLevel level;private final List<Entity> owned=new ArrayList<>();
    private final Map<BlockPos,BlockState> old=new LinkedHashMap<>();private final List<String> checks=new ArrayList<>();private boolean oldForce;private int ticks;
    public void onInitialize(){ServerLifecycleEvents.SERVER_STARTED.register(server->{
        level=server.overworld();oldForce=level.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(0,0));level.setChunkForced(0,0,true);level.getChunk(0,0);
    });ServerTickEvents.END_SERVER_TICK.register(server->{if(level==null||++ticks!=20)return;Throwable error=null;try{
        for(int x=0;x<16;x++)for(int z=0;z<16;z++){var pos=new BlockPos(x,249,z);old.put(pos,level.getBlockState(pos));level.setBlock(pos,Blocks.STONE.defaultBlockState(),2);}
        var vanilla=EntityTypes.ENDERMAN.create(level,EntitySpawnReason.COMMAND);owned.add(vanilla);vanilla.setPos(8.5,250,8.5);
        var ronin=ronin(false);level.addFreshEntity(ronin);var state=Ronin.state(ronin);
        require(ronin.getMaxHealth()==240&&ronin.getHealth()==240,"fresh Ronin has 240 HP");
        double nativeDamage=vanilla.getAttributeValue(Attributes.ATTACK_DAMAGE);
        for(int i=0;i<4;i++)Ronin.prepareTracking(ronin);
        require(Math.abs(ronin.getAttributeValue(Attributes.ATTACK_DAMAGE)-nativeDamage*1.3)<1e-6,"ordinary attack modifier is thirty percent and never stacks on retracking");
        var clone=ronin(true);require(clone.getMaxHealth()==1&&clone.getHealth()==1,"clone HP stays one");
        require(clone.getAttributeValue(Attributes.ATTACK_DAMAGE)==nativeDamage,"clone normal damage remains unchanged");
        // A saved owner from before this patch has 200 HP and no new modifier.
        ronin.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200);ronin.setHealth(100);
        ronin.getAttribute(Attributes.ATTACK_DAMAGE).removeModifier(Govnoshevanie2.id("ronin_melee_damage"));
        var output=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,level.registryAccess());ronin.saveWithoutId(output);
        var restored=EntityTypes.ENDERMAN.create(level,EntitySpawnReason.COMMAND);owned.add(restored);restored.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),output.buildResult()));Ronin.prepareTracking(restored);
        require(restored.getMaxHealth()==240&&restored.getHealth()==120,"old saved Ronin migrates 200 to 240 HP preserving injured health ratio");
        Ronin.prepareTracking(restored);require(restored.getHealth()==120&&Math.abs(restored.getAttributeValue(Attributes.ATTACK_DAMAGE)-nativeDamage*1.3)<1e-6,"reloaded health and attack bonus are idempotent");
        Ronin.prepareTracking(ronin);state=Ronin.state(ronin);
        var victim=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);owned.add(victim);victim.setPos(8.5,250,10.5);victim.setNoAi(true);victim.setNoGravity(true);victim.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);victim.setHealth(1000);level.addFreshEntity(victim);
        state.acquire(victim);state.enter(Ronin.Phase.MELEE);
        require(vanilla.doHurtTarget(level,victim),"native baseline Enderman melee hits unarmored target");float baseline=1000-victim.getHealth();reset(victim);
        require(ronin.doHurtTarget(level,victim),"native Ronin ordinary melee hits unarmored target");float boosted=1000-victim.getHealth();
        require(Math.abs(boosted-baseline*1.3)<.001,"actual ordinary melee damage is thirty percent higher (baseline="+baseline+", boosted="+boosted+", attributes="+nativeDamage+"/"+ronin.getAttributeValue(Attributes.ATTACK_DAMAGE)+")");reset(victim);
        state.enter(Ronin.Phase.SLASH);state.age=1;state.tick();
        require(Math.abs(1000-victim.getHealth()-50)<.001,"execution circle deals exactly fifty damage (actual="+(1000-victim.getHealth())+", phase="+state.phase+", age="+state.age+", owner="+ronin.position()+", target="+victim.position()+", noAi="+ronin.isNoAi()+")");reset(victim);
        state.beginDash(false);require(state.phase==Ronin.Phase.DASH_CHARGE,"native dash begins with rectangle warning");
        int ticks=0;while(state.phase==Ronin.Phase.DASH_CHARGE||state.phase==Ronin.Phase.DASH){if(++ticks>24)throw new AssertionError("dash timing");state.tick();}
        require(Math.abs(1000-victim.getHealth()-20)<.001,"actual three-tick dash deals twenty damage once");
    }catch(Throwable failure){error=failure;failure.printStackTrace();}finally{
        for(var entity:owned){if(entity instanceof Enderman enderman&&Ronin.state(enderman)!=null)Ronin.state(enderman).close();if(PolymerEntity.get(entity) instanceof RoninPresentation presentation)presentation.close();entity.discard();}
        if(level!=null){for(var entry:old.entrySet())level.setBlock(entry.getKey(),entry.getValue(),2);if(!oldForce)level.setChunkForced(0,0,false);}
    }
    try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",error==null?"PASS":"FAIL","checks",checks,"error",error==null?"":error.toString())));}catch(Exception failure){throw new RuntimeException(failure);}
    });}
    private Enderman ronin(boolean clone){var entity=EntityTypes.ENDERMAN.create(level,EntitySpawnReason.COMMAND);owned.add(entity);var tag=new CompoundTag();if(clone)Ronin.prepareCloneSummon(tag);else Ronin.prepareSummon(tag);entity.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),tag));entity.setPos(8.5,250,8.5);Ronin.prepareTracking(entity);return entity;}
    private static void reset(LivingEntity victim){victim.setHealth(1000);victim.setInvulnerableTime(0);victim.damageCooldownTime=0;victim.hurtTime=0;victim.setDeltaMovement(Vec3.ZERO);}
    private void require(boolean valid,String message){if(!valid)throw new AssertionError(message);checks.add(message);}
}
