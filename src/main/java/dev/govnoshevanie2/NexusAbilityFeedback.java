package dev.govnoshevanie2;

import java.util.WeakHashMap;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** Presentation only: no gameplay random draws, world changes or quality contribution. */
final class NexusAbilityFeedback {
    private static final WeakHashMap<LivingEntity,Last> RECENT=new WeakHashMap<>();
    private static final int[] COLORS={0x73F5FF,0xCC83FF,0xFFCE68,0x84FFAA,0xFF82B7,0x82A8FF,0xF5FF83,0xFFFFFF};
    private static final class Last {long particles=Long.MIN_VALUE,sound=Long.MIN_VALUE;}
    private NexusAbilityFeedback() {}
    static void initialize(){ServerLifecycleEvents.SERVER_STOPPED.register(server->RECENT.clear());}
    static long signature(NexusAbility ability){
        long seed=ability.trigger().hashCode();
        for(var effect:ability.effects()){
            var action=effect.action();
            seed=31*seed+action.kind().ordinal();seed=31*seed+action.registryId().hashCode();
            seed=31*seed+action.parameters().hashCode();seed=31*seed+effect.position().mode().ordinal();
        }
        return seed;
    }
    /** A multi-effect or deferred cast produces one cue at its first resolved destination. */
    static Consumer<Vec3> cast(ServerLevel level,LivingEntity actor,long signature){
        return new Consumer<>() {
            private boolean resolved;
            public void accept(Vec3 at){if(!resolved){resolved=true;play(level,actor,at,signature);}}
        };
    }
    private static boolean ready(long now,long previous,int interval){return previous==Long.MIN_VALUE||now<previous||now-previous>=interval;}
    static void play(ServerLevel level,LivingEntity actor,Vec3 at,long signature){
        if(actor==null||actor.isRemoved()||actor.level()!=level||at==null
                ||!Double.isFinite(at.x)||!Double.isFinite(at.y)||!Double.isFinite(at.z)
                ||!level.hasChunkAt(BlockPos.containing(at))||level.players().isEmpty())return;
        long now=level.getGameTime();var last=RECENT.computeIfAbsent(actor,ignored->new Last());
        long mixed=signature^(signature>>>33);mixed*=0xff51afd7ed558ccdL;mixed^=mixed>>>33;
        int variant=(int)Math.floorMod(mixed,24L);
        if(ready(now,last.particles,5)){
            last.particles=now;
            var dust=new DustParticleOptions(COLORS[variant%COLORS.length],.7f);
            double radius=.45+.1*(variant%4),phase=(mixed&1023)*Math.PI/512+now*.07;
            for(int i=0;i<8;i++){
                double angle=phase+i*Math.PI/4;
                double r=variant%3==2&&i%2==1?radius*.4:radius;
                double x=Math.cos(angle)*r,z=Math.sin(angle)*r;
                double y=switch(variant%4){case 0->.15;case 1->.1+i*.11;case 2->.2+Math.sin(angle*2)*.3;default->.2+Math.cos(angle)*radius;};
                level.sendParticles(dust,at.x+x,at.y+y,at.z+z,1,0,0,0,0);
            }
            var spark=switch(variant%4){case 0->ParticleTypes.ENCHANT;case 1->ParticleTypes.END_ROD;case 2->ParticleTypes.ELECTRIC_SPARK;default->ParticleTypes.FIREWORK;};
            level.sendParticles(spark,at.x,at.y+.25,at.z,4,.2,.2,.2,.025);
        }
        if(ready(now,last.sound,20)){
            last.sound=now;
            var sound=switch(variant%4){case 0->SoundEvents.AMETHYST_BLOCK_CHIME;case 1->SoundEvents.ENCHANTMENT_TABLE_USE;case 2->SoundEvents.BEACON_POWER_SELECT;default->SoundEvents.CHORUS_FLOWER_GROW;};
            float pitch=.75f+(variant%8)*.1f;
            var packet=new ClientboundSoundPacket(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound),SoundSource.PLAYERS,at.x,at.y,at.z,.35f,pitch,mixed^now);
            for(var viewer:level.players())if(viewer.connection!=null&&viewer.position().distanceToSqr(at)<=32*32)viewer.connection.send(packet);
        }
    }
}
