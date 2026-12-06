package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** Exercises Fimoz with serverbound vanilla container clicks and native use. */
public final class FimozClientProbe implements ClientModInitializer {
    private final Map<String, Object> checks = new LinkedHashMap<>();
    private int phase=-10, age;
    private boolean done, extracting;
    private long started = System.currentTimeMillis();
    private Path work;

    @Override public void onInitializeClient() { ClientTickEvents.END_CLIENT_TICK.register(this::tick); }

    private void tick(Minecraft mc) {
        if (done) return;
        if (++age > 1800) { finish(mc, "FAIL", "timeout phase=" + phase); return; }
        if (mc.player == null || mc.level == null || mc.gameMode == null || mc.gui.overlay() != null) return;
        if (work == null) work = Path.of(System.getProperty("gv2.fimozWork",
                mc.gameDirectory.toPath().getParent().resolve("fimoz-client").toString()));
        try {
            if (mc.getCurrentServer() != null)
                mc.getCurrentServer().setResourcePackStatus(net.minecraft.client.multiplayer.ServerData.ServerPackStatus.ENABLED);
            var menu = mc.player.containerMenu;
            if(phase<0){
                if(phase==-10){
                    if(!cursorFimoz(mc.player.getMainHandItem()) || mc.gui.screen()!=null)return;
                    mc.options.keyShift.setDown(true);
                    mc.player.connection.send(new net.minecraft.network.protocol.game.ServerboundPlayerInputPacket(
                            new net.minecraft.world.entity.player.Input(false,false,false,false,false,true,false)));
                    phase=-9;age=0;return;
                }
                if(phase==-9){
                    if(age<4)return;
                    mc.gameMode.useItem(mc.player,InteractionHand.MAIN_HAND);phase=-8;age=0;return;
                }
                if(phase==-8){
                    if(menu.slots.size()!=45 || !(mc.gui.screen() instanceof AbstractContainerScreen<?>))return;
                    require(true,"creative sneak-use opens native server-owned loading tray");
                    mc.options.keyShift.setDown(false);
                    mc.player.connection.send(new net.minecraft.network.protocol.game.ServerboundPlayerInputPacket(
                            new net.minecraft.world.entity.player.Input(false,false,false,false,false,false,false)));
                    click(mc,36);phase=-7;age=0;return;
                }
                if(phase>=-7 && phase<=-4){
                    int expected=(-7-phase)*-64;
                    if(count(menu.getCarried())!=expected || !cursorFimoz(menu.getCarried()))return;
                    click(mc,37+(phase+7));phase++;age=0;return;
                }
                if(phase==-3){
                    if(count(menu.getCarried())!=256)return;
                    click(mc,41);phase=-2;age=0;return;
                }
                if(phase==-2){
                    if(age<5 || count(menu.getCarried())!=256 || menu.getSlot(41).getItem().getCount()!=1)return;
                    require(true,"creative tray accepts 256 items and rejects the 257th");
                    click(mc,0);phase=-1;age=0;return;
                }
                if(phase==-1){
                    if(!cursorFimoz(menu.getSlot(0).getItem()) || !menu.getCarried().isEmpty())return;
                    mc.player.closeContainer();Files.writeString(work.resolve("fimoz-loading-closed.flag"),"closed");phase=0;age=0;return;
                }
                return;
            }
            if (phase <= 18) {
                if (!(mc.gui.screen() instanceof AbstractContainerScreen<?>) || menu.slots.size() != 63) return;
                if (phase == 0) {
                    if (!menu.getSlot(0).getItem().has(DataComponents.ITEM_MODEL)) return;
                    click(mc, 0); next();
                } else if (phase == 1) {
                    if (!cursorFimoz(menu.getCarried())) return;
                    click(mc, 1); next();
                } else {
                    int sourceSlot = phase - 1;
                    if (!menu.getSlot(sourceSlot).getItem().isEmpty()) return;
                    int expected = sourceSlot <= 4 ? sourceSlot * 64 - (sourceSlot == 4 ? 13 : 0)
                            : 243 + sourceSlot - 4;
                    checks.put("waiting_total",count(menu.getCarried()));
                    checks.put("expected_total",expected);
                    if (count(menu.getCarried()) != expected) return;
                    require(count(menu.getCarried()) == expected, "server-authoritative contents total " + expected);
                    if (expected == 64 || expected == 128 || expected == 192) {
                        float fullness = BundleItem.getFullnessDisplay(menu.getCarried());
                        require(Float.isFinite(fullness), "approximate fullness stays finite at " + expected);
                        checks.put("fullness_" + expected, fullness);
                    }
                    if (phase == 18) {
                        require(expected == 256, "accepted contents reached 256 before the 257th attempt");
                        click(mc, 18); next();
                    } else {
                        click(mc, phase); next();
                    }
                }
            } else if (phase == 19) {
                if (!menu.getSlot(18).getItem().is(Items.STONE) || menu.getSlot(18).getItem().getCount() != 1) return;
                require(count(menu.getCarried()) == 256, "native clicks filled Fimoz to 256");
                ItemStack full = menu.getCarried();
                require(Float.isFinite(BundleItem.getFullnessDisplay(full)), "full bundle has a valid approximate bar");
                require(BundleItem.getNumberOfItemsToShow(full) == 8, "native 17-entry grid shows eight rows plus overflow cell");
                var rows = full.get(DataComponents.BUNDLE_CONTENTS).items();
                require(rows.size() == 17, "all 17 accepted content entries remain in bundle storage");
                checks.put("full_item_model", String.valueOf(full.get(DataComponents.ITEM_MODEL)));
                checks.put("native_visible_rows", BundleItem.getNumberOfItemsToShow(full));
                checks.put("stored_entries", rows.size());
                Screenshot.grab(mc.gameDirectory, "fimoz-client-inventory.png", mc.gameRenderer.mainRenderTarget(), 1, ignored -> {});
                Files.writeString(work.resolve("fimoz-reject-attempted.flag"), "attempted");
                phase = 20; age = 0;
            } else if (phase == 20) {
                if (!Files.exists(work.resolve("fimoz-rejection-ack.flag"))) return;
                click(mc, 0); phase = 21; age = 0;
            } else if (phase == 21) {
                if (!cursorFimoz(menu.getSlot(0).getItem()) || !menu.getCarried().isEmpty()) return;
                var screen = (AbstractContainerScreen<?>) mc.gui.screen();
                if (age < 3) {
                    double x = (mc.getWindow().getGuiScaledWidth() - 176) / 2.0 + menu.getSlot(0).x + 8;
                    double y = (mc.getWindow().getGuiScaledHeight() - 168) / 2.0 + menu.getSlot(0).y + 8;
                    mc.mouseHandler.onMove(mc.getWindow().handle(), x, y, 0, 0);
                    return;
                }
                var full = menu.getSlot(0).getItem();
                require(count(full) == 256 && BundleItem.getNumberOfItemsToShow(full) == 8, "full slotted Fimoz keeps native overflow grid");
                Screenshot.grab(mc.gameDirectory, "fimoz-client-mini-grid.png", mc.gameRenderer.mainRenderTarget(), 1, ignored -> {});
                click(mc, 0); phase = 22; age = 0;
            } else if (phase == 22) {
                if (!cursorFimoz(menu.getCarried())) return;
                click(mc, 54); phase = 23; age = 0;
            } else if (phase == 23) {
                if (!menu.getSlot(54).getItem().has(DataComponents.ITEM_MODEL) || !menu.getCarried().isEmpty()) return;
                mc.player.closeContainer();
                mc.player.getInventory().setSelectedSlot(0);
                Files.writeString(work.resolve("fimoz-extraction-attempted.flag"), "attempted");
                phase = 24; age = 0;
            } else if (phase == 24) {
                ItemStack held = mc.player.getMainHandItem();
                if (!cursorFimoz(held) || mc.gui.screen() != null) return;
                if (!extracting) {
                    mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
                    mc.options.keyUse.setDown(true);
                    extracting = true; age = 0;
                } else if (age >= 45) {
                    mc.options.keyUse.setDown(false);
                    if (count(mc.player.getMainHandItem()) < 256) {
                        require(count(mc.player.getMainHandItem()) < 256, "native use extracted a selected contained stack");
                        phase = 25; age = 0;
                    }
                }
            } else if (phase == 25) {
                Path result = work.resolve("fimoz-server-result.json");
                if (!Files.exists(result) || Files.getLastModifiedTime(result).toMillis() < started) return;
                String json = Files.readString(result);
                checks.put("server_result", json);
                require(json.contains("\"status\":\"PASS\""), "server confirms rejection, extraction, and conservation");
                finish(mc, "PASS", "native inventory clicks and extraction passed");
            }
        } catch (Throwable failure) { finish(mc, "FAIL", failure.toString()); }
    }

    private void click(Minecraft mc, int slot) {
        mc.gameMode.handleContainerInput(mc.player.containerMenu.containerId, slot, 0, ContainerInput.PICKUP, mc.player);
    }
    private static boolean cursorFimoz(ItemStack stack) {
        var model = stack.get(DataComponents.ITEM_MODEL);
        return model != null && model.getNamespace().equals("govnoshevanie2") && model.getPath().equals("fimoz");
    }
    private static int count(ItemStack stack) {
        var contents = stack.get(DataComponents.BUNDLE_CONTENTS);
        return contents == null ? 0 : contents.items().stream().mapToInt(row -> row.count()).sum();
    }
    private void require(boolean ok, String label) { if (!ok) throw new AssertionError(label); checks.put(label, true); }
    private void next() { phase++; age = 0; }
    private void finish(Minecraft mc, String status, String detail) {
        if (done) return;
        done = true; mc.options.keyUse.setDown(false);
        checks.put("status", status); checks.put("phase", phase); checks.put("detail", detail);
        try {
            Files.createDirectories(mc.gameDirectory.toPath());
            Files.writeString(mc.gameDirectory.toPath().resolve("fimoz-client-result.json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(checks));
        } catch (Exception failure) { failure.printStackTrace(); }
        mc.stop();
    }
}
