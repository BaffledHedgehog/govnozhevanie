package dev.govnoshevanie2;

import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.server.level.ServerPlayer;

/** Advancement hooks for milestones that have no matching vanilla trigger. */
public final class NexusAdvancements {
    private static final String FIRST_ENTRY = "recipe_catalog/nexus_first_entry";
    private static final String FIRST_ENTRY_CRITERION = "entered_nexus";

    private NexusAdvancements() {}

    /** Call immediately after a successful player teleport into any Nexus dimension. */
    public static void awardFirstEntry(ServerPlayer player) {
        if (player == null || !NexusProfile.isNexus(player.level().dimension())) return;
        AdvancementHolder advancement = player.level().getServer().getAdvancements()
                .get(Govnoshevanie2.id(FIRST_ENTRY));
        if (advancement == null || player.getAdvancements().getOrStartProgress(advancement).isDone()) return;
        player.getAdvancements().award(advancement, FIRST_ENTRY_CRITERION);
    }
}
