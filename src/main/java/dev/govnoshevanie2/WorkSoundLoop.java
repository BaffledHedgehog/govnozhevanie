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
    private static final IdentityHashMap<ServerLevel, IdentityHashMap<SoundEvent, Group>> WORLDS = new IdentityHashMap<>();
    private WorkSoundLoop() {}
    static void initialize() {
        ServerTickEvents.END_LEVEL_TICK.register(WorkSoundLoop::tick);
        ServerLevelEvents.UNLOAD.register((server, level) -> {
            var groups = WORLDS.remove(level);
            if (groups != null) groups.forEach((sound, group) -> group.players.keySet().forEach(player ->
                    player.connection.send(new ClientboundStopSoundPacket(sound.location(), SoundSource.BLOCKS))));
        });
    }
    static void touch(ServerLevel level, BlockPos position, SoundEvent sound, int period, float volume) {
        var group = WORLDS.computeIfAbsent(level, ignored -> new IdentityHashMap<>())
                .computeIfAbsent(sound, ignored -> new Group());
        var source = group.sources.computeIfAbsent(position.asLong(), ignored -> new Source(position.immutable(), period, volume));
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
            group.sources.values().removeIf(source -> source.lastActive != now);
            group.players.keySet().removeIf(player -> {
                if (!player.isRemoved() && player.level() == level) return false;
                player.connection.send(new ClientboundStopSoundPacket(sound.location(), SoundSource.BLOCKS));
                return true;
            });
            for (var player : level.players()) {
                Source closest = null; double distance = 256;
                for (var source : group.sources.values()) {
                    double next = player.distanceToSqr(source.position.getX() + .5, source.position.getY() + .5, source.position.getZ() + .5);
                    if (next < distance) { distance = next; closest = source; }
                }
                if (closest == null) {
                    if (group.players.remove(player) != null)
                        player.connection.send(new ClientboundStopSoundPacket(sound.location(), SoundSource.BLOCKS));
                    continue;
                }
                var session = group.players.computeIfAbsent(player, ignored -> new Session());
                if (playbackTime >= session.nextPlay) {
                    var pos = closest.position;
                    player.connection.send(new ClientboundSoundPacket(Holder.direct(sound), SoundSource.BLOCKS,
                            pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5, closest.volume, 1, level.getRandom().nextLong()));
                    // Audio uses real time even when TPS falls. A short overlap covers tick jitter.
                    long duration = closest.period * 50_000_000L;
                    session.nextPlay = playbackTime + duration - Math.min(150_000_000L, duration / 20);
                }
            }
            if (group.sources.isEmpty() && group.players.isEmpty()) iterator.remove();
        }
        if (groups.isEmpty()) WORLDS.remove(level);
    }
    private static final class Group {
        final Long2ObjectOpenHashMap<Source> sources = new Long2ObjectOpenHashMap<>();
        final IdentityHashMap<ServerPlayer, Session> players = new IdentityHashMap<>();
    }
    private static final class Source {
        final BlockPos position; final int period; final float volume;
        long lastActive,nextVibration=Long.MIN_VALUE;
        Source(BlockPos position, int period, float volume) { this.position = position; this.period = period; this.volume = volume; }
    }
    private static final class Session { long nextPlay; }
}
