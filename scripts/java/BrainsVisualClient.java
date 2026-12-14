package dev.govnoshevanie2.brainsprobe;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.govnoshevanie2.probe.BrainsGuiFrameCapture;
import dev.govnoshevanie2.probe.OrdinarySkyFrameCapture;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignTextSlot;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Captures the real-client brain harvest overlay, head icon, and brainless text views. */
public final class BrainsVisualClient implements ClientModInitializer {
    private static final BlockPos SIGN = new BlockPos(10, 240, 8);
    private static final String BOOK_TEXT = "Brainless projection test page with unchanged length.";
    private final Path work = Path.of(System.getProperty("gv2.brainsVisualWork"));
    private final String helmet = System.getProperty("gv2.brainHelmet", "diamond");
    private final List<String> captures = new ArrayList<>();
    private int ticks, settle, stageAge, targetId = -1;
    private boolean authenticated, clientReady, attackStarted, crackCaptureStarted, referenceStarted;
    private boolean itemScreenOpen, itemCaptureStarted, textCaptureStarted, done, captureFinished;
    private boolean textCaptureComplete, machinegunInputSent, machinegunReleased;
    private boolean foreignFoodInputSent, foreignFoodReleased, ownFoodInputSent, foodChecksComplete;
    private int foodWait, foreignStackCountAtPass, foreignPoisonDurationAtPass, foreignPoisonAmplifierAtPass;
    private boolean foreignPoisonSeen;
    private String bookProjection, signProjection, noBrainsHud;
    private String error;

    @Override public void onInitializeClient() { ClientTickEvents.END_CLIENT_TICK.register(this::tick); }

    private void tick(Minecraft mc) {
        if (Files.exists(work.resolve("server-result.json"))) { mc.stop(); return; }
        if (done) {
            return;
        }
        try {
            if (++ticks > 1800) throw new AssertionError("brain visual client timed out");
            if (mc.player == null || mc.level == null) return;
            ServerData server = mc.getCurrentServer();
            if (server != null && server.getResourcePackStatus() != ServerData.ServerPackStatus.ENABLED)
                server.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
            if (!authenticated) {
                authenticated = true;
                return;
            }
            if (++settle < 45) return;
            if (!clientReady) {
                Files.createDirectories(work);
                Files.writeString(work.resolve("client-ready.txt"), "ready");
                clientReady = true;
            }
            String serverStage = read("server-stage.txt");
            if (targetId < 0 && Files.exists(work.resolve("ready.txt")))
                targetId = Integer.parseInt(Files.readString(work.resolve("ready.txt")).trim());

            if (serverStage.equals("awaiting-attack") && !attackStarted && targetId >= 0) {
                if (mc.level.getEntity(targetId) == null) return;
                if(referenceStarted)return;
                referenceStarted=true;
                mc.player.setYRot(0); mc.player.setXRot(0); mc.player.setYHeadRot(0); mc.player.setOldRot();
                OrdinarySkyFrameCapture.beginAfter("brain-head-idle.png",()->mc.execute(()->{
                    mc.options.keyAttack.setDown(true);
                    net.minecraft.client.KeyMapping.click(mc.options.keyAttack.getDefaultKey());
                    attackStarted=true;stageAge=0;
                    try{write("client-stage.txt","attack-started");}catch(Exception failure){finish(mc,failure.toString());}
                }));
            }

            if (serverStage.equals("cracks-ready") && attackStarted && !crackCaptureStarted) {
                var target = mc.level.getEntity(targetId);
                if (!(target instanceof Player)) throw new AssertionError("real player target absent during head mining");
                var helmetStack = ((Player) target).getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD);
                require(switch (helmet) {
                    case "none" -> helmetStack.isEmpty();
                    case "diamond" -> helmetStack.is(Items.DIAMOND_HELMET);
                    case "advanced" -> helmetStack.is(Items.NETHERITE_HELMET);
                    default -> false;
                }, "expected " + helmet + " helmet projection on the real player target, got " + helmetStack);
                if (++stageAge < 32) return;
                OrdinarySkyFrameCapture.begin("brain-head-cracks");
                crackCaptureStarted = true;
                stageAge = 0;
            }
            if (crackCaptureStarted && !captureFinished && OrdinarySkyFrameCapture.complete()) {
                captures.add(OrdinarySkyFrameCapture.beforeName());
                captures.add(OrdinarySkyFrameCapture.afterName());
                captureFinished = true;
                write("client-stage.txt", "cracks-captured");
                stageAge = 0;
            }

            if (serverStage.equals("head-ready") && captureFinished && !itemCaptureStarted) {
                releaseAttack(mc);
                if (++stageAge < 16) return;
                ResolvableProfile profile = mc.player.getInventory().getItem(1).get(DataComponents.PROFILE);
                require(mc.player.getInventory().getItem(1).is(Items.PLAYER_HEAD), "slot 1 is not projected as a player head");
                require(mc.player.getInventory().getItem(1).getHoverName().getString().contains("GV2BrainTarget"),"brain head name lost the target nickname");
                require(profile != null && profile.skinPatch().body().isPresent()
                                && profile.skinPatch().body().get().texturePath().equals(
                                Identifier.fromNamespaceAndPath("govnoshevanie2", "textures/entity/brain_block.png")),
                        "local brain skin was not resolved on the real-client item stack: "+profile);
                mc.gui.setScreen(new InventoryScreen(mc.player));
                itemScreenOpen = true;
                BrainsGuiFrameCapture.begin("brain-items.png", () -> mc.execute(() -> {
                    captures.add("brain-items.png");
                    mc.gui.setScreen(null);
                    itemCaptureStarted = true;
                    try { write("client-stage.txt", "head-captured"); }
                    catch (Exception failure) { finish(mc, failure.toString()); }
                }));
                itemCaptureStarted = true;
                stageAge = 0;
            }

            if (serverStage.equals("projections-ready") && itemCaptureStarted && !textCaptureStarted) {
                if (++stageAge < 25) return;
                bookProjection = projectedBook(mc);
                signProjection = projectedSign(mc);
                Component overlay = ((dev.govnoshevanie2.probe.mixin.BrainsHudAccess)(Object)mc.gui.hud).gv2$overlay();
                noBrainsHud = overlay == null ? "" : overlay.getString();
                boolean hudVisible = noBrainsHud.contains("No brains!") || noBrainsHud.contains("\u041d\u0435\u0442 \u043c\u043e\u0437\u0433\u043e\u0432!");
                if (bookProjection == null || signProjection == null || !hudVisible) {
                    if (stageAge < 125) return;
                    throw new AssertionError("client brain projections incomplete: book=" + bookProjection
                            + ", sign=" + signProjection + ", hud=" + noBrainsHud);
                }
                mc.player.setYRot(-30); mc.player.setXRot(-5); mc.player.setYHeadRot(-30); mc.player.setOldRot();
                BrainsGuiFrameCapture.begin("brainless-text.png", () -> mc.execute(() -> {
                    captures.add("brainless-text.png");
                    try {
                        textCaptureComplete = true;
                        stageAge = 0;
                        write("client-stage.txt", "projections-captured");
                    } catch (Exception failure) { finish(mc, failure.toString()); }
                }));
                textCaptureStarted = true;
            }

            if (serverStage.equals("mg-ready") && textCaptureComplete && !machinegunInputSent) {
                var crossbow = mc.player.getInventory().getItem(0);
                var loaded = crossbow.getOrDefault(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY)
                        .itemCopies().toList();
                if (!crossbow.is(Items.CROSSBOW) || loaded.size() != 5) {
                    if (++stageAge < 60) return;
                    throw new AssertionError("server MGIV crossbow load did not reach client: " + loaded);
                }
                require(crossbow.is(Items.CROSSBOW) && loaded.size() == 5
                                && loaded.stream().allMatch(stack -> stack.is(Items.ARROW)),
                        "MGIV crossbow did not arrive with five native loaded arrows: " + loaded);
                mc.options.keyUse.setDown(true);
                net.minecraft.client.KeyMapping.click(mc.options.keyUse.getDefaultKey());
                machinegunInputSent = true;
                stageAge = 0;
                write("client-stage.txt", "mg-clicked");
            }
            if (machinegunInputSent && !machinegunReleased) {
                if (!serverStage.equals("mg-pass")) {
                    mc.options.keyUse.setDown(true);
                } else {
                    mc.options.keyUse.setDown(false);
                    if (mc.player.isUsingItem()) mc.gameMode.releaseUsingItem(mc.player);
                    machinegunReleased = true;
                    stageAge = 0;
                    write("client-stage.txt", "mg-released");
                }
            }

            if (serverStage.equals("foreign-ready") && machinegunReleased && !foreignFoodInputSent) {
                if (mc.player.getFoodData().getFoodLevel() != 20) {
                    if (++stageAge < 60) return;
                    throw new AssertionError("zero-nutrition brain food test did not preserve full hunger");
                }
                var foreign = mc.player.getInventory().getItem(0);
                var profile = foreign.get(DataComponents.PROFILE);
                if (!foreign.is(Items.PLAYER_HEAD) || foreign.getCount() != 1 || profile == null
                        || profile.partialProfile().id().equals(mc.player.getUUID())) {
                    if (++stageAge < 60) return;
                    throw new AssertionError("foreign one-count brain food profile did not arrive: " + foreign);
                }
                mc.player.setYRot(0); mc.player.setXRot(-90); mc.player.setYHeadRot(0); mc.player.setOldRot();
                mc.options.keyUse.setDown(true);
                net.minecraft.client.KeyMapping.click(mc.options.keyUse.getDefaultKey());
                foreignFoodInputSent = true;
                stageAge = 0;
                write("client-stage.txt", "foreign-eating");
            }
            if (foreignFoodInputSent && !foreignFoodReleased) {
                if (!serverStage.equals("foreign-pass")) mc.options.keyUse.setDown(true);
                else {
                    var stack = mc.player.getInventory().getItem(0);
                    if(stack.getCount()!=1){
                        if(++stageAge<40)return;
                        throw new AssertionError("foreign brain did not return after native client consumption");
                    }
                    mc.options.keyUse.setDown(false);
                    if (mc.player.isUsingItem()) mc.gameMode.releaseUsingItem(mc.player);
                    var poison = mc.player.getEffect(MobEffects.POISON);
                    foreignPoisonSeen = poison != null && poison.getAmplifier() == 1;
                    foreignPoisonAmplifierAtPass = poison == null ? -1 : poison.getAmplifier();
                    foreignPoisonDurationAtPass = poison == null ? -1 : poison.getDuration();
                    foreignStackCountAtPass = stack.getCount();
                    foreignFoodReleased = true;
                    stageAge = 0;
                    write("client-stage.txt", "foreign-released");
                }
            }

            if (serverStage.equals("own-ready") && foreignFoodReleased && !ownFoodInputSent) {
                if (mc.player.getFoodData().getFoodLevel() != 20) {
                    if (++stageAge < 60) return;
                    throw new AssertionError("zero-nutrition own brain is not edible at full hunger");
                }
                var own = mc.player.getInventory().getItem(0);
                var profile = own.get(DataComponents.PROFILE);
                if (!own.is(Items.PLAYER_HEAD) || own.getCount() != 1 || profile == null
                        || !profile.partialProfile().id().equals(mc.player.getUUID())) {
                    if (++stageAge < 60) return;
                    throw new AssertionError("own one-count brain food profile did not arrive: " + own);
                }
                mc.player.setYRot(0); mc.player.setXRot(-90); mc.player.setYHeadRot(0); mc.player.setOldRot();
                mc.options.keyUse.setDown(true);
                net.minecraft.client.KeyMapping.click(mc.options.keyUse.getDefaultKey());
                ownFoodInputSent = true;
                stageAge = 0;
                write("client-stage.txt", "own-eating");
            }
            if (ownFoodInputSent && !foodChecksComplete) {
                if (!serverStage.equals("own-pass")) mc.options.keyUse.setDown(true);
                else {
                    mc.options.keyUse.setDown(false);
                    if (mc.player.isUsingItem()) mc.gameMode.releaseUsingItem(mc.player);
                    String page = writtenBookPage(mc);
                    Component overlay = ((dev.govnoshevanie2.probe.mixin.BrainsHudAccess)(Object)mc.gui.hud).gv2$overlay();
                    String status = overlay == null ? "" : overlay.getString();
                    boolean hudGone = !status.contains("No brains!") && !status.contains("\u041d\u0435\u0442 \u043c\u043e\u0437\u0433\u043e\u0432!");
                    if (mc.player.getInventory().getItem(0).isEmpty() && BOOK_TEXT.equals(page) && hudGone) {
                        Map<String,Object> output = new LinkedHashMap<>();
                        output.put("error", null);
                        output.put("helmet_variant", helmet);
                        output.put("head_crack_capture", List.of("brain-head-cracks-before.png", "brain-head-cracks-after.png"));
                        output.put("brain_head_inventory_capture", "brain-items.png");
                        output.put("brainless_text_capture", "brainless-text.png");
                        output.put("head_item_local_skin_received", true);
                        output.put("book_projection", bookProjection);
                        output.put("sign_projection", signProjection);
                        output.put("no_brains_hud", noBrainsHud);
                        output.put("machinegun", Map.of("native_mgiv_loaded_arrows", 5,
                                "rmb_clicked_once_and_held_until_server_pass", true,
                                "rmb_released_after_server_mg_pass", true,
                                "server_confirmed_stage", "mg-pass"));
                        output.put("food", Map.of("foreign_stack_count_after", foreignStackCountAtPass,
                                "foreign_poison_seen_client", foreignPoisonSeen,
                                "foreign_poison_amplifier_client", foreignPoisonAmplifierAtPass,
                                "foreign_poison_duration_client", foreignPoisonDurationAtPass,
                                "own_stack_empty", true, "own_book_text_restored", true, "no_brains_hud_cleared", true));
                        output.put("checks", List.of("native held attack reached real player with " + helmet + " helmet variant", "head cracks captured",
                                "local profile head model received", "book and sign projections changed for brainless viewer",
                                "no-brains actionbar received", "MGIV volley completed before held-input native charge",
                                "foreign head rejected unchanged with Poison II", "own head restored brains and cleared harvested state"));
                        Files.writeString(work.resolve("result.json"),
                                new GsonBuilder().setPrettyPrinting().create().toJson(output));
                        write("client-stage.txt", "projections-captured");
                        foodChecksComplete = true;
                        done = true;
                    } else if (++foodWait > 60) {
                        throw new AssertionError("own brain consumption did not update local head, book, and HUD: empty="
                                + mc.player.getInventory().getItem(0).isEmpty() + ", page=" + page + ", hud=" + status);
                    }
                }
            }
        } catch (Throwable failure) { finish(mc, failure.toString()); }
    }

    private String projectedBook(Minecraft mc) {
        var stack = mc.player.getInventory().getItem(2);
        var content = stack.get(DataComponents.WRITTEN_BOOK_CONTENT);
        if (content == null || content.pages().isEmpty()) return null;
        String text = content.pages().getFirst().raw().getString();
        return !text.equals(BOOK_TEXT) && text.codePointCount(0, text.length()) == BOOK_TEXT.codePointCount(0, BOOK_TEXT.length())
                ? text : null;
    }

    private String writtenBookPage(Minecraft mc) {
        var content = mc.player.getInventory().getItem(2).get(DataComponents.WRITTEN_BOOK_CONTENT);
        return content == null || content.pages().isEmpty() ? null : content.pages().getFirst().raw().getString();
    }

    private String projectedSign(Minecraft mc) {
        if (!mc.level.hasChunkAt(SIGN) || !(mc.level.getBlockEntity(SIGN) instanceof SignBlockEntity sign)) return null;
        String text = sign.getText(SignTextSlot.FRONT).getMessages(false).getFirst().getString();
        return !text.equals("Brainless projection sign!")
                && text.codePointCount(0, text.length()) == "Brainless projection sign!".codePointCount(0, "Brainless projection sign!".length())
                ? text : null;
    }

    private String read(String name) throws Exception {
        Path file = work.resolve(name);
        return Files.exists(file) ? Files.readString(file).trim() : "";
    }

    private void write(String name, String value) throws Exception { Files.writeString(work.resolve(name), value); }

    private void releaseAttack(Minecraft mc) { mc.options.keyAttack.setDown(false); }

    private static void require(boolean passed, String message) { if (!passed) throw new AssertionError(message); }

    private void finish(Minecraft mc, String failure) {
        if (done) return;
        done = true; error = failure; releaseAttack(mc); mc.options.keyUse.setDown(false);
        if (mc.player != null && mc.player.isUsingItem()) mc.gameMode.releaseUsingItem(mc.player);
        if (itemScreenOpen) mc.gui.setScreen(null);
        try {
            Files.writeString(work.resolve("result.json"), new GsonBuilder().setPrettyPrinting().create()
                    .toJson(Map.of("error", error, "captures", captures)));
            write("client-stage.txt", "client-failed");
        } catch (Exception writeFailure) { writeFailure.printStackTrace(); }
    }
}
