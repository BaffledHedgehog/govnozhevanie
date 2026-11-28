package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ChunkAttachment;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Brightness;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.IdentityHashMap;
import java.util.PriorityQueue;

/** One event-updated virtual display per working core; only expiry deadlines need a ticker. */
final class MinerLaser {
    private static final IdentityHashMap<ServerLevel, PriorityQueue<Expiry>> EXPIRIES = new IdentityHashMap<>();
    private record Expiry(long tick, MinerLaser beam) implements Comparable<Expiry> {
        @Override public int compareTo(Expiry other) { return Long.compare(tick, other.tick); }
    }
    private final ServerLevel level;
    private final Vec3 origin;
    private final ElementHolder holder = new ElementHolder();
    private final ItemDisplayElement display = new ItemDisplayElement(new ItemStack(Content.MINER_LASER));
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
                else queue.add(new Expiry(beam.expires, beam));
            }
            if (queue.isEmpty()) EXPIRIES.remove(level);
        });
        ServerLevelEvents.UNLOAD.register((server, level) -> {
            var queue = EXPIRIES.remove(level);
            if (queue != null) for (var expiry : queue) expiry.beam.destroy();
        });
    }

    MinerLaser(ServerLevel level, BlockPos core) {
        this.level = level;
        origin = Vec3.atCenterOf(core);
        display.setItemDisplayContext(ItemDisplayContext.NONE);
        display.setBrightness(Brightness.FULL_BRIGHT);
        display.setShadowRadius(0);
        display.setShadowStrength(0);
        display.setGlowing(true);
        display.setGlowColorOverride(0x13EC81);
        // Native display bounds grow upward from its position; this ray extends downward.
        display.setDisplaySize(0, 0);
        display.setViewRange(Math.max(1F, (level.getHeight() + 16F) / 64F));
        holder.addElement(display);
        expires = level.getGameTime() + 6;
        EXPIRIES.computeIfAbsent(level, ignored -> new PriorityQueue<>()).add(new Expiry(expires, this));
        // Set the initial geometry before the holder is spawned to its first viewers.
    }

    void target(BlockPos target) {
        expires = level.getGameTime() + 6;
        long next = target.asLong();
        if (endpoint == next) return;
        boolean first = endpoint == Long.MIN_VALUE;
        endpoint = next;
        Vec3 delta = Vec3.atCenterOf(target).subtract(origin);
        float length = (float) delta.length();
        var unit = delta.scale(1 / length);
        display.setInterpolationDuration(first ? 0 : 5);
        display.setLeftRotation(new Quaternionf().rotationTo(0, 0, 1, (float)unit.x, (float)unit.y, (float)unit.z));
        display.setScale(new Vector3f(.4F, .4F, 2 * length));
        display.startInterpolation();
        if (first) ChunkAttachment.of(holder, level, origin);
        else holder.tick();
    }

    boolean isAlive() { return alive; }
    void destroy() { if (alive) { alive = false; holder.destroy(); } }
}
