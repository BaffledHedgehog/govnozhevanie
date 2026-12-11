package dev.govnoshevanie2;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

/** Bounded console-probe trace for native phantom-mine input. */
public final class PhantomInputTrace {
    private static final String[] EVENTS = new String[32];
    private static int next, size;
    private static final java.util.List<String> firstActions = new java.util.ArrayList<>();
    private static long lastPunchTick = Long.MIN_VALUE;
    private static boolean lastMining;

    private PhantomInputTrace() {}

    public static void reset() {
        java.util.Arrays.fill(EVENTS, null);
        next = 0;
        size = 0;
        firstActions.clear();
        lastPunchTick = Long.MIN_VALUE;
        lastMining = false;
    }

    public static void punch(ServerPlayer player) {
        long tick = player.level().getGameTime();
        if (tick - lastPunchTick >= 5 || lastPunchTick == Long.MIN_VALUE) {
            lastPunchTick = tick;
            add("PUNCH", player, "", null);
        }
    }

    public static void action(ServerPlayer player, String action, BlockPos pos) {
        add("ACTION", player, action, pos);
        if(firstActions.size()<16) firstActions.add(EVENTS[(next-1)&31]);
    }

    public static void tick(ServerPlayer player) {
        boolean mining = PhantomMining.isMining(player);
        long tick = player.level().getGameTime();
        if (mining != lastMining || Math.floorMod(tick, 5) == 0) {
            add("TICK", player, "", null);
            lastMining = mining;
        }
    }

    private static void add(String kind, ServerPlayer player, String action, BlockPos pos) {
        EVENTS[next] = "t=" + player.level().getGameTime() + " " + kind
                + (action.isEmpty() ? "" : " " + action)
                + (pos == null ? "" : " pos=" + pos)
                + " mining=" + PhantomMining.isMining(player)
                + " eye=" + player.getEyePosition() + " look=" + player.getLookAngle();
        next = (next + 1) & 31;
        size = Math.min(size + 1, EVENTS.length);
    }

    public static String dump() {
        var result = new StringBuilder("[");
        for (int i = 0; i < size; i++) {
            if (i > 0) result.append(" | ");
            result.append(EVENTS[(next - size + i) & 31]);
        }
        return "firstActions="+firstActions+" recent="+result.append(']');
    }
}
