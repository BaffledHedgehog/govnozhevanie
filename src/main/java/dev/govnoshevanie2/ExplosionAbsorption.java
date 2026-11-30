package dev.govnoshevanie2;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.server.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SculkShriekerBlockEntity;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Explosion-local native BE lookup; only short-lived, watched rays run on ordinary ticks. */
public final class ExplosionAbsorption {
    private static final IdentityHashMap<ServerLevel, Long2ObjectOpenHashMap<List<Ray>>> WORLDS = new IdentityHashMap<>();
    private ExplosionAbsorption() {}
    public static void initialize() {
        ServerTickEvents.END_LEVEL_TICK.register(ExplosionAbsorption::tick);
        ServerLevelEvents.UNLOAD.register((server, level) -> {
            var sources = WORLDS.remove(level);if (sources != null) for (var group : sources.values()) for (var ray : group) ray.close();
        });
    }
    public static void capture(ServerLevel level, Vec3 center, float strength) {
        if (!Float.isFinite(strength) || strength <= 0) return;
        int firstX = (int)Math.floor(center.x - 10) >> 4, lastX = (int)Math.floor(center.x + 10) >> 4;
        int firstZ = (int)Math.floor(center.z - 10) >> 4, lastZ = (int)Math.floor(center.z + 10) >> 4;
        for (int x = firstX; x <= lastX; x++) for (int z = firstZ; z <= lastZ; z++) {
            var chunk = level.getChunkSource().getChunkNow(x, z);if (chunk == null) continue;
            for (var entity : chunk.getBlockEntities().values()) {
                if (!(entity instanceof SculkShriekerBlockEntity)) continue;
                var pos = entity.getBlockPos();var state = entity.getBlockState();
                if (!state.is(Blocks.SCULK_SHRIEKER)
                        || Vec3.atCenterOf(pos).distanceToSqr(center) > 100 || !CopperNetworks.absorbExplosion(level, pos, strength)) continue;
                var sources = WORLDS.computeIfAbsent(level, ignored -> new Long2ObjectOpenHashMap<>());
                var rays = sources.computeIfAbsent(pos.asLong(), ignored -> new ArrayList<>());
                long now = level.getGameTime();Ray chosen = null;
                rays.removeIf(ray -> { if (ray.until > now) return false;ray.close();return true; });
                for (var ray : rays) if (ray.until > now && ray.end.distanceToSqr(center) <= 2.25) { chosen = ray;break; }
                if (chosen == null) {
                    // A TNT burst may supply energy many times; visual memory stays bounded per source.
                    if (rays.size() == 64) rays.removeFirst().close();
                    chosen = new Ray(Vec3.atCenterOf(pos), center);rays.add(chosen);
                }
                chosen.end = center;chosen.until = now + 20;chosen.streak = Math.min(20, chosen.streak + 1);
                chosen.update(level);
            }
        }
    }
    private static void tick(ServerLevel level) {
        var sources = WORLDS.get(level);if (sources == null) return;
        var iterator = sources.values().iterator();
        while (iterator.hasNext()) {
            var rays = iterator.next();var beams = rays.iterator();
            while (beams.hasNext()) {
                var ray = beams.next();
                if (level.getGameTime() >= ray.until) { ray.close();beams.remove(); }else ray.update(level);
            }
            if (rays.isEmpty()) iterator.remove();
        }
        if (sources.isEmpty()) WORLDS.remove(level);
    }
    private static final class Ray {
        final Vec3 start;Vec3 end;long until;int streak;
        final IdentityHashMap<ServerPlayer, WorldBeam> views = new IdentityHashMap<>();
        Ray(Vec3 start, Vec3 end) { this.start = start;this.end = end; }
        void update(ServerLevel level) {
            var iterator = views.entrySet().iterator();
            while (iterator.hasNext()) { var view = iterator.next();if (view.getKey().isRemoved() || view.getKey().level() != level
                    || !WorldBeam.inRange(view.getKey(), start, end)) { view.getValue().close();iterator.remove(); } }
            float mix = (streak - 1) / 19f, width = .06f + .64f * mix;
            int red = Math.round(27 + (255 - 27) * mix), green = Math.round(62 + (138 - 62) * mix), blue = Math.round(104 + (32 - 104) * mix);
            for (var player : level.players()) if (WorldBeam.inRange(player, start, end)) {
                var beam = views.computeIfAbsent(player, p -> new WorldBeam(p, Govnoshevanie2.id("explosion_laser")));
                beam.style(width * 8, red << 16 | green << 8 | blue);beam.update(start, end);
            }
        }
        void close() { views.values().forEach(WorldBeam::close);views.clear(); }
    }
}
