package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import java.util.*;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantedItemInUse;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.phys.Vec3;
import static dev.govnoshevanie2.NexusAbility.*;

/** Native dispatched casts and their actual recipient packets, not a second FX implementation. */
final class NexusAbilityFeedbackChecks {
    static void run(MinecraftServer server,List<String> checks){
        var level=server.overworld();var data=(ServerLevelData)level.getLevelData();long oldTime=level.getGameTime();
        var actor=ProbeActors.create(level,new GameProfile(new UUID(0,0x7700f1L),"GV2AbilityFX"));
        var packets=new ProbePackets(actor).sent;boolean added=level.players().add(actor);
        try{
            actor.setPos(8,80,8);level.getChunk(0,0);long now=Math.max(1000,oldTime+100);
            data.setGameTime(now);actor.setHealth(10);
            var source=Items.STICK.getDefaultInstance();
            var heal=effect(Kind.HEAL,Target.SELF,Position.SELF_FEET,4);
            var ability=new NexusAbility("use_air",Conditions.ALWAYS,List.of(heal,heal),20);
            source.set(Content.NEXUS_ABILITY,ability);
            NexusAbilityRuntime.fire("use_air",actor,null,actor.position(),source);
            require(actor.getHealth()==18,"typed cast did not execute both native heals");
            require(dust(packets)==8&&sounds(packets)==1,"multi-effect typed cast did not produce exactly one bounded FX cue");
            long firstCount=packets.size();NexusAbilityRuntime.fire("use_air",actor,null,actor.position(),source);
            require(packets.size()==firstCount,"cooldown-blocked cast produced FX");
            actor.setRemainingFireTicks(100);
            var legacy=new NexusEnchantmentEffect(List.of(new NexusEnchantmentEffect.Operation("extinguish",1,20)),1);
            legacy.applyAction(level,actor,actor,actor.position());
            require(actor.getRemainingFireTicks()<=0&&packets.size()==firstCount,"same-tick typed and legacy paths duplicated FX or skipped gameplay");
            data.setGameTime(now+20);packets.clear();
            legacy.apply(level,1,new EnchantedItemInUse(source,EquipmentSlot.MAINHAND,actor),actor,actor.position());
            require(dust(packets)==8&&sounds(packets)==1,"native enchantment program did not receive shared FX");
            data.setGameTime(now+40);packets.clear();
            new NexusEnchantmentEffect(legacy.operations(),0).applyAction(level,actor,actor,actor.position());
            source.set(Content.NEXUS_ABILITY,new NexusAbility("use_air",new Conditions(0,0,1,0,Flag.ANY),List.of(heal),20));
            NexusAbilityRuntime.fire("use_air",actor,null,actor.position(),source);
            require(packets.isEmpty(),"failed chance roll produced presentation packets");
            data.setGameTime(now+60);packets.clear();
            var point=effect(Kind.PARTICLES,Target.POINT,Position.ABOVE,1);
            source.set(Content.NEXUS_ABILITY,new NexusAbility("hit_entity",Conditions.ALWAYS,List.of(point),20));
            NexusAbilityRuntime.fire("hit_entity",actor,actor,actor.position(),source);
            var points=packets.stream().filter(ClientboundLevelParticlesPacket.class::isInstance).map(ClientboundLevelParticlesPacket.class::cast).filter(p->p.particle() instanceof DustParticleOptions).toList();
            require(points.size()==8&&points.stream().allMatch(p->Math.abs(p.y()-(actor.getY()+4))<1.5),"combat point FX lost its actual resolved position");
            data.setGameTime(now+100);packets.clear();
            for(int tick=0;tick<=40;tick++){data.setGameTime(now+100+tick);NexusAbilityFeedback.play(level,actor,actor.position(),17);}
            require(dust(packets)==9*8&&sounds(packets)==3,"per-actor particle/sound intervals did not bound rapid periodic casts");
            data.setGameTime(now+160);packets.clear();
            var colors=new HashSet<String>();var tones=new HashSet<String>();
            for(int variant=0;variant<24;variant++){
                data.setGameTime(now+160+variant*20);packets.clear();NexusAbilityFeedback.play(level,actor,actor.position(),variant);
                for(var packet:packets)if(packet instanceof ClientboundLevelParticlesPacket p&&p.particle() instanceof DustParticleOptions d)
                    colors.add(DustParticleOptions.CODEC.codec().encodeStart(JsonOps.INSTANCE,d).getOrThrow().toString());
                else if(packet instanceof ClientboundSoundPacket p)tones.add(p.getSound().value().location()+"/"+p.getPitch());
            }
            require(colors.size()>=4&&tones.size()>=4,"different ability signatures did not vary native colors and sounds");
            data.setGameTime(now+1000);packets.clear();var unloaded=new Vec3(20000008,80,20000008);
            require(!level.hasChunkAt(net.minecraft.core.BlockPos.containing(unloaded)),"unloaded FX fixture unexpectedly occupied");
            NexusAbilityFeedback.play(level,actor,unloaded,7);
            require(packets.isEmpty()&&!level.hasChunkAt(net.minecraft.core.BlockPos.containing(unloaded)),"cosmetic cue forced an absent chunk");
            actor.setPos(200,80,200);data.setGameTime(now+1020);packets.clear();NexusAbilityFeedback.play(level,actor,new Vec3(8,80,8),8);
            require(packets.isEmpty(),"FX escaped its ordinary 32-block recipient range");
            actor.setPos(8,80,8);
            for(int i=0;i<8&&NexusAbilityJobs.pending(level)>0;i++)NexusAbilityJobs.tick(level);
            require(NexusAbilityJobs.pending(level)==0,"pre-existing bounded fixture jobs did not finish");
            for(var kind:List.of("shards","downspiral","dome")){
                data.setGameTime(now+=1100);packets.clear();
                var high=new NexusEnchantmentEffect(List.of(new NexusEnchantmentEffect.Operation(kind,Float.MAX_VALUE,Integer.MAX_VALUE)),1);
                var low=new NexusEnchantmentEffect(List.of(new NexusEnchantmentEffect.Operation(kind,1,20)),1);
                high.applyAction(level,actor,actor,actor.position());
                require(NexusAbilityJobs.pending(level)==1,"cosmetic cast created more than one bounded job");
                NexusAbilityJobs.tick(level);
                require(NexusAbilityJobs.pending(level)==0,"maximum-power cosmetic job did not complete within one native job tick");
                var nativePoints=packets.stream().filter(ClientboundLevelParticlesPacket.class::isInstance)
                        .map(ClientboundLevelParticlesPacket.class::cast).filter(p->!(p.particle() instanceof DustParticleOptions)&&p.count()==1).toList();
                require(nativePoints.size()==32&&nativePoints.stream().allMatch(p->Math.hypot(p.x()-actor.getX(),p.z()-actor.getZ())<=2.500001&&Math.abs(p.y()-actor.getY())<=2.500001),
                        "maximum-power legacy cosmetic count/radius escaped its bound: "+kind);
                require(NexusArtifacts.quality(NexusArtifacts.forProgram(high,1))==NexusArtifacts.quality(NexusArtifacts.forProgram(low,1)),"cosmetic magnitude changed relic quality: "+kind);
            }
            checks.add("maximum-power legacy shards/downspiral/dome keep native patterns but finish in one job tick at32points/radius2.5 without changing quality");
            quality(checks);
            checks.add("actual typed/manual/combat and native/legacy programs produce varied native FX once per cast; failed chance/cooldown none; particles5t/sound20t and distance/load guards");
        }finally{if(added)level.players().remove(actor);actor.discard();data.setGameTime(oldTime);}
    }
    private static Effect effect(Kind kind,Target target,Position position,double power){return new Effect(new PositionSpec(position,0,0,0,4),new TargetSpec(target,Filter.ANY),new ActionSpec(kind,Identifier.withDefaultNamespace("stone"),new Parameters(power,20,1,1)));}
    private static long dust(List<net.minecraft.network.protocol.Packet<?>> packets){return packets.stream().filter(p->p instanceof ClientboundLevelParticlesPacket particles&&particles.particle() instanceof DustParticleOptions).count();}
    private static long sounds(List<net.minecraft.network.protocol.Packet<?>> packets){return packets.stream().filter(ClientboundSoundPacket.class::isInstance).count();}
    private static void quality(List<String> checks){
        var stack=Items.STICK.getDefaultInstance();var heal=effect(Kind.HEAL,Target.SELF,Position.SELF_FEET,4);
        var before=new NexusAbility("use_air",Conditions.ALWAYS,List.of(heal),20);
        var after=new NexusAbility("use_air",Conditions.ALWAYS,List.of(heal,effect(Kind.PARTICLES,Target.POINT,Position.SELF_FEET,1000000),effect(Kind.SOUND,Target.POINT,Position.SELF_FEET,1000000)),20);
        require(NexusAbilityMetrics.utility(before,stack)==NexusAbilityMetrics.utility(after,stack),"cosmetic actions increased typed ability utility");
        stack.set(Content.NEXUS_ABILITY,before);double quality=NexusRelicAppraisal.quality(stack,0);stack.set(Content.NEXUS_ABILITY,after);
        require(quality==NexusRelicAppraisal.quality(stack,0),"cosmetic actions increased relic quality");
        var useful=new NexusEnchantmentEffect(List.of(new NexusEnchantmentEffect.Operation("heal",4,20)),1);
        var decorated=new NexusEnchantmentEffect(List.of(new NexusEnchantmentEffect.Operation("heal",4,20),new NexusEnchantmentEffect.Operation("stars",1000000,2000000),new NexusEnchantmentEffect.Operation("chord",1000000,2000000)),1);
        require(NexusArtifacts.quality(NexusArtifacts.forProgram(useful,1))==NexusArtifacts.quality(NexusArtifacts.forProgram(decorated,1)),"legacy cosmetic operations increased relic quality");
        require(NexusEnchantmentLore.program(decorated,1).stream().noneMatch(row->NexusRelicLore.key(row).equals(NexusEnchantmentLore.PREFIX+"cosmetic")),"cosmetic no-bonus row is still emitted");
        checks.add("typed SOUND/PARTICLES and legacy cosmetic decoration leave utility/quality exactly unchanged and emit no cosmetic bonus lore");
    }
    private static void require(boolean good,String message){if(!good)throw new AssertionError(message);}
}
