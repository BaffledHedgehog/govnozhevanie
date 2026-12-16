import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.BlockPos;

import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Private real-client chest transfers; no desktop input is synthesized. */
public final class NexusGrimRegistryContextClientProbe implements ClientModInitializer {
    private static final Path WORK = Path.of(System.getProperty("gv2.nexusWork"));
    private final List<String> checks = new ArrayList<>();
    private final Set<String> completedPhases = new HashSet<>();
    private String phase = "";
    private int age, openAttempts, itemIndex, action, delay;
    private int settleTicks, mobTrackingWait;
    private boolean openRequested, finished, contentsVerified, finalContentsVerified;
    private ItemStack original = ItemStack.EMPTY;
    private List<Integer> slots = List.of();
    private JsonObject phaseData;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (finished) return;
            try {
                if (++age > 7200) throw new AssertionError("client test timed out in phase " + phase);
                if (Files.exists(WORK.resolve("abort.txt"))) throw new AssertionError(Files.readString(WORK.resolve("abort.txt")));
                if (Files.exists(WORK.resolve("server-result.json"))) {
                    JsonObject result = JsonParser.parseString(Files.readString(WORK.resolve("server-result.json"))).getAsJsonObject();
                    if (!result.get("passed").getAsBoolean()) throw new AssertionError("server regression failed: " + result);
                    finish(client, true, "final client completed after server-side conservation checks");
                    return;
                }
                if (client.gui.screen() instanceof net.minecraft.client.gui.screens.DisconnectedScreen) {
                    JsonObject disconnectPhase = readPhase();
                    if (disconnectPhase == null || !disconnectPhase.has("phase")
                            || !disconnectPhase.get("phase").getAsString().equals("relogin_wait"))
                        throw new AssertionError("unexpected client disconnect in phase " + phase);
                    phase = "relogin_wait";
                    finished = true;
                    Files.writeString(WORK.resolve("client-session-1.json"), new Gson().toJson(Map.of("passed", true, "checks", checks)));
                    client.stop();
                    return;
                }
                if (client.player == null || client.level == null || client.gui.overlay() != null) return;
                if (client.gui.screen() != null && !(client.gui.screen() instanceof AbstractContainerScreen<?>)) return;

                JsonObject current = readPhase();
                if (current == null) return;
                String next = current.get("phase").getAsString();
                if (!next.equals(phase)) resetForPhase(current, next);
                if (phase.equals("relogin_wait")) return;
                if (!List.of("before_second_world", "after_reconfiguration", "after_relogin").contains(phase)) return;
                if (completedPhases.contains(phase)) return;

                if (!(client.player.containerMenu instanceof ChestMenu menu)) {
                    openChest(client, current);
                    return;
                }
                if (!contentsVerified) {
                    if (settleTicks++ < 3) return;
                    if (awaitProbeMob(current, client)) return;
                    verifyContents(client, menu, current);
                    contentsVerified = true;
                    return;
                }
                transferNext(client, menu);
            } catch (Throwable failure) {
                fail(client, failure);
            }
        });
    }

    private JsonObject readPhase() throws Exception {
        Path path = WORK.resolve("phase.json");
        if (!Files.exists(path)) return null;
        try { return JsonParser.parseString(Files.readString(path)).getAsJsonObject(); }
        catch (NoSuchFileException | AccessDeniedException replacedBetweenTicks) { return null; }
    }

    private void resetForPhase(JsonObject data, String next) {
        phase = next;
        phaseData = data;
        openAttempts = 0;
        itemIndex = 0;
        action = 0;
        delay = 0;
        settleTicks = 0;
        mobTrackingWait = 0;
        openRequested = false;
        contentsVerified = false;
        finalContentsVerified = false;
        original = ItemStack.EMPTY;
        slots = new ArrayList<>();
        data.getAsJsonArray("slots").forEach(element -> slots.add(element.getAsInt()));
        checks.add("observed server phase " + phase);
    }

    private void openChest(Minecraft client, JsonObject data) {
        if (openRequested && ++openAttempts % 10 != 0) return;
        openRequested = true;
        int x = data.get("x").getAsInt(), y = data.get("y").getAsInt(), z = data.get("z").getAsInt();
        BlockPos chest = new BlockPos(x, y, z);
        Vec3 hit = Vec3.atCenterOf(chest);
        client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND,
                new BlockHitResult(hit, Direction.UP, chest, false));
        if (++openAttempts > 100) throw new AssertionError("client could not open native chest at " + chest);
    }

    private void verifyContents(Minecraft client, ChestMenu menu, JsonObject data) {
        String first = data.get("first_enchantment").getAsString();
        ItemStack book = menu.getSlot(0).getItem();
        requireEnchantment(book, DataComponents.STORED_ENCHANTMENTS, first, 3, "first-world book");
        if (book.getMaxStackSize() != 1)
            throw new AssertionError("artifact-marked enchanted book max stack size changed: " + book.getMaxStackSize());
        requireEnchantment(menu.getSlot(1).getItem(), DataComponents.ENCHANTMENTS, first, 4, "first-world packed ice");
        requireEnchantment(menu.getSlot(4).getItem(), DataComponents.ENCHANTMENTS,
                "minecraft:sharpness", 5, "vanilla enchanted sword Sharpness");
        requireEnchantment(menu.getSlot(4).getItem(), DataComponents.ENCHANTMENTS,
                "minecraft:mending", 1, "vanilla enchanted sword Mending");
        if (data.has("probe_mob_id")) {
            int entityId = data.get("probe_mob_id").getAsInt();
            if (!(client.level.getEntity(entityId) instanceof LivingEntity mob))
                throw new AssertionError("custom-enchanted probe mob not tracked: " + entityId);
            requireEnchantment(mob.getItemBySlot(EquipmentSlot.MAINHAND), DataComponents.ENCHANTMENTS,
                    first, 2, "first-world mob main-hand enchantment");
            if (data.has("second_enchantment")) {
                requireEnchantment(mob.getItemBySlot(EquipmentSlot.OFFHAND), DataComponents.ENCHANTMENTS,
                        data.get("second_enchantment").getAsString(), 7,
                        "second-world mob off-hand enchantment");
            } else {
                requireEnchantment(mob.getItemBySlot(EquipmentSlot.OFFHAND), DataComponents.ENCHANTMENTS,
                        first, 4, "first-world mob off-hand enchantment");
            }
        }
        if (data.has("second_enchantment")) {
            String second = data.get("second_enchantment").getAsString();
            requireEnchantment(menu.getSlot(2).getItem(), DataComponents.ENCHANTMENTS, second, 5, "second-world shulker egg");
            requireEnchantment(menu.getSlot(3).getItem(), DataComponents.STORED_ENCHANTMENTS, second, 6, "second-world book");
            requireEnchantment(client.player.getInventory().getItem(1), DataComponents.ENCHANTMENTS, second, 7,
                    "second-world inventory packed ice");
        }
        for(int potionSlot:new int[]{5,6}) {
            var potion=menu.getSlot(potionSlot).getItem().get(DataComponents.POTION_CONTENTS);
            if(potion==null||potion.customEffects().getFirst().getAmplifier()!=255)
                throw new AssertionError("high potion compatible projection absent at slot "+potionSlot);
        }
        var haste=client.player.getEffect(net.minecraft.world.effect.MobEffects.HASTE);
        if(haste==null||haste.getAmplifier()!=255)throw new AssertionError("vanilla client high status-effect projection mismatch");
        checks.add("high-level potions projected to vanilla effect range while native chest transfers preserve server values");
        if (menu.getSlot(8).getItem().isEmpty()) throw new AssertionError("vanilla generated loot control vanished from chest");
        checks.add("native chest exposes both generated enchantment components and vanilla loot control");
    }

    private void requireEnchantment(ItemStack stack, DataComponentType<ItemEnchantments> component,
                                    String expectedId, int expectedLevel, String label) {
        ItemEnchantments enchantments = stack.get(component);
        if (stack.isEmpty() || enchantments == null) throw new AssertionError(label + " is empty or lacks enchantments");
        boolean found = enchantments.entrySet().stream().anyMatch(entry ->
                entry.getKey().unwrapKey().map(key -> key.identifier().toString().equals(expectedId)).orElse(false)
                        && entry.getIntValue() == expectedLevel);
        if (!found) throw new AssertionError(label + " did not decode " + expectedId + " at level " + expectedLevel + ": " + stack);
    }

    private void transferNext(Minecraft client, ChestMenu menu) throws Exception {
        if (itemIndex >= slots.size()) {
            if (!finalContentsVerified) {
                if (awaitProbeMob(phaseData, client)) return;
                verifyContents(client, menu, phaseData);
                finalContentsVerified = true;
                return;
            }
            client.player.closeContainer();
            completedPhases.add(phase);
            String command = switch (phase) {
                case "before_second_world" -> "first_transfer_done";
                case "after_reconfiguration" -> "reconfiguration_transfer_done";
                default -> "relogin_transfer_done";
            };
            Files.writeString(WORK.resolve("command.txt"), command);
            checks.add("transferred and returned chest slots " + slots + " through native client container clicks");
            return;
        }
        if (delay > 0) { delay--; return; }
        int source = slots.get(itemIndex);
        int destination = 27 + itemIndex;
        switch (action) {
            case 0 -> {
                original = menu.getSlot(source).getItem().copy();
                if (original.isEmpty()) throw new AssertionError("chest transfer source slot " + source + " is empty");
                click(client, menu, source);
                action = 1;
                delay = 3;
            }
            case 1 -> {
                if (!ItemStack.matches(original, menu.getCarried())) throw new AssertionError("client did not pick up exact chest stack " + source);
                click(client, menu, destination);
                action = 2;
                delay = 3;
            }
            case 2 -> {
                if (!ItemStack.matches(original, menu.getSlot(destination).getItem()) || !menu.getCarried().isEmpty())
                    throw new AssertionError("chest stack did not move into player inventory");
                click(client, menu, destination);
                action = 3;
                delay = 3;
            }
            case 3 -> {
                if (!ItemStack.matches(original, menu.getCarried())) throw new AssertionError("client could not pick up inventory stack");
                click(client, menu, source);
                action = 4;
                delay = 5;
            }
            case 4 -> {
                if (!ItemStack.matches(original, menu.getSlot(source).getItem()) || !menu.getSlot(destination).getItem().isEmpty()
                        || !menu.getCarried().isEmpty()) throw new AssertionError("chest roundtrip changed stack or count at slot " + source);
                itemIndex++;
                action = 0;
                original = ItemStack.EMPTY;
            }
        }
    }

    private void click(Minecraft client, ChestMenu menu, int slot) {
        client.gameMode.handleContainerInput(menu.containerId, slot, 0, ContainerInput.PICKUP, client.player);
    }

    private boolean awaitProbeMob(JsonObject data, Minecraft client) {
        if (data == null || !data.has("probe_mob_id")) return false;
        int id = data.get("probe_mob_id").getAsInt();
        if (client.level.getEntity(id) instanceof LivingEntity) {
            mobTrackingWait = 0;
            return false;
        }
        if (++mobTrackingWait <= 20) return true;
        throw new AssertionError("probe mob " + id + " was not tracked after " + mobTrackingWait
                + " client ticks in phase " + phase);
    }

    private void finish(Minecraft client, boolean passed, String message) throws Exception {
        finished = true;
        checks.add(message);
        Files.writeString(WORK.resolve("client-result.json"), new Gson().toJson(Map.of("passed", passed, "checks", checks)));
        client.stop();
    }

    private void fail(Minecraft client, Throwable failure) {
        finished = true;
        failure.printStackTrace();
        try {
            Files.writeString(WORK.resolve("fail.txt"), failure.toString());
            Files.writeString(WORK.resolve("client-result.json"), new Gson().toJson(Map.of(
                    "passed", false, "error", failure.toString(), "phase", phase, "checks", checks)));
        } catch (Exception ignored) { }
        client.stop();
    }
}
