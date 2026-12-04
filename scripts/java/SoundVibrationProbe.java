package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SculkSensorBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.gameevent.vibrations.VibrationSystem;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import java.nio.file.*;
import java.util.*;

/** Native sensors, sound broadcasts, direct item use, work loops and held flight input. */
public final class SoundVibrationProbe implements ModInitializer {
    static final BlockPos SENSOR=new BlockPos(40,290,8),SOURCE=SENSOR.east(3),WOOL=SENSOR.east(2);
    final Map<BlockPos,BlockState> saved=new LinkedHashMap<>();
    final List<String> checks=new ArrayList<>(),failures=new ArrayList<>();
    List<SoundEvent> sounds;ServerLevel world;ServerPlayer actor;
    boolean forced,ready,done,powered;int phase,age,activations,warmup;
    @Override public void onInitialize(){
        ServerLifecycleEvents.SERVER_STARTED.register(server->{
            world=server.overworld();forced=world.getForceLoadedChunks().contains(ChunkPos.pack(2,0));if(!forced)world.setChunkForced(2,0,true);
            sounds=BuiltInRegistries.SOUND_EVENT.stream().filter(s->s.location().getNamespace().equals(Govnoshevanie2.ID)).toList();
        });
        ServerTickEvents.END_SERVER_TICK.register(server->{
            if(done||world==null||world.getChunkSource().getChunkNow(2,0)==null)return;
            try{
                if(!ready){prepare();ready=true;return;}
                if(warmup++<60)return;
                if(warmup==61){begin(0);return;}
                age++;
                boolean active=world.getBlockState(SENSOR).getValue(BlockStateProperties.POWER)>0;
                if(active&&!powered)activations++;powered=active;
                if(phase==8){
                    if(age==10){
                        actor.setItemSlot(EquipmentSlot.CHEST,new ItemStack(Content.DRAGON_CHESTPLATE));
                        actor.setLastClientInput(new Input(true,false,false,false,true,false,true));actor.setOnGround(false);
                        DragonChestplate.input(actor,true,false);
                    }
                    if(age>=10&&age<90)DragonChestplate.tick(actor);
                    if(age==90){
                        check(activations>=2,"continuous held dragon flight repeatedly activates the sensor");
                        check(((SculkSensorBlockEntity)world.getBlockEntity(SENSOR)).getLastVibrationFrequency()==VibrationSystem.getGameEventFrequency(GameEvent.FLAP),"ongoing flight produces native FLAP frequency after takeoff");
                        DragonChestplate.input(actor,false,true);DragonChestplate.tick(actor);
                    }
                    if(age==130){check(!active,"flight vibrations stop when charge is no longer being spent");begin(9);}
                    return;
                }
                if(age==10)emit();
                if(age==22){
                    boolean expected=phase!=1&&phase!=2&&phase!=3;
                    check(active==expected,label()+": native sensor "+(expected?"activates":"stays silent"));
                    if(phase==11+sounds.size())finish(null);else begin(phase+1);
                }
            }catch(Throwable failure){failure.printStackTrace();finish(failure);}
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{if(!done)finish(new AssertionError("stopped early"));});
    }
    void prepare(){
        for(int x=38;x<=45;x++)for(int y=289;y<=292;y++)for(int z=6;z<=10;z++){
            var p=new BlockPos(x,y,z);if(!world.getBlockState(p).isAir()||world.getBlockEntity(p)!=null)throw new AssertionError("occupied fixture: "+p);
        }
        for(int x=38;x<=45;x++)for(int y=289;y<=292;y++)for(int z=6;z<=10;z++)saved.put(new BlockPos(x,y,z),Blocks.AIR.defaultBlockState());
        for(int x=38;x<=45;x++)for(int z=6;z<=10;z++)world.setBlock(new BlockPos(x,289,z),Blocks.STONE.defaultBlockState(),3);
        actor=new ServerPlayer(world.getServer(),world,new GameProfile(UUID.randomUUID(),"GV2SoundProbe"),ClientInformation.createDefault());
        actor.connection=new net.fabricmc.fabric.impl.event.interaction.FakePlayerPacketListener(actor);
        actor.setGameMode(GameType.SURVIVAL);actor.setPos(SOURCE.getX()+.5,SOURCE.getY()+.5,SOURCE.getZ()+.5);
        check(!sounds.isEmpty(),"enumerated "+sounds.size()+" registered mod sounds");
    }
    void begin(int next){
        actor.stopUsingItem();TelescopeVision.stop(actor,false);
        phase=next;age=0;activations=0;powered=false;
        world.getBlockTicks().clearArea(new BoundingBox(SENSOR));
        world.setBlock(SENSOR,Blocks.AIR.defaultBlockState(),3);
        world.setBlock(SENSOR,(phase==9+sounds.size()?Blocks.CALIBRATED_SCULK_SENSOR:Blocks.SCULK_SENSOR).defaultBlockState(),3);
        world.setBlock(WOOL,phase==1?Blocks.WOOL.white().defaultBlockState():Blocks.AIR.defaultBlockState(),3);
    }
    void emit(){
        switch(phase){
            case 0,1 -> broadcast(Content.RESONATOR_USE,1);
            case 2 -> broadcast(Content.RESONATOR_USE,0);
            case 3 -> broadcast(SoundEvents.ENDER_DRAGON_GROWL,1);
            case 4 -> world.playSeededSound(null,actor,Holder.direct(Content.RONIN_ATTACK),SoundSource.HOSTILE,1,1,4);
            case 5 -> {check(world.players().isEmpty(),"work-loop source is tested without nearby audio recipients");WorkSoundLoop.touch(world,SOURCE,Content.CARTOGRAPHER_LOOP,202,.65F);}
            case 6 -> {actor.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Content.REACTING_SPYGLASS));Content.REACTING_SPYGLASS.use(world,actor,InteractionHand.MAIN_HAND);}
            case 7 -> {SoundVibrations.entity(actor,Content.PHASE_APPEAR);SoundVibrations.entity(actor,Content.PHASE_APPEAR);}
            default -> {
                if(phase==10+sounds.size())ResonantCreeper.blast(world,net.minecraft.world.phys.Vec3.atCenterOf(SOURCE),null);
                else if(phase==11+sounds.size()){
                    world.setBlock(SOURCE,Blocks.HOPPER.defaultBlockState(),3);
                    actor.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Content.HOPPER_ENHANCER));
                    var hit=new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(SOURCE).add(0,.5,0),Direction.UP,SOURCE,false);
                    Content.HOPPER_ENHANCER.useOn(new net.minecraft.world.item.context.UseOnContext(actor,InteractionHand.MAIN_HAND,hit));
                }
                else broadcast(phase==9+sounds.size()?Content.RESONATOR_USE:sounds.get(phase-9),1);
            }
        }
    }
    void broadcast(SoundEvent sound,float volume){world.playSeededSound(null,SOURCE.getX()+.5,SOURCE.getY()+.5,SOURCE.getZ()+.5,Holder.direct(sound),SoundSource.BLOCKS,volume,1,phase);}
    String label(){return switch(phase){case 0->"custom positional broadcast";case 1->"wool occlusion";case 2->"zero-volume custom sound";case 3->"unmodified vanilla sound";case 4->"entity-attached broadcast";case 5->"work loop with zero players";case 6->"actual lifescoper item use";case 7->"recipient-specific entity sound";default->phase==9+sounds.size()?"calibrated sensor":phase==10+sounds.size()?"actual resonant creeper blast":phase==11+sounds.size()?"actual hopper enhancer installation":sounds.get(phase-9).location().toString();};}
    void check(boolean valid,String message){(valid?checks:failures).add(message);}
    void finish(Throwable failure){
        if(done)return;done=true;if(failure!=null)failures.add(failure.toString());
        if(actor!=null){actor.setOnGround(true);DragonChestplate.input(actor,false,true);DragonChestplate.tick(actor);actor.discard();}
        if(world!=null){saved.forEach((p,s)->world.setBlock(p,s,3));if(!forced)world.setChunkForced(2,0,false);}
        try{Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),new Gson().toJson(Map.of("status",failures.isEmpty()?"PASS":"FAIL","checks",checks,"failures",failures)));}catch(Exception error){throw new RuntimeException(error);}
    }
}
