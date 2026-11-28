package dev.govnoshevanie2;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;

import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;

/** Native vanilla-client check for Polymer spyglass pose and nested bundle component projection. */
public final class PresentationFollowupClientProbe implements ClientModInitializer {
    private static final int MAX_TICKS = 1200;
    private int ticks, readyTicks, useStartedAt;
    private boolean startedUse, captured, screenshotRequested, stopped;
    private CameraType oldCameraType;
    private final Map<String, Object> checks = new LinkedHashMap<>();

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        System.out.println("[presentation-followup-client] waiting for GV2LookTest fixture");
    }

    private void tick(Minecraft minecraft) {
        if (stopped) return;
        if (++ticks > MAX_TICKS) { checks.put("failure_reason", "timeout"); finish(minecraft, "FAIL"); return; }
        if (minecraft.player == null || minecraft.level == null
                || !minecraft.player.getName().getString().equals("GV2LookTest")) return;
        if (minecraft.gui.screen() != null || minecraft.gui.overlay() != null) { readyTicks = 0; return; }
        ServerData server = minecraft.getCurrentServer();
        if (server != null && server.getResourcePackStatus() != ServerData.ServerPackStatus.ENABLED) {
            if (++readyTicks > 900) { checks.put("failure_reason", "resource_pack_timeout"); finish(minecraft, "FAIL"); return; }
            return;
        }
        if (++readyTicks < 30) return;

        if (!startedUse) {
            try {
                var inventory = minecraft.player.getInventory();
                var scope = inventory.getItem(0);
                boolean scopeModel = net.minecraft.resources.Identifier.fromNamespaceAndPath(
                        "govnoshevanie2", "reacting_spyglass").equals(scope.get(DataComponents.ITEM_MODEL));
                if (!scopeModel || !inventory.getItem(1).is(Items.BUNDLE) || !inventory.getItem(2).is(Items.BUNDLE)
                        || !inventory.getItem(3).is(Items.BUNDLE) || !inventory.getItem(4).is(Items.BUNDLE)) {
                    if (ticks < 900) return;
                    checks.put("scope_model", scopeModel);
                    checks.put("failure_reason", "fixture_timeout");
                    finish(minecraft, "FAIL");
                    return;
                }
                checks.put("scope_model", scopeModel);
                checks.put("bundle_1", inspectBundle(inventory.getItem(1), "bundle_1", 1, 1));
                checks.put("bundle_2", inspectBundle(inventory.getItem(2), "bundle_2", 2, 1));
                checks.put("bundle_64", inspectBundle(inventory.getItem(3), "bundle_64", 64, 13));
                checks.put("bundle_nbt_1", inspectBundle(inventory.getItem(4), "bundle_nbt_1", 1, 1));
                selectSlot(minecraft, 0);
                minecraft.options.keyUse.setDown(true);
                minecraft.gameMode.useItem(minecraft.player, InteractionHand.MAIN_HAND);
                startedUse = true;
                useStartedAt = ticks;
                return;
            } catch (Throwable failure) {
                checks.put("probe_error", failure.toString());
                finish(minecraft, "FAIL");
                return;
            }
        }

        if (!minecraft.player.isUsingItem()) {
            if (ticks - useStartedAt < 30) return;
            checks.put("use_started", false);
            finish(minecraft, "FAIL");
            return;
        }
        var useItem = minecraft.player.getUseItem();
        boolean animation = useItem.getUseAnimation() == net.minecraft.world.item.ItemUseAnimation.SPYGLASS;
        boolean scoping = minecraft.player.isScoping();
            checks.put("using", true);
        checks.put("use_animation_spyglass", animation);
        checks.put("native_scoping", scoping);
        checks.put("projected_identity_not_spyglass", !useItem.is(Items.SPYGLASS));
        if (!captured) {
            if (oldCameraType == null) {
                oldCameraType = minecraft.options.getCameraType();
                minecraft.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                checks.put("camera", "THIRD_PERSON_FRONT");
                return;
            }
            captured = true;
            return;
        }
        if (!screenshotRequested) {
            screenshotRequested = true;
            Screenshot.grab(minecraft.gameDirectory, "scope-third-person.png", minecraft.gameRenderer.mainRenderTarget(), 1,
                    (Component result) -> {
                        System.out.println("[presentation-followup-client] screenshot scope-third-person.png: " + result.getString());
                        minecraft.execute(() -> finish(minecraft,
                                animation && !scoping && Boolean.TRUE.equals(checks.get("bundle_1"))
                                        && Boolean.TRUE.equals(checks.get("bundle_2"))
                                        && Boolean.TRUE.equals(checks.get("bundle_64"))
                                        && Boolean.TRUE.equals(checks.get("bundle_nbt_1")) ? "PASS" : "FAIL"));
                    });
        }
    }

    private boolean inspectBundle(ItemStack stack, String label, int expectedCount, int expectedBarWidth) {
        if (!stack.is(Items.BUNDLE)) return recordBundleFailure(stack, "not_bundle");
        BundleContents contents = stack.getOrDefault(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY);
        if (contents.items().size() != 1) return recordBundleFailure(stack, "entry_count=" + contents.items().size());
        ItemStackTemplate template = contents.items().getFirst();
        Integer patchMax = template.components().get(DataComponentMap.EMPTY, DataComponents.MAX_STACK_SIZE);
        var nativeWeight = contents.weight().getOrThrow();
        String weight = nativeWeight.toString();
        int barWidth = Items.BUNDLE.getBarWidth(stack);
        boolean passed = template.count() == expectedCount && template.getMaxStackSize() == 64
                && Integer.valueOf(64).equals(patchMax) && barWidth == expectedBarWidth
                && nativeWeight.equals(org.apache.commons.lang3.math.Fraction.getReducedFraction(expectedCount, 64));
        checks.put(label + "_details", "{\"count\":" + template.count()
                + ",\"max_stack\":" + template.getMaxStackSize() + ",\"patch_max\":" + patchMax
                + ",\"weight\":\"" + weight + "\",\"bar_width\":" + barWidth + "}");
        return passed;
    }

    private boolean recordBundleFailure(ItemStack stack, String reason) {
        checks.put("bundle_error", reason + ":" + stack);
        return false;
    }

    private static void selectSlot(Minecraft minecraft, int slot) {
        minecraft.player.getInventory().setSelectedSlot(slot);
        minecraft.player.connection.send(new ServerboundSetCarriedItemPacket(slot));
    }

    private void finish(Minecraft minecraft, String status) {
        if (stopped) return;
        stopped = true;
        minecraft.options.keyUse.setDown(false);
        if (minecraft.player != null && minecraft.player.isUsingItem()) minecraft.gameMode.releaseUsingItem(minecraft.player);
        if (oldCameraType != null) minecraft.options.setCameraType(oldCameraType);
        StringBuilder json = new StringBuilder("{\"status\":\"").append(status).append("\",\"ticks\":").append(ticks);
        for (var entry : checks.entrySet()) {
            json.append(",\"").append(entry.getKey()).append("\":");
            if (entry.getValue() instanceof Boolean value) json.append(value);
            else json.append("\"").append(String.valueOf(entry.getValue()).replace("\\", "\\\\").replace("\"", "\\\""))
                    .append("\"");
        }
        json.append(",\"screenshot\":\"screenshots/scope-third-person.png\"}");
        String result = json.toString();
        System.out.println("GV2_PRESENTATION_FOLLOWUP_CLIENT " + result);
        try { Files.writeString(minecraft.gameDirectory.toPath().resolve("presentation-followup-client.json"), result); }
        catch (Exception failure) { failure.printStackTrace(); }
        minecraft.stop();
    }
}
