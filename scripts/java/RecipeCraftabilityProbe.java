package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundRecipeBookAddPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.display.RecipeDisplayEntry;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Full wire requirements plus native menu-change updates, without world edits or a client process. */
public final class RecipeCraftabilityProbe implements ModInitializer {
    private final List<String> checks = new ArrayList<>();
    private FakePlayer actor;
    private ProbePackets packets;
    private RecipeDisplayEntry recipe;
    private int age, stage;
    private boolean done;

    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || ++age < 40) return;
            try {
                if (stage == 0) {
                    runChecks(server);
                    actor.getInventory().setItem(0, new ItemStack(Content.ETERNAL_SOURCE));
                    actor.getInventory().setItem(1, new ItemStack(Content.DISTORTED_EYE));
                    actor.inventoryMenu.broadcastChanges();
                    stage = 1;
                } else if (stage == 1) {
                    updated(true, "both actual custom ingredients trigger a craftable update");
                    packets.sent.clear();
                    actor.getInventory().setItem(1, ItemStack.EMPTY);
                    actor.inventoryMenu.broadcastChanges();
                    stage = 2;
                } else if (stage == 2) {
                    updated(false, "removing one custom ingredient clears craftability on the next change-driven update");
                    packets.sent.clear();
                    actor.inventoryMenu.getInputGridSlots().getFirst().set(new ItemStack(Content.DISTORTED_EYE));
                    actor.inventoryMenu.broadcastChanges();
                    stage = 3;
                } else {
                    updated(true, "native input-grid stacks participate without counting the crafting result");
                    finish("");
                }
            } catch (Throwable failure) { failure.printStackTrace(); finish(failure.toString()); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> { if (!done) finish("server stopped before recipe checks finished"); });
    }

    private void runChecks(MinecraftServer server) {
        var level = server.overworld();
        actor = ProbeActors.create(level, new GameProfile(UUID.randomUUID(), "RecipeFilter"));
        packets = new ProbePackets(actor);
        actor.initInventoryMenu();
        checks.addAll(RecipePearlChecks.run(level, actor));
        var key = ResourceKey.<Recipe<?>>create(Registries.RECIPE, Govnoshevanie2.id("nexus_key"));
        actor.getRecipeBook().add(key);
        var entries = new ArrayList<RecipeDisplayEntry>();
        server.getRecipeManager().listDisplaysForRecipe(key, entries::add);
        recipe = entries.getFirst();
        var initial = new ClientboundRecipeBookAddPacket(
                List.of(new ClientboundRecipeBookAddPacket.Entry(recipe, false, false)), false);
        var corrected = RecipeBookCraftability.forPlayer(actor, initial);
        require(corrected.entries().getFirst().contents().craftingRequirements().isEmpty(),
                "initial native recipe-book packet marks missing custom ingredients unavailable");
        actor.inventoryMenu.broadcastChanges();
        packets.sent.clear();
    }

    private void updated(boolean available, String message) {
        var latest = packets.sent.stream().filter(ClientboundRecipeBookAddPacket.class::isInstance)
                .map(ClientboundRecipeBookAddPacket.class::cast).flatMap(packet -> packet.entries().stream())
                .filter(entry -> entry.contents().id().equals(recipe.id())).toList();
        require(!latest.isEmpty(), "native recipe-book update was sent: " + message);
        var requirements = latest.getLast().contents().craftingRequirements();
        require(requirements.isPresent() == available && (!available || requirements.orElseThrow().isEmpty()), message);
    }

    private void require(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
        checks.add(message);
    }

    private void finish(String error) {
        if (done) return;
        done = true;
        if (actor != null) {
            actor.inventoryMenu.getInputGridSlots().forEach(slot -> slot.set(ItemStack.EMPTY));
            actor.getInventory().clearContent();
            actor.discard();
        }
        try {
            var report = Path.of(System.getProperty("gv2.edgeReport"));
            Files.createDirectories(report.getParent());
            Files.writeString(report, new GsonBuilder().setPrettyPrinting().create().toJson(Map.of(
                    "status", error.isEmpty() ? "PASS" : "FAIL", "checks", checks, "error", error)) + "\n");
        } catch (Exception failure) { throw new RuntimeException(failure); }
    }
}
