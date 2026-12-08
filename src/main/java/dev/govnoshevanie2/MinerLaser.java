package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.IdentityHashMap;
import java.util.PriorityQueue;
import java.util.HashMap;

/** Private camera-facing rays; only expiry deadlines need a ticker. */
final class MinerLaser {
    private static final IdentityHashMap<ServerLevel, PriorityQueue<Expiry>> EXPIRIES = new IdentityHashMap<>();
    private record Expiry(long tick, MinerLaser beam) implements Comparable<Expiry> {
        @Override public int compareTo(Expiry other) { return Long.compare(tick, other.tick); }
    }
    private final ServerLevel level;
    private final Vec3 origin;
    private final net.minecraft.resources.Identifier beamModel;
    private final java.util.Map<net.minecraft.server.level.ServerPlayer,WorldBeam> views=new HashMap<>();
    private Vec3 destination;
    private long endpoint = Long.MIN_VALUE, expires;
    private boolean alive = true;

    static void initialize() {
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            var queue = EXPIRIES.get(level);
            if (queue == null) return;
            long now = level.getGameTime();
            while (!queue.isEmpty() && queue.peek().tick <= now) {
                var beam = queue.poll().beam;
                if (!beam.alive) continue;
                if (beam.expires <= now) beam.destroy();
                else {beam.updateViews();queue.add(new Expiry(beam.expires, beam));}
            }
            if (queue.isEmpty()) EXPIRIES.remove(level);
        });
        ServerLevelEvents.UNLOAD.register((server, level) -> {
            var queue = EXPIRIES.remove(level);
            if (queue != null) for (var expiry : queue) expiry.beam.destroy();
        });
    }

    MinerLaser(ServerLevel level, BlockPos core) {
        this(level, core, Govnoshevanie2.id("miner_laser"));
    }

    MinerLaser(ServerLevel level, BlockPos core, net.minecraft.resources.Identifier beamModel) {
        this.level = level;
        origin = Vec3.atCenterOf(core);
        this.beamModel = beamModel;
        expires = level.getGameTime() + 6;
        EXPIRIES.computeIfAbsent(level, ignored -> new PriorityQueue<>()).add(new Expiry(expires, this));
        // Set the initial geometry before the holder is spawned to its first viewers.
    }

    void target(BlockPos target) {
        expires = level.getGameTime() + 6;
        long next = target.asLong();
        if (endpoint == next) return;
        endpoint = next;
        destination=Vec3.atCenterOf(target);
        updateViews();
    }

    private void updateViews(){
        if(destination==null)return;
        views.entrySet().removeIf(entry->{var player=entry.getKey();if(player.isRemoved()||player.level()!=level
                ||!WorldBeam.inRange(player,origin,destination)){entry.getValue().close();return true;}return false;});
        for(var player:level.players())if(player.connection.hasClientLoaded()&&WorldBeam.inRange(player,origin,destination))
            views.computeIfAbsent(player,p->new WorldBeam(p,beamModel)).update(origin,destination);
    }

    boolean isAlive() { return alive; }
    void destroy() { if (alive) { alive = false; views.values().forEach(WorldBeam::close);views.clear(); } }
}
