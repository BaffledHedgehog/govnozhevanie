package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.world.phys.Vec3;
import java.nio.file.*;
import java.util.*;

/** Native data/ordering/occlusion regression, with no global destructive blast or new test commands. */
public final class MeteorBlastProbe implements ModInitializer {
    private ServerLevel level;private int ticks;private boolean finished,started;private LivingEntity open,covered;
    private final Map<BlockPos,BlockState> original=new LinkedHashMap<>();
    private final Set<BlockPos> filled=new HashSet<>();
    private final List<String> checks=new ArrayList<>();private final List<ServerPlayer> actors=new ArrayList<>();
    private final BlockPos center=new BlockPos(8,220,8),last=new BlockPos(15,220,15);
    private int previousRemoved,maxChanges,damageTicks,workTicks;private boolean oldForce;private float previousHealth;
    private LargeFireball waiting;
    private LivingEntity decorative;
    public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{level=server.overworld();try{setup();}catch(Throwable error){finish(error);}});
        ServerTickEvents.END_SERVER_TICK.register(server->{if(finished||!started)return;try{
            if(++ticks>2200)throw new AssertionError("meteor did not finish in bounded time");
            if(waiting!=null&&!waiting.isRemoved())waiting.tick();
            int removed=(int)filled.stream().filter(pos->level.getBlockState(pos).isAir()).count();
            maxChanges=Math.max(maxChanges,removed-previousRemoved);previousRemoved=removed;
            if(open.getHealth()<previousHealth){require(level.getBlockState(last).isAir(),"damage follows all excavation, never native immediate damage");damageTicks++;previousHealth=open.getHealth();}
            open.setPos(8.5,221,8.5);open.setDeltaMovement(Vec3.ZERO);covered.setPos(12.5,218,12.5);covered.setDeltaMovement(Vec3.ZERO);
            if(MeteorExplosions.pending(level)){workTicks++;return;}
            require(level.getBlockState(center).isAir(),"obsidian removed");
            require(level.getBlockState(center.offset(1,0,0)).isAir(),"water removed");
            require(level.getBlockState(center.offset(2,0,0)).isAir(),"lava removed");
            require(level.getBlockState(center.offset(0,-28,0)).isAir()&&!level.getBlockState(center.offset(0,-29,0)).isAir(),"crater deep center has expected bottom");
            require(open.getHealth()<100&&damageTicks==1,"exposed mob receives exactly one wave hit");
            require(covered.getHealth()==100,"solid sealed shelter blocks wave without raycast");
            require(decorative.isAlive()&&decorative.getHealth()==20,"pressure wave leaves decorative living entities unharmed");
            require(maxChanges>0&&maxChanges<=768,"per-tick destruction budget");require(workTicks>1,"large explosion is split across ticks");
            require(waiting.isRemoved(),"persisted saturated impact retries through real projectile tick");
            require(level.getChunkSource().getChunkNow(62500,0)==null,"unloaded impact terrain is never generated");
            finish(null);
        }catch(Throwable failure){finish(failure);}});
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!finished)finish(new AssertionError("early stop"));});
    }
    private void setup(){
        oldForce=level.getForceLoadedChunks().contains(net.minecraft.world.level.ChunkPos.pack(0,0));level.setChunkForced(0,0,true);level.getChunk(0,0);
        // This fixture occupies an existing empty sky section and restores every written cell.
        for(int x=0;x<16;x++)for(int z=0;z<16;z++)for(int y=216;y<=220;y++)put(new BlockPos(x,y,z),Blocks.STONE.defaultBlockState());
        put(center,Blocks.OBSIDIAN.defaultBlockState());put(center.offset(1,0,0),Blocks.WATER.defaultBlockState());put(center.offset(2,0,0),Blocks.LAVA.defaultBlockState());
        put(center.offset(0,-28,0),Blocks.OBSIDIAN.defaultBlockState());put(center.offset(0,-29,0),Blocks.OBSIDIAN.defaultBlockState());
        for(int x=11;x<=13;x++)for(int z=11;z<=13;z++)for(int y=217;y<=221;y++)put(new BlockPos(x,y,z),(x==12&&z==12&&y>217&&y<221?Blocks.AIR:Blocks.BEDROCK).defaultBlockState());
        open=mob(8.5,221,8.5);covered=mob(12.5,218,12.5);previousHealth=100;
        decorative=EntityTypes.ARMOR_STAND.create(level,EntitySpawnReason.COMMAND);decorative.setPos(4.5,221,4.5);decorative.setNoGravity(true);level.addFreshEntity(decorative);
        // Verify marked legacy meteors are handled, even below the newly raised threshold.
        var old=new HitFireball(level);MeteorExplosions.mark(old);old.setPos(Vec3.atCenterOf(center));old.collide(center);
        require(old.isRemoved()&&open.getHealth()==100&&!MeteorExplosions.pending(level),"real native collision intercept cancels inner-world meteor before explosion damage");
        var ordinary=new LargeFireball(EntityTypes.FIREBALL,level);require(!MeteorExplosions.impact(ordinary,new Vec3(8,225,8)),"ordinary ghast fireballs unchanged");ordinary.discard();
        var legacyData=new net.minecraft.nbt.CompoundTag();legacyData.putInt("ExplosionPower",250);
        var legacy=new LargeFireball(EntityTypes.FIREBALL,level);legacy.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess(),legacyData));
        require(MeteorExplosions.marked(legacy),"unmarked power-250 meteor from previous release migrates during native entity load");legacy.discard();
        for(int distance:new int[]{999,1000,1001}){
            var actor=new ServerPlayer(level.getServer(),level,new GameProfile(UUID.randomUUID(),"GV2Thunder"+distance),ClientInformation.createDefault());
            actor.setPos(distance,220,0);new ProbePackets(actor);level.players().add(actor);actors.add(actor);
        }
        WorldDecay.meteorThunder(level,new Vec3(0,220,0));
        for(int i=0;i<actors.size();i++){
            var packets=((ProbePackets)actors.get(i).connection).sent;
            var sounds=packets.stream().filter(packet->packet instanceof ClientboundSoundPacket).map(packet->(ClientboundSoundPacket)packet).toList();
            require(sounds.size()==(i<=1?1:0),"horizontal thunder recipient radius "+(999+i));
            if(i==0)require(sounds.getFirst().getVolume()==10000&&sounds.getFirst().getSound().value().location().toString().equals("minecraft:entity.lightning_bolt.thunder"),"real thunder event and volume 10000");
        }
        for(var actor:actors)level.players().remove(actor);
        require(MeteorExplosions.enqueue(level,Vec3.atCenterOf(center),123),"queued asynchronous crater");
        for(int i=0;i<3;i++)require(MeteorExplosions.enqueue(level,new Vec3(20000+i*256,250,0),i),"bounded pending crater "+i);
        require(!MeteorExplosions.enqueue(level,new Vec3(22000,250,0),7),"queue refuses fifth job");
        waiting=new LargeFireball(EntityTypes.FIREBALL,level);MeteorExplosions.mark(waiting);
        require(MeteorExplosions.impact(waiting,new Vec3(1_000_000,250,0))&&!waiting.isRemoved(),"saturated meteor stays pending instead of native detonation");
        var saved=net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess());waiting.saveWithoutId(saved);
        var restored=new LargeFireball(EntityTypes.FIREBALL,level);restored.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess(),saved.buildResult()));
        require(MeteorExplosions.marked(restored),"meteor marker survives native save/load");waiting=restored;
        started=true;
    }
    private LivingEntity mob(double x,double y,double z){
        var mob=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);mob.setPos(x,y,z);mob.setNoAi(true);mob.setNoGravity(true);mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);mob.setHealth(100);level.addFreshEntity(mob);return mob;
    }
    private static final class HitFireball extends LargeFireball {
        HitFireball(ServerLevel level){super(EntityTypes.FIREBALL,level);}
        void collide(BlockPos pos){super.onHit(new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(pos),net.minecraft.core.Direction.UP,pos,false));}
    }
    private void put(BlockPos pos,BlockState state){original.putIfAbsent(pos,level.getBlockState(pos));if(state.isAir())filled.remove(pos);else filled.add(pos);level.setBlock(pos,state,2|16);}
    private void require(boolean value,String reason){if(!value)throw new AssertionError(reason);checks.add(reason);}
    private void finish(Throwable failure){
        if(finished)return;finished=true;
        if(failure!=null)failure.printStackTrace();if(open!=null)open.discard();if(covered!=null)covered.discard();if(decorative!=null)decorative.discard();
        if(level!=null){for(var actor:actors){level.players().remove(actor);actor.discard();}for(var entry:original.entrySet())level.setBlock(entry.getKey(),entry.getValue(),2|16);if(!oldForce)level.setChunkForced(0,0,false);}
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("status",failure==null?"PASS":"FAIL","checks",checks,"error",failure==null?"":failure.toString(),"ticks",ticks,"max_changed_per_tick",maxChanges,"work_ticks",workTicks)));}catch(Exception error){throw new RuntimeException(error);}
    }
}
