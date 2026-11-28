package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.world.entity.player.Player;

/** XP prices have the value of a level reached from zero, independent of the buyer's level. */
public final class AnvilExperience {
    private AnvilExperience() {}

    public interface Menu {
        long experiencePrice();
        void updateExperiencePrice();
    }

    public static void initialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (var player : server.getPlayerList().getPlayers())
                if (player.containerMenu instanceof Menu menu) menu.updateExperiencePrice();
        });
    }

    public static long pointsAtLevel(int level) {
        long l = Math.max(0, level);
        if (l <= 15) return l * l + 6 * l;
        if (l <= 30) return (5 * l * l - 81 * l + 720) / 2;
        if (l > 1_000_000_000L) return Long.MAX_VALUE;
        return (9 * l * l - 325 * l + 4440) / 2;
    }

    public static double available(Player player) {
        return pointsAtLevel(player.experienceLevel)
                + (double) player.experienceProgress * player.getXpNeededForNextLevel();
    }

    public static boolean canPay(Player player, long price) {
        return player.hasInfiniteMaterials() || available(player) + 0.0001 >= price;
    }

    public static void pay(Player player, long price) {
        if (player.hasInfiniteMaterials() || price == 0) return;
        if (price <= Integer.MAX_VALUE) {
            player.giveExperiencePoints(-(int) price);
            return;
        }
        // Administrative high-level items must not require billions of repeated API calls.
        double remaining = Math.max(0, available(player) - price);
        int low = 0, high = player.experienceLevel;
        while (low < high) {
            int mid = (int) (((long) low + high + 1) / 2);
            if (pointsAtLevel(mid) <= remaining) low = mid;
            else high = mid - 1;
        }
        player.experienceLevel = low;
        player.experienceProgress = (float) Math.clamp(
                (remaining - pointsAtLevel(low)) / player.getXpNeededForNextLevel(), 0, .9999999);
        player.totalExperience = 0;
        player.giveExperiencePoints(0);
    }
}
