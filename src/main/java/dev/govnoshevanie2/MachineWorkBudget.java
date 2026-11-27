package dev.govnoshevanie2;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

/** Shared main-thread allowance: returning machines cannot replay an hour in one server tick. */
public final class MachineWorkBudget {
    private static MinecraftServer owner;
    private static int tick, remaining, visualRemaining;
    private MachineWorkBudget() {}
    private static void refresh(ServerLevel level) {
        var server = level.getServer();
        if (owner != server || tick != server.getTickCount()) {
            owner = server;
            tick = server.getTickCount();
            remaining = 2048;
            visualRemaining = 512;
        }
    }
    public static int claim(ServerLevel level, int desired) {
        refresh(level);
        int granted = Math.min(remaining, desired);
        remaining -= granted;
        return granted;
    }
    static boolean claimVisual(ServerLevel level) {
        refresh(level);
        if (visualRemaining == 0) return false;
        visualRemaining--;
        return true;
    }
}
