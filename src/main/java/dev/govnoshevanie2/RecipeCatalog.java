package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.crafting.Recipe;
import java.util.*;

/** Display-only recipe progress; native unlock advancements remain authoritative. */
public final class RecipeCatalog {
    private static final String PREFIX = "recipe_catalog/";
    private static final Map<MinecraftServer, State> SERVERS = new IdentityHashMap<>();
    private record Entry(AdvancementHolder advancement, ResourceKey<Recipe<?>> recipe) {}
    private static final class State {
        List<Entry> entries = List.of();
        final LinkedHashMap<UUID, Integer> pending = new LinkedHashMap<>();
        void reload(MinecraftServer server) {
            entries = server.getAdvancements().getAllAdvancements().stream()
                    .filter(holder -> isCatalog(holder) && !holder.id().getPath().equals(PREFIX + "root"))
                    .map(holder -> new Entry(holder, ResourceKey.create(Registries.RECIPE,
                            Govnoshevanie2.id(holder.id().getPath().substring(PREFIX.length())))))
                    .sorted(Comparator.comparing(entry -> entry.advancement.id().toString())).toList();
        }
    }
    private RecipeCatalog() {}
    public static boolean isCatalog(AdvancementNode node) { return isCatalog(node.holder()); }
    private static boolean isCatalog(AdvancementHolder holder) {
        return holder.id().getNamespace().equals(Govnoshevanie2.ID) && holder.id().getPath().startsWith(PREFIX);
    }
    public static void initialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {var state = new State(); state.reload(server); SERVERS.put(server, state);});
        ServerLifecycleEvents.SERVER_STOPPED.register(SERVERS::remove);
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resources, success) -> {
            if (!success) return;
            var state = SERVERS.get(server);
            if (state == null) return;
            state.reload(server);
            for (var player : server.getPlayerList().getPlayers()) queue(player);
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> queue(handler.player));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            var state = SERVERS.get(server); if (state != null) state.pending.remove(handler.player.getUUID());
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            var state = SERVERS.get(server); if (state == null || state.pending.isEmpty()) return;
            int budget = 256;
            var iterator = state.pending.entrySet().iterator();
            while (budget > 0 && iterator.hasNext()) {
                var task = iterator.next(); var player = server.getPlayerList().getPlayer(task.getKey());
                if (player == null) {iterator.remove(); continue;}
                int index = task.getValue();
                while (index < state.entries.size() && budget-- > 0) {
                    var entry = state.entries.get(index++);
                    if (player.getRecipeBook().contains(entry.recipe)
                            && !player.getAdvancements().getOrStartProgress(entry.advancement).isDone())
                        player.getAdvancements().award(entry.advancement, "learned");
                }
                if (index == state.entries.size()) iterator.remove(); else task.setValue(index);
            }
        });
    }
    /** One bounded pass on login/reload, including recipes learned before this tab existed. */
    static void queue(ServerPlayer player) {
        var state = SERVERS.get(player.level().getServer());
        if (state != null) state.pending.put(player.getUUID(), 0);
    }
}
