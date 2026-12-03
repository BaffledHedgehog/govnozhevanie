package dev.govnoshevanie2;

import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;

/** Verifies client equipment packets and captures the real framebuffer for each fixture stage. */
public final class VariantEquipmentClientProbe implements ClientModInitializer {
    private final Path work = Path.of(System.getProperty("gv2.effectWork"));
    private final long started = System.currentTimeMillis();
    private int ticks, stage = -1, wait;
    private boolean ready, capturing, done;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(Minecraft client) {
        if (done) return;
        try {
            if (++ticks > 1800) throw new AssertionError("variant equipment client timeout");
            if (client.player == null || client.level == null || client.gui.screen() != null || client.gui.overlay() != null)
                return;
            Files.createDirectories(work);
            if (!ready) { Files.writeString(work.resolve("effect-client-ready"), "ready"); ready = true; }
            Path file = work.resolve("effect-stage.json");
            if (!Files.exists(file) || Files.getLastModifiedTime(file).toMillis() < started) return;
            var data = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            int current = data.get("stage").getAsInt();
            if (current != stage) {
                stage = current; wait = 0; capturing = false;
                // Minecraft-local key state only; no operating-system input or focus changes.
                client.options.keyUse.setDown(stage == 3 || stage == 10);
            }
            if (capturing || ++wait < 20) return;
            capturing = true;

            int entityId = data.get("focus_entity_id").getAsInt();
            var entity = client.level.getEntity(entityId);
            if (!(entity instanceof LivingEntity living))
                throw new AssertionError("focus entity " + entityId + " is not a tracked LivingEntity");
            if (current == 9 && living.isCurrentlyGlowing())
                throw new AssertionError("ordinary Phaseleon wall-fade still has through-wall glowing enabled");
            if (current == 10 && !living.isCurrentlyGlowing())
                throw new AssertionError("lifescoper Phaseleon wall highlight lost its glowing flag");
            var expected = data.getAsJsonObject("expected");
            var observed = new ArrayList<String>();
            observed.add("camera=" + client.gameRenderer.mainCamera().position());
            observed.add("entity=" + entity.getClass().getName() + " id=" + entityId + " pos=" + entity.position());
            for (var entry : expected.entrySet()) {
                EquipmentSlot slot = slot(entry.getKey());
                String actual = describe(living.getItemBySlot(slot));
                observed.add(entry.getKey() + "=" + actual);
                if (!actual.equals(entry.getValue().getAsString()))
                    throw new AssertionError("stage " + current + " " + entry.getKey() + " expected "
                            + entry.getValue().getAsString() + " but received " + actual);
            }
            String label = data.get("label").getAsString();
            Files.write(work.resolve("effect-observed-" + label + ".txt"), observed);
            int capturedStage = current;
            Screenshot.grab(client.gameDirectory, "effects-" + label + ".png", client.gameRenderer.mainRenderTarget(), 1,
                    result -> {
                        try { Files.writeString(work.resolve("effect-captured-" + capturedStage), "captured"); }
                        catch (Exception failure) { throw new RuntimeException(failure); }
                        if (capturedStage == 10) {
                            done = true; client.options.keyUse.setDown(false); client.execute(() -> client.stop());
                        }
                    });
        } catch (Throwable failure) {
            failure.printStackTrace(); done = true; client.options.keyUse.setDown(false);
            try { Files.writeString(work.resolve("effect-client-error"), failure.toString()); }
            catch (Exception ignored) { }
            client.stop();
        }
    }

    private static EquipmentSlot slot(String key) {
        return switch (key) {
            case "head" -> EquipmentSlot.HEAD;
            case "chest" -> EquipmentSlot.CHEST;
            case "legs" -> EquipmentSlot.LEGS;
            case "feet" -> EquipmentSlot.FEET;
            case "mainhand" -> EquipmentSlot.MAINHAND;
            case "offhand" -> EquipmentSlot.OFFHAND;
            default -> throw new IllegalArgumentException("unknown equipment slot " + key);
        };
    }

    private static String describe(ItemStack stack) {
        if (stack.isEmpty()) return "empty";
        var result = new StringBuilder(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        var model = stack.get(DataComponents.ITEM_MODEL);
        if (model != null && !model.getNamespace().equals("minecraft")) result.append("|model=").append(model);
        var equippable = stack.get(DataComponents.EQUIPPABLE);
        if (equippable != null) equippable.assetId()
                .filter(asset -> !asset.identifier().getNamespace().equals("minecraft"))
                .ifPresent(asset -> result.append("|asset=").append(asset.identifier()));
        return result.toString();
    }
}
