package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.item.PolymerItem;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.protocol.game.ClientboundRecipeBookAddPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.StackedItemContents;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerListener;
import net.minecraft.world.inventory.RecipeBookMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.display.RecipeDisplayEntry;
import net.minecraft.world.item.crafting.display.RecipeDisplayId;

import java.util.*;

/** Vanilla recipe-book requirements contain item holders, so custom stacks need server availability. */
public final class RecipeBookCraftability {
    private static final int UPDATES_PER_TICK = 64;
    private static final Map<ServerPlayer, State> PLAYERS = new IdentityHashMap<>();
    private static final Map<Recipe<?>, Boolean> AFFECTED = new IdentityHashMap<>();
    private static final class State {
        RecipeManager manager;
        final Map<RecipeDisplayId, Boolean> sent = new LinkedHashMap<>();
        final LinkedHashSet<RecipeDisplayId> pending = new LinkedHashSet<>();
        boolean dirty = true;
        List<ItemStack> sources = List.of();
        State(RecipeManager manager) { this.manager = manager; }
    }
    private RecipeBookCraftability() {}

    public static void initialize() {
        ServerTickEvents.END_SERVER_TICK.register(RecipeBookCraftability::tick);
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> PLAYERS.remove(handler.player));
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resources, success) -> {
            if (success) {
                AFFECTED.clear();
                // Native reload may already have sent the new recipe book before this event.
                PLAYERS.entrySet().removeIf(entry -> entry.getKey().level().getServer() == server
                        && entry.getValue().manager != server.getRecipeManager());
                PLAYERS.forEach((player, state) -> {
                    if (player.level().getServer() == server) state.dirty = true;
                });
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> { PLAYERS.clear(); AFFECTED.clear(); });
    }

    public static void watch(ServerPlayer player, AbstractContainerMenu menu) {
        menu.addSlotListener(new ContainerListener() {
            @Override public void slotChanged(AbstractContainerMenu changed, int slot, ItemStack stack) {
                dirty(player);
            }
            @Override public void dataChanged(AbstractContainerMenu changed, int id, int value) {}
        });
        dirty(player);
    }

    public static void dirty(ServerPlayer player) {
        var state = PLAYERS.get(player);
        if (state != null) state.dirty = true;
    }

    private static State state(ServerPlayer player) {
        var manager = player.level().getServer().getRecipeManager();
        var state = PLAYERS.get(player);
        if (state == null || state.manager != manager) {
            state = new State(manager);
            PLAYERS.put(player, state);
        }
        return state;
    }

    public static ClientboundRecipeBookAddPacket forPlayer(ServerPlayer player, ClientboundRecipeBookAddPacket packet) {
        var state = state(player);
        if (packet.replace()) { state.sent.clear(); state.pending.clear(); }
        List<ItemStack> sources = null;
        var entries = new ArrayList<ClientboundRecipeBookAddPacket.Entry>(packet.entries().size());
        boolean changed = false;
        for (var entry : packet.entries()) {
            var info = state.manager.getRecipeFromDisplay(entry.contents().id());
            if (info == null || !affected(info.parent().value())) { entries.add(entry); continue; }
            if (sources == null) sources = sources(player);
            boolean available = canCraft(info.parent().value(), sources);
            state.sent.put(entry.contents().id(), available);
            entries.add(new ClientboundRecipeBookAddPacket.Entry(requirements(entry.contents(), available), entry.flags()));
            changed = true;
        }
        return changed ? new ClientboundRecipeBookAddPacket(entries, packet.replace()) : packet;
    }

    private static void tick(MinecraftServer server) {
        var iterator = PLAYERS.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var player = entry.getKey();
            if (player.isRemoved() || player.level().getServer() != server) { iterator.remove(); continue; }
            var state = entry.getValue();
            if (state.manager != server.getRecipeManager()) { iterator.remove(); continue; }
            if (state.dirty) {
                state.dirty = false;
                state.sources = sources(player);
                state.pending.addAll(state.sent.keySet());
            }
            if (state.pending.isEmpty()) continue;
            var updates = new ArrayList<ClientboundRecipeBookAddPacket.Entry>();
            var pending = state.pending.iterator();
            for (int budget = UPDATES_PER_TICK; budget > 0 && pending.hasNext(); budget--) {
                var id = pending.next(); pending.remove();
                var info = state.manager.getRecipeFromDisplay(id);
                if (info == null || !player.getRecipeBook().contains(info.parent().id())) {
                    state.sent.remove(id); continue;
                }
                boolean available = canCraft(info.parent().value(), state.sources);
                if (Objects.equals(state.sent.put(id, available), available)) continue;
                updates.add(new ClientboundRecipeBookAddPacket.Entry(requirements(info.display(), available), false, false));
            }
            if (!updates.isEmpty()) player.connection.send(new ClientboundRecipeBookAddPacket(updates, false));
        }
    }

    private static boolean affected(Recipe<?> recipe) {
        return AFFECTED.computeIfAbsent(recipe, value -> value instanceof ArtifactRecipe
                || value.placementInfo().ingredients().stream()
                .anyMatch(ingredient -> ingredient.items().anyMatch(item -> item.value() instanceof PolymerItem)));
    }

    /** Empty optional means unavailable; an empty present list is natively always craftable. */
    static RecipeDisplayEntry requirements(RecipeDisplayEntry entry, boolean available) {
        return new RecipeDisplayEntry(entry.id(), entry.display(), entry.group(), entry.category(),
                available ? Optional.of(List.of()) : Optional.empty());
    }

    private static List<ItemStack> sources(ServerPlayer player) {
        var contents = new Sources();
        player.getInventory().fillStackedContents(contents);
        if (player.containerMenu instanceof RecipeBookMenu menu) menu.fillCraftSlotsStackedContents(contents);
        return List.copyOf(contents.stacks);
    }

    /** Retain actual components while reusing native selection of inventory and input-grid slots. */
    private static final class Sources extends StackedItemContents {
        final List<ItemStack> stacks = new ArrayList<>();
        @Override public void accountSimpleStack(ItemStack stack) {
            if (Inventory.isUsableForCrafting(stack) || NexusArtifacts.isArtifact(stack)) accountStack(stack);
        }
        @Override public void accountStack(ItemStack stack, int maximum) {
            int count = Math.min(stack.getCount(), maximum);
            if (count > 0 && !stack.isEmpty()) stacks.add(stack.copyWithCount(count));
        }
    }

    static boolean canCraft(Recipe<?> recipe, List<ItemStack> sources) {
        if (recipe.placementInfo().isImpossibleToPlace()) return false;
        return canCraft(recipe.placementInfo().ingredients(), sources);
    }

    /** Capacity matching prevents one real item from satisfying two overlapping ingredients. */
    static boolean canCraft(List<Ingredient> ingredients, List<ItemStack> sources) {
        if (ingredients.isEmpty()) return false;
        int[] capacities = new int[sources.size()];
        int total = 0;
        for (int slot = 0; slot < sources.size(); slot++) {
            capacities[slot] = Math.min(ingredients.size(), sources.get(slot).getCount());
            total += capacities[slot];
        }
        if (total < ingredients.size()) return false;
        int[] units = new int[total];
        int next = 0;
        for (int slot = 0; slot < capacities.length; slot++)
            for (int count = 0; count < capacities[slot]; count++) units[next++] = slot;
        int[] owners = new int[total]; Arrays.fill(owners, -1);
        boolean[][] accepts = new boolean[ingredients.size()][sources.size()];
        for (int ingredient = 0; ingredient < ingredients.size(); ingredient++)
            for (int slot = 0; slot < sources.size(); slot++)
                accepts[ingredient][slot] = ingredients.get(ingredient).test(sources.get(slot));
        for (int ingredient = 0; ingredient < ingredients.size(); ingredient++)
            if (!assign(ingredient, accepts, units, owners, new boolean[total])) return false;
        return true;
    }

    private static boolean assign(int ingredient, boolean[][] accepts, int[] units, int[] owners, boolean[] visited) {
        for (int unit = 0; unit < units.length; unit++) {
            if (visited[unit] || !accepts[ingredient][units[unit]]) continue;
            visited[unit] = true;
            if (owners[unit] < 0 || assign(owners[unit], accepts, units, owners, visited)) {
                owners[unit] = ingredient; return true;
            }
        }
        return false;
    }
}
