package dev.govnoshevanie2;

import net.minecraft.server.level.ServerPlayer;

/** Keeps legacy portal-trip metadata without restricting entry onto the Nether roof. */
public final class NetherRoofSafety {
    private NetherRoofSafety() {}

    /** Roof entry never starts a landing search, acquires chunk tickets or teleports players. */
    public static void check(ServerPlayer player) {
        if (player.isAlive()) NetherRoofAccess.allow(player);
    }
}
