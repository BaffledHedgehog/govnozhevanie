package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/** Already emitted attacks belong to their world, independently of their caster's target or lifetime. */
final class WorldAttacks {
    interface Effect extends AutoCloseable {
        boolean tick();
        @Override void close();
    }
    private record Entry(Effect effect, long started) {}
    private static final IdentityHashMap<ServerLevel, ArrayList<Entry>> ACTIVE = new IdentityHashMap<>();
    private WorldAttacks() {}

    static void add(ServerLevel level, Effect effect) {
        ACTIVE.computeIfAbsent(level, ignored -> new ArrayList<>()).add(new Entry(effect, level.getGameTime()));
    }

    /** Read-only snapshot for console-only native lifecycle diagnostics. */
    static List<Effect> active(ServerLevel level) {
        var effects = ACTIVE.get(level);
        return effects == null ? List.of() : effects.stream().map(Entry::effect).toList();
    }

    static void initialize() {
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            var effects = ACTIVE.get(level);
            if (effects == null) return;
            for (int i = effects.size() - 1; i >= 0; i--) {
                Entry entry = effects.get(i);
                // Emitters run both during entity ticks and at END_LEVEL_TICK. Never age
                // a new attack on its creation tick, or change its timer with callback order.
                if (entry.started < level.getGameTime() && entry.effect.tick()) effects.remove(i).effect.close();
            }
            if (effects.isEmpty()) ACTIVE.remove(level);
        });
        ServerLevelEvents.UNLOAD.register((server, level) -> close(level));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            for (var level : List.copyOf(ACTIVE.keySet())) if (level.getServer() == server) close(level);
        });
    }

    private static void close(ServerLevel level) {
        var effects = ACTIVE.remove(level);
        if (effects != null) effects.forEach(entry -> entry.effect.close());
    }
}
