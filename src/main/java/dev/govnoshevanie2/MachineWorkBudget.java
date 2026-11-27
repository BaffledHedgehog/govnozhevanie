package dev.govnoshevanie2;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

/** Shared main-thread allowance: returning machines cannot replay an hour in one server tick. */
public final class MachineWorkBudget {
    private static MinecraftServer owner;
    private static int tick, remaining;
    private MachineWorkBudget() {}
    public static int claim(ServerLevel level, int desired) {
        var server = level.getServer();
        if (owner != server || tick != server.getTickCount()) {
            owner = server;
            tick = server.getTickCount();
            remaining = 2048;
        }
        int granted = Math.min(remaining, desired);
        remaining -= granted;
        return granted;
    }
}
