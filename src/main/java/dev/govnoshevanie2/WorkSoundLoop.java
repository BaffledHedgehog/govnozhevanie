package dev.govnoshevanie2;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

import java.util.IdentityHashMap;

/** One continuous voice per audible work sound and player; idle sources stop on the next tick. */
final class WorkSoundLoop {
    record Cycle(SoundEvent start, int startMillis, SoundEvent stop) {}
    private static final IdentityHashMap<ServerLevel, IdentityHashMap<SoundEvent, Group>> WORLDS = new IdentityHashMap<>();
    private WorkSoundLoop() {}
    static void initialize() {
        ServerTickEvents.END_LEVEL_TICK.register(WorkSoundLoop::tick);
        ServerLevelEvents.UNLOAD.register((server, level) -> {
            var groups = WORLDS.remove(level);
            if (groups != null) groups.forEach((sound, group) -> group.players.forEach((player,session) ->
                    stop(player,sound,session,false)));
        });
    }
    static void touch(ServerLevel level, BlockPos position, SoundEvent sound, int period, float volume) {
        touch(level,position,sound,period,volume,null);
    }
    static void touchCycle(ServerLevel level,BlockPos position,SoundEvent sound,int period,float volume,Cycle cycle) {
        touch(level,position,sound,period,volume,cycle);
    }
    private static void touch(ServerLevel level,BlockPos position,SoundEvent sound,int period,float volume,Cycle cycle) {
        var group = WORLDS.computeIfAbsent(level, ignored -> new IdentityHashMap<>())
                .computeIfAbsent(sound, ignored -> new Group());
        var source = group.sources.computeIfAbsent(position.asLong(), ignored -> {
            var created=new Source(position.immutable(),period,volume,cycle,level.getGameTime());
            if(cycle!=null)SoundVibrations.at(level,net.minecraft.world.phys.Vec3.atCenterOf(position),null,cycle.start,volume);
            return created;
        });
        source.lastActive = level.getGameTime();
        if(source.lastActive>=source.nextVibration){
            SoundVibrations.at(level,net.minecraft.world.phys.Vec3.atCenterOf(position),null,sound,volume);
            source.nextVibration=source.lastActive+20;
        }
    }
    private static void tick(ServerLevel level) {
        var groups = WORLDS.get(level);
        if (groups == null) return;
        long now = level.getGameTime();
        long playbackTime = System.nanoTime();
        var iterator = groups.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next(); var group = entry.getValue(); var sound = entry.getKey();
            group.sources.values().removeIf(source -> {
                if(source.lastActive==now)return false;
                if(source.cycle!=null)SoundVibrations.at(level,net.minecraft.world.phys.Vec3.atCenterOf(source.position),null,source.cycle.stop,source.volume);
                return true;
            });
            group.players.entrySet().removeIf(playerEntry -> {
                var player=playerEntry.getKey();
                if (!player.isRemoved() && player.level() == level) return false;
                stop(player,sound,playerEntry.getValue(),false);
                return true;
            });
            for (var player : level.players()) {
                Source closest = null; double distance = 256;
                for (var source : group.sources.values()) {
                    double next = player.distanceToSqr(source.position.getX() + .5, source.position.getY() + .5, source.position.getZ() + .5);
                    if (next < distance) { distance = next; closest = source; }
                }
                if (closest == null) {
                    var ended=group.players.remove(player);
                    if(ended!=null)stop(player,sound,ended,ended.source!=null && ended.source.lastActive!=now
                            && player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(ended.source.position))<256);
                    continue;
                }
                var session = group.players.computeIfAbsent(player, ignored -> new Session());
                if(session.source!=closest && (closest.cycle!=null || session.source!=null && session.source.cycle!=null)) {
                    if(session.source!=null)stop(player,sound,session,session.source.lastActive!=now);
                    session.nextPlay=0;session.introHandled=false;session.loopStarted=false;
                }
                session.source=closest;
                if(closest.cycle!=null && !session.loopStarted) {
                    long ready=closest.startedNanos+closest.cycle.startMillis*1_000_000L-150_000_000L;
                    if(!session.introHandled) {
                        if(closest.startedTick==now) {
                            player.connection.send(new ClientboundStopSoundPacket(closest.cycle.stop.location(),SoundSource.BLOCKS));
                            play(player,closest,closest.cycle.start,level);
                        }
                        session.introHandled=true;
                    }
                    if(playbackTime<ready)continue;
                    session.loopStarted=true;
                }
                if (playbackTime >= session.nextPlay) {
                    play(player,closest,sound,level);
                    // Audio uses real time even when TPS falls. A short overlap covers tick jitter.
                    long duration = closest.period * 50_000_000L;
                    session.nextPlay = playbackTime + duration - Math.min(150_000_000L, duration / 20);
                }
            }
            if (group.sources.isEmpty() && group.players.isEmpty()) iterator.remove();
        }
        if (groups.isEmpty()) WORLDS.remove(level);
    }
    private static void play(ServerPlayer player,Source source,SoundEvent sound,ServerLevel level) {
        var pos=source.position;
        player.connection.send(new ClientboundSoundPacket(Holder.direct(sound),SoundSource.BLOCKS,
                pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5,source.volume,1,level.getRandom().nextLong()));
    }
    private static void stop(ServerPlayer player,SoundEvent loop,Session session,boolean shutdown) {
        player.connection.send(new ClientboundStopSoundPacket(loop.location(),SoundSource.BLOCKS));
        var source=session.source;
        if(source==null || source.cycle==null)return;
        player.connection.send(new ClientboundStopSoundPacket(source.cycle.start.location(),SoundSource.BLOCKS));
        if(shutdown && player.level() instanceof ServerLevel level)play(player,source,source.cycle.stop,level);
    }
    private static final class Group {
        final Long2ObjectOpenHashMap<Source> sources = new Long2ObjectOpenHashMap<>();
        final IdentityHashMap<ServerPlayer, Session> players = new IdentityHashMap<>();
    }
    private static final class Source {
        final BlockPos position; final int period; final float volume;
        final Cycle cycle;final long startedTick,startedNanos=System.nanoTime();
        long lastActive,nextVibration=Long.MIN_VALUE;
        Source(BlockPos position,int period,float volume,Cycle cycle,long startedTick) {
            this.position=position;this.period=period;this.volume=volume;this.cycle=cycle;this.startedTick=startedTick;
        }
    }
    private static final class Session { long nextPlay;Source source;boolean introHandled,loopStarted; }
}
